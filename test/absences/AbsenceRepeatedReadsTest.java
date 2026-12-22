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

package absences;

import com.google.common.base.Optional;
import com.google.common.collect.Sets;
import com.google.inject.Inject;
import common.injection.StaticInject;
import dao.absences.AbsenceComponentDao;
import db.h2support.H2Examples;
import db.h2support.base.H2AbsenceSupport;
import java.util.List;
import manager.services.absences.AbsenceService;
import manager.services.absences.model.FetchedAbsences;
import manager.services.absences.model.PeriodChain;
import manager.services.absences.model.VacationSituation;
import manager.services.absences.model.VacationSituation.VacationSummary;
import models.Contract;
import models.Person;
import models.absences.Absence;
import models.absences.AbsenceType;
import models.absences.GroupAbsenceType;
import models.absences.JustifiedType;
import models.absences.JustifiedType.JustifiedTypeName;
import models.absences.definitions.DefaultAbsenceType;
import models.absences.definitions.DefaultGroup;
import org.joda.time.LocalDate;
import org.junit.Before;
import org.junit.Test;
import play.db.jpa.JPA;
import play.test.UnitTest;

/**
 * Letture e calcoli ripetuti nell'inserimento e nelle richieste di assenza (#712).
 */
@StaticInject
public class AbsenceRepeatedReadsTest extends UnitTest {

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static H2AbsenceSupport h2AbsenceSupport;
  @Inject
  private static AbsenceService absenceService;
  @Inject
  private static AbsenceComponentDao absenceComponentDao;

  private GroupAbsenceType vacationGroup;
  private Person person;
  private Contract contract;
  private int year;

  /**
   * Dipendente dal 2019 con ferie usate nell'anno precedente e nell'anno corrente.
   */
  @Before
  public void employee() {
    absenceService.enumInitializator();
    JPA.em().flush();
    JPA.em().clear();
    vacationGroup = absenceComponentDao
        .groupAbsenceTypeByName(DefaultGroup.FERIE_CNR.name()).get();
    year = LocalDate.now().getYear();
    person = h2Examples.normalEmployee(new LocalDate(2019, 1, 1), Optional.absent());
    h2AbsenceSupport.absence(DefaultAbsenceType.A_32, new LocalDate(year - 1, 7, 1),
        Optional.absent(), 0, person);
    h2AbsenceSupport.absence(DefaultAbsenceType.A_31, new LocalDate(year, 1, 15),
        Optional.absent(), 0, person);
    h2AbsenceSupport.absence(DefaultAbsenceType.A_32, new LocalDate(year, 3, 2),
        Optional.absent(), 0, person);
    person.refresh();
    contract = person.getContracts().get(0);
  }

  private static void assertSameSummary(String message, VacationSummary expected,
      VacationSummary actual) {
    if (expected == null) {
      assertNull(message, actual);
      return;
    }
    assertEquals(message + ": data", expected.date, actual.date);
    assertEquals(message + ": totali", expected.total(), actual.total());
    assertEquals(message + ": maturate", expected.accrued(), actual.accrued());
    assertEquals(message + ": usate", expected.used(), actual.used());
    assertEquals(message + ": utilizzabili", expected.usable(), actual.usable());
    assertEquals(message + ": scadute", expected.expired(), actual.expired());
    assertEquals(message + ": rimanenti", expected.usableTotal(), actual.usableTotal());
  }

  private static void assertSameSituation(VacationSituation expected,
      VacationSituation actual) {
    assertEquals(expected.date, actual.date);
    assertSameSummary("anno precedente", expected.lastYear, actual.lastYear);
    assertSameSummary("anno corrente", expected.currentYear, actual.currentYear);
    assertSameSummary("permessi", expected.permissions, actual.permissions);
  }

  /**
   * La situazione ferie costruita dalla catena residuale di oggi è uguale a quella calcolata
   * da zero.
   */
  @Test
  public void vacationSituationFromResidualChain() {
    final VacationSituation expected = absenceService.buildVacationSituation(contract, year,
        vacationGroup, Optional.absent(), false);
    final PeriodChain chain = absenceService.residual(person, vacationGroup, LocalDate.now());

    assertSameSituation(expected,
        absenceService.buildVacationSituation(contract, year, vacationGroup, chain));
  }

  /**
   * Una catena a un'altra data non viene usata: la situazione resta quella di oggi.
   */
  @Test
  public void chainAtOtherDateIsIgnored() {
    final VacationSituation expected = absenceService.buildVacationSituation(contract, year,
        vacationGroup, Optional.absent(), false);
    final PeriodChain otherDate = absenceService.residual(person, vacationGroup,
        new LocalDate(year - 1, 12, 31));

    assertSameSituation(expected,
        absenceService.buildVacationSituation(contract, year, vacationGroup, otherDate));
  }

  /**
   * Le assenze di uno stesso intervallo e degli stessi codici vengono lette una sola volta
   * nella simulazione: un'assenza aggiunta dopo la prima lettura non compare.
   */
  @Test
  public void fetchedAbsencesReadOnce() {
    final FetchedAbsences fetched = new FetchedAbsences();
    final LocalDate begin = new LocalDate(year, 1, 1);
    final LocalDate end = new LocalDate(year, 12, 31);
    final List<Absence> first = fetched.orderedAbsences(absenceComponentDao, person, begin, end,
        Sets.newHashSet());
    assertEquals(2, first.size());

    h2AbsenceSupport.absence(DefaultAbsenceType.A_31, new LocalDate(year, 4, 7),
        Optional.absent(), 0, person);

    assertEquals(2, fetched.orderedAbsences(absenceComponentDao, person, begin, end,
        Sets.newHashSet()).size());
    // un altro intervallo viene letto
    assertEquals(3, fetched.orderedAbsences(absenceComponentDao, person, begin,
        new LocalDate(year, 6, 30), Sets.newHashSet()).size());
    // un altro insieme di codici viene letto
    assertEquals(1, fetched.orderedAbsences(absenceComponentDao, person, begin, end,
        Sets.newHashSet(absenceComponentDao.absenceTypeByCode("32").get())).size());
  }

  /**
   * Ogni chiamata restituisce una nuova lista: chi la modifica non cambia le letture successive.
   */
  @Test
  public void fetchedAbsencesReturnsCopies() {
    final FetchedAbsences fetched = new FetchedAbsences();
    final LocalDate begin = new LocalDate(year, 1, 1);
    final LocalDate end = new LocalDate(year, 12, 31);
    fetched.orderedAbsences(absenceComponentDao, person, begin, end, Sets.newHashSet()).clear();

    assertEquals(2, fetched.orderedAbsences(absenceComponentDao, person, begin, end,
        Sets.newHashSet()).size());
  }

  /**
   * La simulazione di dieci giorni di ferie riusa le assenze lette e dà lo stesso esito di un
   * giorno alla volta.
   */
  @Test
  public void insertRangeSameAsSingleDays() {
    final LocalDate from = new LocalDate(year, 9, 7);
    final LocalDate to = from.plusDays(9);
    final JustifiedType allDay = absenceComponentDao
        .getOrBuildJustifiedType(JustifiedTypeName.all_day);
    final AbsenceType vacation = absenceComponentDao
        .absenceTypeByCode(DefaultAbsenceType.A_32.getCode()).get();
    final AbsenceService.InsertReport range = absenceService.insert(person, vacationGroup, from,
        to, vacation, allDay, null, null, false, null);

    int success = 0;
    for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
      success += absenceService.insert(person, vacationGroup, day, day, vacation, allDay, null,
          null, false, null).howManySuccess();
    }
    assertTrue(range.howManySuccess() > 0);
    assertEquals(0, range.criticalErrors.size());
    assertEquals(success, range.howManySuccess());
  }
}
