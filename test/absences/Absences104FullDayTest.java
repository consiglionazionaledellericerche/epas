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
import db.h2support.H2Examples;
import db.h2support.base.H2AbsenceSupport;
import manager.services.absences.AbsenceService;
import manager.services.absences.model.AbsencePeriod;
import manager.services.absences.model.PeriodChain;
import models.Person;
import models.absences.GroupAbsenceType;
import models.absences.definitions.DefaultAbsenceType;
import models.absences.definitions.DefaultGroup;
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
  private static final LocalDate BEGIN_2018 = new LocalDate(2018, 1, 1);
  private static final LocalDate MONDAY = new LocalDate(2018, 8, 6);

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static H2AbsenceSupport h2AbsenceSupport;
  @Inject
  private static AbsenceComponentDao absenceComponentDao;
  @Inject
  private static AbsenceService absenceService;

  private AbsencePeriod period(Person person, DefaultAbsenceType code, DefaultGroup group) {
    h2AbsenceSupport.absence(code, MONDAY, Optional.absent(), 0, person);
    absenceService.scanner(person, BEGIN_2018);
    GroupAbsenceType groupAbsenceType =
        absenceComponentDao.groupAbsenceTypeByName(group.name()).get();
    PeriodChain residual = absenceService.residual(person, groupAbsenceType, MONDAY);
    return residual.periods.iterator().next();
  }

  /**
   * Ad Attestati la giornata intera in ore si invia con il codice giornaliero.
   */
  @Test
  public void certificationCodesAreDailyCodes() {
    absenceService.enumInitializator();
    assertEquals("18", certificateCode(DefaultAbsenceType.A_18G));
    assertEquals("182", certificateCode(DefaultAbsenceType.A_182G));
    assertEquals("183", certificateCode(DefaultAbsenceType.A_183G));
    assertEquals("184", certificateCode(DefaultAbsenceType.A_184G));
    assertEquals("19", certificateCode(DefaultAbsenceType.A_19G));
  }

  private String certificateCode(DefaultAbsenceType type) {
    return absenceComponentDao.absenceTypeByCode(type.getCode()).get().getCertificateCode();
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
