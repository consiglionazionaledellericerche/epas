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
import java.util.ArrayList;
import java.util.List;
import manager.services.absences.AbsenceService;
import models.Contract;
import models.Person;
import models.PersonDay;
import models.Stamping;
import models.Stamping.WayType;
import models.enumerate.Troubles;
import org.joda.time.LocalDate;
import org.junit.After;
import org.junit.Test;
import play.cache.Cache;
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
  private static StampingManager stampingManager;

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
}
