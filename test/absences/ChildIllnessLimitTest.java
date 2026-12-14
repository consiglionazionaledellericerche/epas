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
import it.cnr.iit.epas.DateInterval;
import java.util.Set;
import manager.services.absences.AbsenceEngineUtility;
import manager.services.absences.AbsenceService;
import manager.services.absences.AbsenceService.InsertReport;
import models.Person;
import models.PersonChildren;
import models.absences.AbsenceTrouble.AbsenceProblem;
import models.absences.GroupAbsenceType;
import models.absences.GroupAbsenceType.PeriodType;
import models.absences.JustifiedType.JustifiedTypeName;
import models.absences.definitions.DefaultAbsenceType;
import models.absences.definitions.DefaultGroup;
import org.joda.time.LocalDate;
import org.junit.Test;
import play.test.UnitTest;

/**
 * Limiti dei codici di malattia figlio (issue #800): per ogni figlio 12 per 30 giorni per anno
 * di vita fino a 3 anni, 14 senza limiti fino a 3 anni, 13 per 10 giorni per anno di vita
 * da 3 a 14 anni.
 */
@StaticInject
public class ChildIllnessLimitTest extends UnitTest {

  public static final LocalDate BEGIN_CONTRACT = new LocalDate(2020, 1, 1);
  // Primo figlio: compie 2 anni il 15/06/2024 e 3 anni il 15/06/2025
  public static final LocalDate FIRST_CHILD_BIRTH = new LocalDate(2022, 6, 15);

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static H2AbsenceSupport h2AbsenceSupport;
  @Inject
  private static AbsenceService absenceService;
  @Inject
  private static AbsenceComponentDao absenceComponentDao;
  @Inject
  private static AbsenceEngineUtility absenceEngineUtility;

  /**
   * L'anno di vita del figlio va da un compleanno al giorno prima del successivo, anche per
   * i nati il 29 febbraio. Le fasce di età intere restano invariate.
   */
  @Test
  public void lifeYearInterval() {
    assertInterval(new DateInterval(new LocalDate(2024, 6, 15), new LocalDate(2025, 6, 14)),
        PeriodType.child1_0_3_lifeyear.getChildPeriodInterval(FIRST_CHILD_BIRTH,
            new LocalDate(2024, 9, 2)));
    assertInterval(new DateInterval(new LocalDate(2024, 6, 15), new LocalDate(2025, 6, 14)),
        PeriodType.child1_0_3_lifeyear.getChildPeriodInterval(FIRST_CHILD_BIRTH,
            new LocalDate(2024, 6, 15)));
    assertInterval(new DateInterval(new LocalDate(2023, 6, 15), new LocalDate(2024, 6, 14)),
        PeriodType.child1_0_3_lifeyear.getChildPeriodInterval(FIRST_CHILD_BIRTH,
            new LocalDate(2024, 6, 14)));

    LocalDate leapBirth = new LocalDate(2020, 2, 29);
    assertInterval(new DateInterval(new LocalDate(2021, 2, 28), new LocalDate(2022, 2, 27)),
        PeriodType.child1_0_3_lifeyear.getChildPeriodInterval(leapBirth,
            new LocalDate(2021, 3, 1)));
    assertInterval(new DateInterval(new LocalDate(2020, 2, 29), new LocalDate(2021, 2, 27)),
        PeriodType.child1_0_3_lifeyear.getChildPeriodInterval(leapBirth,
            new LocalDate(2021, 2, 27)));

    assertInterval(PeriodType.child1_0_3.getChildInterval(FIRST_CHILD_BIRTH),
        PeriodType.child1_0_3.getChildPeriodInterval(FIRST_CHILD_BIRTH,
            new LocalDate(2024, 9, 2)));
  }

  /**
   * Il 12 si può prendere per 30 giorni nell'anno di vita: il trentunesimo è oltre il limite,
   * mentre resta prendibile nell'anno di vita precedente.
   */
  @Test
  public void code12LimitedTo30DaysPerLifeYear() {
    absenceService.enumInitializator();
    Person person = employeeWithChildren(FIRST_CHILD_BIRTH);
    allDay(person, DefaultAbsenceType.A_12, new LocalDate(2024, 7, 1), 30);

    assertError(AbsenceProblem.LimitExceeded,
        insert(person, DefaultGroup.MALATTIA_FIGLIO_1, "12", new LocalDate(2024, 9, 2)));
    assertSuccess(insert(person, DefaultGroup.MALATTIA_FIGLIO_1, "12",
        new LocalDate(2024, 6, 14)));
  }

  /**
   * Il 12U dell'altro genitore conta nei 30 giorni del 12.
   */
  @Test
  public void code12UCountsInThe30Days() {
    absenceService.enumInitializator();
    Person person = employeeWithChildren(FIRST_CHILD_BIRTH);
    allDay(person, DefaultAbsenceType.A_12, new LocalDate(2024, 7, 1), 29);
    h2AbsenceSupport.absence(DefaultAbsenceType.A_12U, new LocalDate(2024, 8, 1),
        Optional.of(JustifiedTypeName.all_day_limit), 0, person);

    assertError(AbsenceProblem.LimitExceeded,
        insert(person, DefaultGroup.MALATTIA_FIGLIO_1, "12", new LocalDate(2024, 9, 2)));
  }

  /**
   * Il 14 non ha limiti fino a 3 anni del figlio, anche dopo i 30 giorni di 12.
   */
  @Test
  public void code14WithoutLimitUntil3Years() {
    absenceService.enumInitializator();
    Person person = employeeWithChildren(FIRST_CHILD_BIRTH);
    allDay(person, DefaultAbsenceType.A_12, new LocalDate(2024, 7, 1), 30);
    allDay(person, DefaultAbsenceType.A_14, new LocalDate(2024, 8, 1), 40);

    assertSuccess(insert(person, DefaultGroup.MALATTIA_FIGLIO_1, "14",
        new LocalDate(2024, 10, 1)));
  }

  /**
   * Dai 3 anni del figlio 12 e 14 non si possono più prendere, si prende il 13.
   */
  @Test
  public void codesOutsideChildAgeAreRefused() {
    absenceService.enumInitializator();
    Person person = employeeWithChildren(FIRST_CHILD_BIRTH);
    LocalDate threeYearsOld = new LocalDate(2025, 7, 1);

    assertError(AbsenceProblem.NoChildExist,
        insert(person, DefaultGroup.MALATTIA_FIGLIO_1, "12", threeYearsOld));
    assertError(AbsenceProblem.NoChildExist,
        insert(person, DefaultGroup.MALATTIA_FIGLIO_1, "14", threeYearsOld));
    assertSuccess(insert(person, DefaultGroup.MALATTIA_FIGLIO_1, "13", threeYearsOld));
    // prima dei 3 anni il 13 non si può prendere
    assertError(AbsenceProblem.NoChildExist, insert(person, DefaultGroup.MALATTIA_FIGLIO_1, "13",
        new LocalDate(2025, 6, 14)));
    // dai 14 anni nessun codice
    assertError(AbsenceProblem.NoChildExist, insert(person, DefaultGroup.MALATTIA_FIGLIO_1, "13",
        new LocalDate(2036, 6, 16)));
  }

  /**
   * Il 13 si può prendere per 10 giorni nell'anno di vita; dal compleanno successivo il
   * limite riparte.
   */
  @Test
  public void code13LimitedTo10DaysPerLifeYear() {
    absenceService.enumInitializator();
    Person person = employeeWithChildren(FIRST_CHILD_BIRTH);
    allDay(person, DefaultAbsenceType.A_13, new LocalDate(2025, 7, 1), 10);

    assertError(AbsenceProblem.LimitExceeded,
        insert(person, DefaultGroup.MALATTIA_FIGLIO_1, "13", new LocalDate(2025, 9, 1)));
    assertSuccess(insert(person, DefaultGroup.MALATTIA_FIGLIO_1, "13",
        new LocalDate(2026, 6, 15)));
  }

  /**
   * Senza figli registrati i codici di malattia figlio non si possono inserire.
   */
  @Test
  public void childIsRequired() {
    absenceService.enumInitializator();
    Person person = employeeWithChildren();

    assertError(AbsenceProblem.NoChildExist, insert(person, DefaultGroup.MALATTIA_FIGLIO_1, "12",
        new LocalDate(2024, 9, 2)));
  }

  /**
   * I limiti del secondo figlio dipendono dall'età del secondo figlio, i codici 142-144
   * sono di nuovo validi.
   */
  @Test
  public void secondChildUsesItsOwnAge() {
    absenceService.enumInitializator();
    Person person = employeeWithChildren(new LocalDate(2020, 1, 10), new LocalDate(2023, 3, 1));
    LocalDate date = new LocalDate(2024, 5, 2);

    assertError(AbsenceProblem.NoChildExist,
        insert(person, DefaultGroup.MALATTIA_FIGLIO_1, "12", date));
    assertSuccess(insert(person, DefaultGroup.MALATTIA_FIGLIO_1, "13", date));
    assertSuccess(insert(person, DefaultGroup.MALATTIA_FIGLIO_2, "122", date));
    assertSuccess(insert(person, DefaultGroup.MALATTIA_FIGLIO_2, "142", date));
    assertError(AbsenceProblem.NoChildExist,
        insert(person, DefaultGroup.MALATTIA_FIGLIO_2, "132", date));

    allDay(person, DefaultAbsenceType.A_122, new LocalDate(2024, 6, 3), 30);
    assertError(AbsenceProblem.LimitExceeded,
        insert(person, DefaultGroup.MALATTIA_FIGLIO_2, "122", new LocalDate(2024, 7, 15)));
  }

  /**
   * Per la malattia figlio non c'è la scelta automatica del codice: superati i 30 giorni di
   * 12, un inserimento senza codice non diventa un 14 non retribuito.
   */
  @Test
  public void noAutomaticChoice() {
    absenceService.enumInitializator();
    for (DefaultGroup group : new DefaultGroup[] {DefaultGroup.MALATTIA_FIGLIO_1,
        DefaultGroup.MALATTIA_FIGLIO_1_14, DefaultGroup.MALATTIA_FIGLIO_1_13,
        DefaultGroup.MALATTIA_FIGLIO_5}) {
      assertTrue(group.name(), absenceEngineUtility.automaticJustifiedType(
          absenceComponentDao.groupAbsenceTypeByName(group.name()).get()).isEmpty());
    }
    // la catena dei congedi parentali mantiene la scelta automatica
    assertFalse(absenceEngineUtility.automaticJustifiedType(
        absenceComponentDao.groupAbsenceTypeByName(DefaultGroup.G_23.name()).get()).isEmpty());

    Person person = employeeWithChildren(FIRST_CHILD_BIRTH);
    allDay(person, DefaultAbsenceType.A_12, new LocalDate(2024, 7, 1), 30);
    InsertReport report = absenceService.insert(person,
        absenceComponentDao.groupAbsenceTypeByName(DefaultGroup.MALATTIA_FIGLIO_1.name()).get(),
        new LocalDate(2024, 9, 2), null, null,
        absenceComponentDao.getOrBuildJustifiedType(JustifiedTypeName.all_day),
        null, null, false, null);
    assertEquals(report.toString(), 0, report.howManySuccess());
    assertTrue(report.toString(), report.absencesToPersist.isEmpty());
  }

  private void assertInterval(DateInterval expected, DateInterval actual) {
    assertEquals(expected.getBegin(), actual.getBegin());
    assertEquals(expected.getEnd(), actual.getEnd());
  }

  private Person employeeWithChildren(LocalDate... bornDates) {
    Person person = h2Examples.activeNormalEmployee(BEGIN_CONTRACT);
    for (LocalDate bornDate : bornDates) {
      PersonChildren child = new PersonChildren();
      child.setPerson(person);
      child.setName("Figlio");
      child.setSurname("Di " + person.getSurname());
      child.setBornDate(bornDate);
      child.save();
    }
    return person;
  }

  private void allDay(Person person, DefaultAbsenceType type, LocalDate from, int days) {
    Set<LocalDate> dates = Sets.newHashSet();
    for (int i = 0; i < days; i++) {
      dates.add(from.plusDays(i));
    }
    h2AbsenceSupport.multipleAllDayInstances(person, type, dates);
  }

  private InsertReport insert(Person person, DefaultGroup group, String code, LocalDate date) {
    GroupAbsenceType groupAbsenceType =
        absenceComponentDao.groupAbsenceTypeByName(group.name()).get();
    return absenceService.insert(person, groupAbsenceType, date, null,
        absenceComponentDao.absenceTypeByCode(code).get(),
        absenceComponentDao.getOrBuildJustifiedType(JustifiedTypeName.all_day),
        null, null, false, null);
  }

  private void assertSuccess(InsertReport report) {
    assertEquals(report.toString(), 1, report.howManySuccess());
  }

  private void assertError(AbsenceProblem problem, InsertReport report) {
    assertEquals(report.toString(), 0, report.howManySuccess());
    assertEquals(report.toString(), 1, report.howManyError());
    assertTrue(report.toString(), report.insertTemplateRows.stream()
        .flatMap(row -> row.absenceErrors.stream())
        .anyMatch(error -> error.absenceProblem == problem));
  }
}
