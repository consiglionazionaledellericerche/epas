/*
 * Copyright (C) 2026  Consiglio Nazionale delle Ricerche
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU Affero General Public License as
 *     published by the Free Software Foundation, either version 3 of the
 *     License, or (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU Affero General Public License for more details.
 *
 *     You should have received a copy of the GNU Affero General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package manager;

import com.google.common.base.Optional;
import com.google.inject.Inject;
import common.injection.StaticInject;
import db.h2support.H2Examples;
import db.h2support.base.H2AbsenceSupport;
import java.util.ArrayList;
import java.util.List;
import manager.services.absences.AbsenceService;
import models.Contract;
import models.Person;
import models.PersonDay;
import models.Stamping;
import models.Stamping.WayType;
import models.absences.Absence;
import models.absences.JustifiedType.JustifiedTypeName;
import models.absences.definitions.DefaultAbsenceType;
import models.enumerate.Troubles;
import org.joda.time.LocalDate;
import org.junit.After;
import org.junit.Test;
import play.cache.Cache;
import play.db.jpa.JPA;
import play.test.UnitTest;

/**
 * Le modifiche alle sole timbrature non svuotano la cache della situazione ferie (#711).
 */
@StaticInject
public class VacationCacheAfterStampingsTest extends UnitTest {

  private static final LocalDate DAY = new LocalDate(2026, 10, 14);

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static PersonDayManager personDayManager;
  @Inject
  private static ConsistencyManager consistencyManager;
  @Inject
  private static H2AbsenceSupport h2AbsenceSupport;
  @Inject
  private static AbsenceService absenceService;

  private final List<String> written = new ArrayList<>();

  @After
  public void cleanCache() {
    written.forEach(Cache::delete);
    written.clear();
  }

  private String cached(Contract contract, int year) {
    final String key = AbsenceService.vacationCacheKey(contract, year);
    written.add(key);
    Cache.set(key, "cached");
    return key;
  }

  private Person personWithStamping() {
    Person person = h2Examples.normalEmployee(new LocalDate(2020, 1, 1), Optional.absent());
    PersonDay pd = personDayManager.getOrCreateAndPersistPersonDay(person, DAY);
    Stamping stamping = new Stamping(pd, DAY.toDateTimeAtStartOfDay().plusHours(9)
        .toLocalDateTime());
    stamping.setWay(WayType.in);
    stamping.save();
    pd.getStampings().add(stamping);
    return person;
  }

  @Test
  public void stampingsKeepVacationCache() {
    Person person = personWithStamping();
    Contract contract = person.getContracts().get(0);
    final String current = cached(contract, DAY.getYear());
    final String previous = cached(contract, DAY.getYear() - 1);

    consistencyManager.updatePersonSituationAfterStampings(person.id, DAY);

    assertEquals("cached", Cache.get(current));
    assertEquals("cached", Cache.get(previous));
  }

  @Test
  public void otherChangesEmptyVacationCache() {
    Person person = personWithStamping();
    Contract contract = person.getContracts().get(0);
    final String current = cached(contract, DAY.getYear());
    final String previous = cached(contract, DAY.getYear() - 1);

    consistencyManager.updatePersonSituation(person.id, DAY);

    assertNull(Cache.get(current));
    assertNull(Cache.get(previous));
  }

  /**
   * Il ricalcolo dopo le timbrature aggiorna comunque i giorni: la timbratura senza uscita
   * resta segnalata.
   */
  @Test
  public void stampingsStillRecomputeDays() {
    Person person = personWithStamping();

    consistencyManager.updatePersonSituationAfterStampings(person.id, DAY);

    PersonDay pd = personDayManager.getOrCreateAndPersistPersonDay(person, DAY);
    assertTrue(pd.getTroubles().stream()
        .anyMatch(t -> t.getCause() == Troubles.UNCOUPLED_WORKING));
  }

  /**
   * Se la scan delle assenze corregge dei completamenti, la cache viene svuotata anche dopo le
   * sole timbrature: alcuni codici di completamento riducono la maturazione delle ferie.
   */
  @Test
  public void scannerFixesEmptyVacationCache() {
    absenceService.enumInitializator();
    // i codici di assenza vanno ricaricati per vedere i gruppi appena creati
    JPA.em().flush();
    JPA.em().clear();
    Person person = personWithStamping();
    // un'ora di 661M senza il completamento 661H1, che la scan deve creare
    h2AbsenceSupport.absence(DefaultAbsenceType.A_661M, DAY,
        Optional.of(JustifiedTypeName.specified_minutes), 60, person);
    Contract contract = person.getContracts().get(0);
    final String current = cached(contract, DAY.getYear());

    consistencyManager.updatePersonSituationAfterStampings(person.id, DAY);

    final long replacings = Absence.count("personDay.person = ?1 and absenceType.code = ?2",
        person, DefaultAbsenceType.A_661H1.getCode());
    assertEquals("la scan deve creare il completamento", 1, replacings);
    assertNull(Cache.get(current));
  }
}
