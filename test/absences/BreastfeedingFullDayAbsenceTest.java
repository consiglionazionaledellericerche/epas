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
import com.google.inject.Inject;
import common.injection.StaticInject;
import dao.absences.AbsenceComponentDao;
import dao.wrapper.IWrapperFactory;
import db.h2support.H2Examples;
import db.h2support.base.H2AbsenceSupport;
import jobs.WorkingTimeTypeAdjust;
import manager.AbsenceManager;
import manager.ContractManager;
import manager.PersonDayManager;
import manager.response.AbsenceInsertReport;
import manager.response.AbsencesResponse;
import manager.services.absences.AbsenceEngineUtility;
import manager.services.absences.AbsenceService;
import models.Contract;
import models.Person;
import models.PersonDay;
import models.WorkingTimeType;
import models.absences.Absence;
import models.absences.AbsenceType;
import models.absences.AmountType;
import models.absences.JustifiedType.JustifiedTypeName;
import models.absences.definitions.DefaultAbsenceType;
import org.joda.time.LocalDate;
import org.joda.time.YearMonth;
import org.junit.Test;
import play.db.jpa.JPA;
import play.test.UnitTest;

/**
 * Con l'orario di allattamento il 631G e il 91 tolgono l'orario normale (7 ore e 12) invece
 * delle 5 ore e 12 dell'orario, per le assenze dal 1° dicembre 2026 (#846).
 */
@StaticInject
public class BreastfeedingFullDayAbsenceTest extends UnitTest {

  private static final LocalDate BEGIN_CONTRACT = new LocalDate(2026, 11, 1);
  // Mercoledì prima e dopo la decorrenza
  private static final LocalDate BEFORE = new LocalDate(2026, 11, 25);
  private static final LocalDate AFTER = new LocalDate(2026, 12, 2);
  private static final int BREASTFEEDING_TIME = 312;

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
  @Inject
  private static AbsenceManager absenceManager;
  @Inject
  private static PersonDayManager personDayManager;
  @Inject
  private static ContractManager contractManager;
  @Inject
  private static IWrapperFactory wrapperFactory;

  /**
   * Solo 631G e 91, solo con l'orario di allattamento, solo dalla decorrenza e solo nei giorni
   * lavorativi.
   */
  @Test
  public void fullDayAbsenceTimeRules() {
    WorkingTimeType breastfeeding = new WorkingTimeType();
    breastfeeding.setDescription("Orario allattamento sede");
    WorkingTimeType normal = new WorkingTimeType();
    normal.setDescription("Normale");

    assertTrue(breastfeeding.isBreastfeeding());
    assertFalse(normal.isBreastfeeding());
    assertEquals(432, breastfeeding.fullDayAbsenceTime("631G", AFTER, BREASTFEEDING_TIME));
    assertEquals(432, breastfeeding.fullDayAbsenceTime("91", AFTER, BREASTFEEDING_TIME));
    assertEquals(432, breastfeeding.fullDayAbsenceTime("91",
        WorkingTimeType.BREASTFEEDING_FULL_DAY_FROM, BREASTFEEDING_TIME));
    assertEquals(BREASTFEEDING_TIME,
        breastfeeding.fullDayAbsenceTime("91", BEFORE, BREASTFEEDING_TIME));
    assertEquals(BREASTFEEDING_TIME,
        breastfeeding.fullDayAbsenceTime("91F", AFTER, BREASTFEEDING_TIME));
    assertEquals(BREASTFEEDING_TIME,
        breastfeeding.fullDayAbsenceTime(null, AFTER, BREASTFEEDING_TIME));
    assertEquals(0, breastfeeding.fullDayAbsenceTime("91", AFTER, 0));
    assertEquals(216, normal.fullDayAbsenceTime("91", AFTER, 216));
  }

  /**
   * Il job di avvio toglie l'adeguamento dei limiti agli orari che 631G e 91 trattano come
   * allattamento, comunque sia scritta la descrizione.
   */
  @Test
  public void adjustJobRecognizesBreastfeedingLikeAbsences() {
    WorkingTimeType breastfeeding = new WorkingTimeType();
    breastfeeding.setDescription("ORARIO ALLATTAMENTO " + java.util.UUID.randomUUID());
    breastfeeding.save();
    WorkingTimeType normal = new WorkingTimeType();
    normal.setDescription("Orario normale " + java.util.UUID.randomUUID());
    normal.save();

    new WorkingTimeTypeAdjust().doJob();

    breastfeeding.refresh();
    normal.refresh();
    assertFalse(breastfeeding.isEnableAdjustmentForQuantity());
    assertTrue(normal.isEnableAdjustmentForQuantity());
  }

  /**
   * Il 631G toglie 7 ore e 12 dal limite delle visite mediche dal 1° dicembre 2026, 5 ore e 12
   * prima; in percentuale resta un giorno intero.
   */
  @Test
  public void medicalVisitTakesNormalTime() {
    absenceService.enumInitializator();
    Person person = h2Examples.activeBreastfeedingEmployee(BEGIN_CONTRACT);

    assertEquals(432, amount(person, DefaultAbsenceType.A_631G, AFTER, AmountType.minutes));
    assertEquals(BREASTFEEDING_TIME,
        amount(person, DefaultAbsenceType.A_631G, BEFORE, AmountType.minutes));
    assertEquals(100, amount(person, DefaultAbsenceType.A_631G, AFTER, AmountType.units));
    // Gli altri codici giornalieri continuano a togliere l'orario del giorno
    assertEquals(BREASTFEEDING_TIME,
        amount(person, DefaultAbsenceType.A_91F, AFTER, AmountType.minutes));
  }

  /**
   * Il riepilogo mensile toglie 7 ore e 12 per il 91 dal 1° dicembre 2026, 5 ore e 12 prima.
   */
  @Test
  public void compensatoryRestTakesNormalTimeInRecap() {
    absenceService.enumInitializator();
    Person person = h2Examples.activeBreastfeedingEmployee(BEGIN_CONTRACT);
    Contract contract = person.getContracts().get(0);
    compensatoryRest(person, BEFORE);
    compensatoryRest(person, AFTER);

    contractManager.recomputeContract(contract, Optional.of(BEGIN_CONTRACT), false, false);

    assertEquals(BREASTFEEDING_TIME, compensatoryRestMinutes(contract, new YearMonth(BEFORE)));
    assertEquals(432, compensatoryRestMinutes(contract, new YearMonth(AFTER)));
  }

  /**
   * Il 91 si può inserire solo se il residuo copre 7 ore e 12.
   */
  @Test
  public void compensatoryRestNeedsNormalTimeResidual() {
    absenceService.enumInitializator();
    assertFalse(canInsertCompensatoryRest(400));
    assertTrue(canInsertCompensatoryRest(432));
  }

  /**
   * Se un 91 il 2 dicembre 2026 è inseribile con il residuo indicato al 1° dicembre.
   */
  private boolean canInsertCompensatoryRest(int residual) {
    Person person = h2Examples.activeBreastfeedingEmployee(BEGIN_CONTRACT);
    Contract contract = person.getContracts().get(0);
    contract.setSourceDateResidual(AFTER.minusDays(1));
    contract.setSourceRemainingMinutesLastYear(0);
    contract.setSourceRemainingMinutesCurrentYear(residual);
    contract.setSourceRemainingMealTicket(0);
    contract.save();
    JPA.em().flush();
    person.refresh();

    // Nella base di dati dei test il 91 non ha qualifiche associate
    AbsenceType compensatoryRest = absenceComponentDao.absenceTypeByCode("91").get();
    if (!compensatoryRest.getQualifications().contains(person.getQualification())) {
      compensatoryRest.getQualifications().add(person.getQualification());
      compensatoryRest.save();
    }

    AbsenceInsertReport report = absenceManager.insertAbsenceSimulation(person, AFTER,
        Optional.absent(), compensatoryRest, Optional.absent(), Optional.absent(),
        Optional.absent());
    assertEquals(report.getWarnings().toString(), 1, report.getAbsences().size());
    AbsencesResponse response = report.getAbsences().get(0);
    if (!response.isInsertSucceeded()) {
      assertEquals(AbsencesResponse.MONTE_ORE_INSUFFICIENTE, response.getWarning());
    }
    return response.isInsertSucceeded();
  }

  private int amount(Person person, DefaultAbsenceType type, LocalDate date,
      AmountType amountType) {
    return absenceEngineUtility.absenceJustifiedAmount(person,
        h2AbsenceSupport.absenceInstance(type, date, Optional.of(JustifiedTypeName.all_day), 0),
        amountType);
  }

  /**
   * Riposo compensativo (91) nel giorno indicato.
   */
  private void compensatoryRest(Person person, LocalDate date) {
    PersonDay personDay = personDayManager.getOrCreateAndPersistPersonDay(person, date);
    Absence absence = new Absence();
    absence.setPersonDay(personDay);
    absence.setAbsenceType(absenceComponentDao.absenceTypeByCode("91").get());
    absence.setJustifiedType(
        absenceComponentDao.getOrBuildJustifiedType(JustifiedTypeName.all_day));
    absence.save();
    personDay.getAbsences().add(absence);
    personDay.save();
    JPA.em().flush();
  }

  /**
   * Minuti tolti dal residuo per i riposi compensativi nel riepilogo del mese.
   */
  private int compensatoryRestMinutes(Contract contract, YearMonth yearMonth) {
    contract.refresh();
    return wrapperFactory.create(contract).getContractMonthRecap(yearMonth).get()
        .getRiposiCompensativiMinutiPrint();
  }
}
