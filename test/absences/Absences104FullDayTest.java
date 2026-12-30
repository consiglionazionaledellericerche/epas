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
import com.google.common.collect.ImmutableSet;
import com.google.inject.Inject;
import common.injection.StaticInject;
import dao.absences.AbsenceComponentDao;
import db.h2support.H2Examples;
import db.h2support.base.H2AbsenceSupport;
import java.util.Set;
import java.util.stream.Collectors;
import manager.attestati.service.PersonMonthlySituationData;
import manager.services.absences.AbsenceCertificationService;
import manager.services.absences.AbsenceService;
import manager.services.absences.AbsenceService.InsertReport;
import manager.services.absences.errors.AbsenceError;
import manager.services.absences.model.AbsencePeriod;
import manager.services.absences.model.PeriodChain;
import models.Certification;
import models.Person;
import models.absences.AbsenceTrouble.AbsenceProblem;
import models.absences.AbsenceType;
import models.absences.GroupAbsenceType;
import models.absences.JustifiedType.JustifiedTypeName;
import models.absences.definitions.DefaultAbsenceType;
import models.absences.definitions.DefaultGroup;
import models.enumerate.CertificationType;
import org.joda.time.LocalDate;
import org.junit.Test;
import play.test.UnitTest;

/**
 * Legge 104 a intera giornata nella fruizione oraria (#591): scala sempre 6 ore, qualunque sia
 * l'orario del giorno, e il limite mensile di 18 ore è riproporzionato sul part time.
 */
@StaticInject
public class Absences104FullDayTest extends UnitTest {

  private static final LocalDate BEGIN_2016 = new LocalDate(2016, 1, 1);
  private static final LocalDate BEGIN_2027 = new LocalDate(2027, 1, 1);
  private static final LocalDate MONDAY = new LocalDate(2027, 2, 1);
  private static final LocalDate MONDAY_2026 = new LocalDate(2026, 11, 2);

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static H2AbsenceSupport h2AbsenceSupport;
  @Inject
  private static AbsenceComponentDao absenceComponentDao;
  @Inject
  private static AbsenceService absenceService;
  @Inject
  private static AbsenceCertificationService absenceCertificationService;
  @Inject
  private static PersonMonthlySituationData personMonthlySituationData;

  private AbsencePeriod period(Person person, DefaultAbsenceType code, DefaultGroup group) {
    h2AbsenceSupport.absence(code, MONDAY, Optional.absent(), 0, person);
    absenceService.scanner(person, BEGIN_2027);
    GroupAbsenceType groupAbsenceType =
        absenceComponentDao.groupAbsenceTypeByName(group.name()).get();
    PeriodChain residual = absenceService.residual(person, groupAbsenceType, MONDAY);
    return residual.periods.iterator().next();
  }

  /**
   * Dal 2027 valgono i codici a intera giornata in ore e scadono i codici giornalieri.
   */
  @Test
  public void fullDayCodesReplaceDailyCodesFrom2027() {
    absenceService.enumInitializator();
    LocalDate lastOld = new LocalDate(2026, 12, 31);
    for (DefaultAbsenceType daily : new DefaultAbsenceType[] {DefaultAbsenceType.A_18,
        DefaultAbsenceType.A_182, DefaultAbsenceType.A_183, DefaultAbsenceType.A_184,
        DefaultAbsenceType.A_19}) {
      assertFalse(daily.name(), type(daily).isExpired(lastOld));
      assertTrue(daily.name(), type(daily).isExpired(BEGIN_2027));
    }
    for (DefaultAbsenceType fullDay : new DefaultAbsenceType[] {DefaultAbsenceType.A_18G,
        DefaultAbsenceType.A_182G, DefaultAbsenceType.A_183G, DefaultAbsenceType.A_184G,
        DefaultAbsenceType.A_19G}) {
      assertTrue(fullDay.name(), type(fullDay).isExpired(lastOld));
      assertFalse(fullDay.name(), type(fullDay).isExpired(BEGIN_2027));
    }
  }

  /**
   * Da Attestati il 18H6 resta il completamento di 6 ore (importato come 18M) anche dal 2027,
   * benché sia anche il codice inviato per il 18G: Attestati non distingue i due casi.
   */
  @Test
  public void certificationImportKeepsCompletionCode() {
    absenceService.enumInitializator();
    assertEquals("18", absenceCertificationService
        .absenceTypeForCertificationCode("18", MONDAY_2026).get().getCode());
    assertEquals("18H6", absenceCertificationService
        .absenceTypeForCertificationCode("18H6", MONDAY).get().getCode());
    assertEquals("183H6", absenceCertificationService
        .absenceTypeForCertificationCode("183H6", MONDAY).get().getCode());
    assertEquals("184H6", absenceCertificationService
        .absenceTypeForCertificationCode("184H6", MONDAY).get().getCode());
    assertEquals("19H6", absenceCertificationService
        .absenceTypeForCertificationCode("19H6", MONDAY).get().getCode());
  }

  /**
   * Dal 2027 18M non può coprire l'intera giornata: va usato 18G.
   */
  @Test
  public void hourlyCodeCannotCoverFullDayFrom2027() {
    absenceService.enumInitializator();
    Person person = h2Examples.activeNormalEmployee(BEGIN_2016);

    assertTrue(hasHourly104FullDay(insert18M(person, MONDAY, 7, 12)));
    assertFalse(hasHourly104FullDay(insert18M(person, MONDAY, 3, 0)));
    assertFalse(hasHourly104FullDay(insert18M(person, MONDAY_2026, 7, 12)));
  }

  private InsertReport insert18M(Person person, LocalDate date, int hours, int minutes) {
    return absenceService.insert(person,
        absenceComponentDao.groupAbsenceTypeByName(
            DefaultGroup.G_18_PARENTI_DIPENDENTIM.name()).get(), date, null,
        type(DefaultAbsenceType.A_18M),
        absenceComponentDao.getOrBuildJustifiedType(JustifiedTypeName.specified_minutes),
        hours, minutes, false, null);
  }

  /**
   * Una giornata intera non si inserisce in un giorno con le ore dello stesso gruppo: ad Attestati
   * le due assenze diventerebbero un solo 18H6. Le ore di un altro gruppo non la impediscono.
   */
  @Test
  public void fullDayIsRejectedOnDayWithHoursOfSameGroup() {
    absenceService.enumInitializator();
    Person person = h2Examples.activeNormalEmployee(BEGIN_2016);
    h2AbsenceSupport.absence(DefaultAbsenceType.A_18M, MONDAY,
        Optional.of(JustifiedTypeName.specified_minutes), 360, person);

    InsertReport sameDay = insertFullDay(person, MONDAY, DefaultAbsenceType.A_18G,
        DefaultGroup.G_18_PARENTI_DIPENDENTIM);
    assertTrue(hasProblem(sameDay, AbsenceProblem.FullDay104WithHours));
    assertTrue(sameDay.absencesToPersist.isEmpty());

    assertEquals(1, insertFullDay(person, MONDAY.plusDays(1), DefaultAbsenceType.A_18G,
        DefaultGroup.G_18_PARENTI_DIPENDENTIM).absencesToPersist.size());
    assertFalse(hasProblem(insertFullDay(person, MONDAY, DefaultAbsenceType.A_182G,
        DefaultGroup.G_182_PARENTI_DIPENDENTIM), AbsenceProblem.FullDay104WithHours));
  }

  /**
   * Ad Attestati la giornata intera e il completamento di 6 ore in giorni consecutivi si inviano
   * come un solo intervallo dello stesso codice; gruppi diversi restano distinti.
   */
  @Test
  public void fullDayIsSentWithSixHoursCode() {
    absenceService.enumInitializator();
    Person person = h2Examples.activeNormalEmployee(BEGIN_2016);
    h2AbsenceSupport.absence(DefaultAbsenceType.A_18G, MONDAY, Optional.absent(), 0, person);
    h2AbsenceSupport.absence(DefaultAbsenceType.A_18M, MONDAY.plusDays(1),
        Optional.of(JustifiedTypeName.specified_minutes), 360, person);
    h2AbsenceSupport.absence(DefaultAbsenceType.A_18H6, MONDAY.plusDays(1), Optional.absent(), 0,
        person);
    h2AbsenceSupport.absence(DefaultAbsenceType.A_183G, MONDAY.plusDays(2), Optional.absent(), 0,
        person);
    h2AbsenceSupport.absence(DefaultAbsenceType.A_184G, MONDAY.plusDays(3), Optional.absent(), 0,
        person);

    Set<String> sent = personMonthlySituationData
        .getCertification(person, MONDAY.getYear(), MONDAY.getMonthOfYear()).values().stream()
        .filter(certification -> certification.getCertificationType() == CertificationType.ABSENCE)
        .map(Certification::getContent).collect(Collectors.toSet());

    assertEquals(ImmutableSet.of("18H6;1;2", "183H6;3;3", "184H6;4;4"), sent);
  }

  private InsertReport insertFullDay(Person person, LocalDate date, DefaultAbsenceType code,
      DefaultGroup group) {
    return absenceService.insert(person,
        absenceComponentDao.groupAbsenceTypeByName(group.name()).get(), date, null, type(code),
        absenceComponentDao.getOrBuildJustifiedType(JustifiedTypeName.all_day), 0, 0, false, null);
  }

  private boolean hasHourly104FullDay(InsertReport report) {
    return hasProblem(report, AbsenceProblem.Hourly104FullDay);
  }

  private boolean hasProblem(InsertReport report, AbsenceProblem expected) {
    return report.insertTemplateRows.stream()
        .flatMap(row -> row.absenceErrors.stream())
        .map((AbsenceError error) -> error.absenceProblem)
        .anyMatch(problem -> problem == expected);
  }

  private AbsenceType type(DefaultAbsenceType type) {
    return absenceComponentDao.absenceTypeByCode(type.getCode()).get();
  }

  /**
   * Ad Attestati la giornata intera in ore si invia con il completamento di 6 ore.
   */
  @Test
  public void certificationCodesAreSixHoursCodes() {
    absenceService.enumInitializator();
    assertEquals("18H6", certificateCode(DefaultAbsenceType.A_18G));
    assertEquals("182H6", certificateCode(DefaultAbsenceType.A_182G));
    assertEquals("183H6", certificateCode(DefaultAbsenceType.A_183G));
    assertEquals("184H6", certificateCode(DefaultAbsenceType.A_184G));
    assertEquals("19H6", certificateCode(DefaultAbsenceType.A_19G));
  }

  private String certificateCode(DefaultAbsenceType type) {
    return type(type).getCertificateCode();
  }

  /**
   * Tempo pieno (7:12): 18G scala 6 ore su un limite di 18.
   */
  @Test
  public void fullTimeTakesSixHours() {
    absenceService.enumInitializator();
    Person person = h2Examples.normalEmployee(BEGIN_2016, Optional.absent());

    AbsencePeriod period =
        period(person, DefaultAbsenceType.A_18G, DefaultGroup.G_18_PARENTI_DIPENDENTIM);

    assertEquals(360, period.getPeriodTakenAmount());
    assertEquals(1080, period.getPeriodTakableAmount());
  }

  /**
   * Part time verticale (3 giorni da 7:12): 19G scala comunque 6 ore. Il limite è riproporzionato
   * con la percentuale intera dell'orario, come per il 661: media 1296 / 5 = 259 minuti, 59% di
   * 432, quindi 1080 * 59% = 637.
   */
  @Test
  public void verticalPartTimeTakesSixHours() {
    absenceService.enumInitializator();
    Person person = h2Examples.activeVerticalPartTimeEmployee(BEGIN_2016);

    AbsencePeriod period =
        period(person, DefaultAbsenceType.A_19G, DefaultGroup.G_19_DIPENDENTIM);

    assertEquals(360, period.getPeriodTakenAmount());
    assertEquals(637, period.getPeriodTakableAmount());
  }

  /**
   * Part time orizzontale al 50% (3:36 al giorno): 182G scala 6 ore su un limite di 9.
   */
  @Test
  public void horizontalPartTimeTakesSixHours() {
    absenceService.enumInitializator();
    Person person = h2Examples.partTime50Employee(BEGIN_2016);

    AbsencePeriod period =
        period(person, DefaultAbsenceType.A_182G, DefaultGroup.G_182_PARENTI_DIPENDENTIM);

    assertEquals(360, period.getPeriodTakenAmount());
    assertEquals(540, period.getPeriodTakableAmount());
  }

  /**
   * Prima del 2027 il limite della 104 in ore resta fisso a 18 ore anche nel part time.
   */
  @Test
  public void limitIsNotAdjustedBefore2027() {
    absenceService.enumInitializator();
    Person person = h2Examples.partTime50Employee(BEGIN_2016);

    h2AbsenceSupport.absence(DefaultAbsenceType.A_18M, MONDAY_2026,
        Optional.of(JustifiedTypeName.specified_minutes), 120, person);
    absenceService.scanner(person, new LocalDate(2026, 1, 1));
    AbsencePeriod period = absenceService.residual(person,
        absenceComponentDao.groupAbsenceTypeByName(
            DefaultGroup.G_18_PARENTI_DIPENDENTIM.name()).get(), MONDAY_2026)
        .periods.iterator().next();

    assertEquals(120, period.getPeriodTakenAmount());
    assertEquals(1080, period.getPeriodTakableAmount());
  }

  /**
   * Il 661G con una media oltre le 6 ore (part time al 90%, 6:29) scala 6 ore, non la media
   * meno un'ora.
   */
  @Test
  public void partTime90661TakesSixHours() {
    absenceService.enumInitializator();
    Person person = h2Examples.activePartTime90Employee(BEGIN_2016);

    AbsencePeriod period = period(person, DefaultAbsenceType.A_661G, DefaultGroup.G_661);

    assertEquals(360, period.getPeriodTakenAmount());
  }

  /**
   * Il 661G nel part time verticale resta "media giornaliera - 1 ora": 1296 / 5 - 60.
   */
  @Test
  public void verticalPartTime661UsesAverage() {
    absenceService.enumInitializator();
    Person person = h2Examples.activeVerticalPartTimeEmployee(BEGIN_2016);

    AbsencePeriod period = period(person, DefaultAbsenceType.A_661G, DefaultGroup.G_661);

    assertEquals(199, period.getPeriodTakenAmount());
  }

}
