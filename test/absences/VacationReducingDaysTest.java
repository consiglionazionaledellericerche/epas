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
import manager.services.absences.model.VacationSituation;
import models.Person;
import models.absences.GroupAbsenceType;
import models.absences.JustifiedType.JustifiedTypeName;
import models.absences.definitions.DefaultAbsenceType;
import models.absences.definitions.DefaultGroup;
import org.joda.time.LocalDate;
import org.junit.Test;
import play.test.UnitTest;

/**
 * Le assenze che riducono la maturazione di ferie e permessi si imputano al piano ferie in cui
 * sono state prese: quando il piano ferie cambia durante l'anno ogni piano viene ridotto solo
 * dalle sue assenze, senza sommarle a partire dalla fine dell'anno.
 */
@StaticInject
public class VacationReducingDaysTest extends UnitTest {

  private static final int YEAR = 2026;
  private static final LocalDate RECAP_DATE = new LocalDate(YEAR, 12, 31);

  /** Con inizio contratto 02/10/2023 il piano passa da 26+4 a 28+4 il 02/10/2026. */
  private static final LocalDate PLAN_CHANGE_CONTRACT_BEGIN = new LocalDate(2023, 10, 2);

  /** Giorni di assenza presi durante il piano 26+4 (01/01 - 01/10/2026). */
  private static final LocalDate[] OLD_PLAN_DATES = {
      new LocalDate(YEAR, 6, 9), new LocalDate(YEAR, 6, 10), new LocalDate(YEAR, 6, 11),
      new LocalDate(YEAR, 6, 12), new LocalDate(YEAR, 6, 17), new LocalDate(YEAR, 6, 18),
      new LocalDate(YEAR, 6, 19), new LocalDate(YEAR, 7, 1), new LocalDate(YEAR, 7, 2),
      new LocalDate(YEAR, 8, 24), new LocalDate(YEAR, 8, 25), new LocalDate(YEAR, 8, 26),
      new LocalDate(YEAR, 9, 10), new LocalDate(YEAR, 9, 11)};

  /** Giorni di assenza presi durante il piano 28+4 (dal 02/10/2026). */
  private static final LocalDate[] NEW_PLAN_DATES = {
      new LocalDate(YEAR, 10, 19), new LocalDate(YEAR, 11, 4), new LocalDate(YEAR, 11, 5)};

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static H2AbsenceSupport h2AbsenceSupport;
  @Inject
  private static AbsenceService absenceService;
  @Inject
  private static AbsenceComponentDao absenceComponentDao;

  private void reducingAbsences(Person person, LocalDate... dates) {
    for (LocalDate date : dates) {
      h2AbsenceSupport.absence(DefaultAbsenceType.A_13, date,
          Optional.of(JustifiedTypeName.all_day), 0, person);
    }
  }

  private VacationSituation situation(Person person) {
    GroupAbsenceType vacationGroup = absenceComponentDao
        .groupAbsenceTypeByName(DefaultGroup.FERIE_CNR.name()).get();
    return absenceService.buildVacationSituation(person.getContracts().get(0), YEAR,
        vacationGroup, Optional.of(RECAP_DATE), false);
  }

  /**
   * 14 giorni di riduzione nel 26+4 e 3 nel 28+4: nessuno dei due piani ha abbastanza giorni
   * per svuotare il proprio ultimo periodo di maturazione (16 giorni), quindi si maturano
   * 19 + 7 = 26 giorni. Sommando i 17 giorni dalla fine dell'anno se ne perdevano 3.
   */
  @Test
  public void reducingDaysAreSplitByVacationPeriod() {
    absenceService.enumInitializator();
    Person person = h2Examples.normalEmployee(PLAN_CHANGE_CONTRACT_BEGIN, Optional.absent());
    reducingAbsences(person, OLD_PLAN_DATES);
    reducingAbsences(person, NEW_PLAN_DATES);

    VacationSituation situation = situation(person);

    assertEquals(17, situation.currentYear.postPartum().size());
    assertEquals(26, situation.currentYear.total());
    assertEquals(4, situation.permissions.total());
  }

  /**
   * 17 giorni di riduzione tutti nel 26+4: si svuota l'ultimo periodo del 26+4
   * (16/09 - 01/10, 2 giorni) e il 28+4 resta intero.
   */
  @Test
  public void reducingDaysReduceOnlyTheirVacationPeriod() {
    absenceService.enumInitializator();
    Person person = h2Examples.normalEmployee(PLAN_CHANGE_CONTRACT_BEGIN, Optional.absent());
    reducingAbsences(person, OLD_PLAN_DATES);
    reducingAbsences(person, new LocalDate(YEAR, 9, 14), new LocalDate(YEAR, 9, 15),
        new LocalDate(YEAR, 9, 16));

    VacationSituation situation = situation(person);

    assertEquals(17, situation.currentYear.postPartum().size());
    assertEquals(24, situation.currentYear.total());
  }

  /**
   * Con il cambio di piano il 01/11/2026 si maturano 21 (26+4) + 4 (28+4) = 25 giorni e il
   * fix del caso sfortunato aggiunge 1 giorno per arrivare al minimo di 26. Se le assenze
   * coprono tutto il 26+4 si perdono i suoi 21 giorni ma non l'integrazione annuale.
   */
  @Test
  public void reducingDaysKeepUnluckyIntegration() {
    absenceService.enumInitializator();
    Person person = h2Examples.normalEmployee(new LocalDate(2023, 11, 1), Optional.absent());

    assertEquals(26, situation(person).currentYear.total());

    for (LocalDate date = new LocalDate(YEAR, 1, 1); date.isBefore(new LocalDate(YEAR, 11, 1));
        date = date.plusDays(1)) {
      reducingAbsences(person, date);
    }

    VacationSituation situation = situation(person);

    assertEquals(304, situation.currentYear.postPartum().size());
    assertEquals(5, situation.currentYear.total());
  }

  /**
   * Se le assenze coprono tutto l'anno non matura nulla: si perde anche l'integrazione al
   * minimo annuale.
   */
  @Test
  public void wholeYearReducedLosesUnluckyIntegration() {
    absenceService.enumInitializator();
    Person person = h2Examples.normalEmployee(new LocalDate(2023, 11, 1), Optional.absent());

    for (LocalDate date = new LocalDate(YEAR, 1, 1); date.getYear() == YEAR;
        date = date.plusDays(1)) {
      reducingAbsences(person, date);
    }

    VacationSituation situation = situation(person);

    assertEquals(365, situation.currentYear.postPartum().size());
    assertEquals(0, situation.currentYear.total());
    assertEquals(0, situation.permissions.total());
  }

  /**
   * Con un solo piano ferie nell'anno il comportamento non cambia: 17 giorni svuotano
   * l'ultimo periodo dell'anno (16/12 - 31/12, 3 giorni).
   */
  @Test
  public void singleVacationPeriodIsUnchanged() {
    absenceService.enumInitializator();
    Person person = h2Examples.normalEmployee(new LocalDate(2020, 1, 1), Optional.absent());
    reducingAbsences(person, OLD_PLAN_DATES);
    reducingAbsences(person, NEW_PLAN_DATES);

    VacationSituation situation = situation(person);

    assertEquals(17, situation.currentYear.postPartum().size());
    assertEquals(25, situation.currentYear.total());
  }
}
