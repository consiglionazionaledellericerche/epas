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
import java.util.Set;
import manager.services.absences.AbsenceEngineUtility;
import manager.services.absences.AbsenceService;
import manager.services.absences.AbsenceService.InsertReport;
import models.Person;
import models.absences.AbsenceTrouble.AbsenceProblem;
import models.absences.AmountType;
import models.absences.JustifiedType.JustifiedTypeName;
import models.absences.definitions.DefaultAbsenceType;
import models.absences.definitions.DefaultGroup;
import org.joda.time.LocalDate;
import org.junit.Test;
import play.test.UnitTest;

/**
 * I codici che contano anche i giorni di riposo (consideredWeekEnd) scalano un giorno intero
 * dai limiti in ogni sabato e domenica, qualunque sia la festività generale successiva.
 * Prima i weekend seguiti da una festività di sabato o domenica (es. tutti quelli fra
 * l'Epifania e Pasqua) contavano zero.
 */
@StaticInject
public class WeekendAbsenceAmountTest extends UnitTest {

  public static final LocalDate BEGIN_CONTRACT = new LocalDate(2020, 1, 1);
  // Sabato e domenica prima di Pasqua 2024 (domenica 31 marzo)
  public static final LocalDate SATURDAY_BEFORE_EASTER = new LocalDate(2024, 3, 2);
  public static final LocalDate SUNDAY_BEFORE_EASTER = new LocalDate(2024, 3, 3);
  public static final LocalDate EASTER = new LocalDate(2024, 3, 31);
  // Sabato seguito da una festività in un giorno feriale (Ferragosto 2024 è giovedì)
  public static final LocalDate SATURDAY_IN_JULY = new LocalDate(2024, 7, 6);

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
   * Un giorno di riposo vale un giorno intero per i codici che contano il weekend, anche
   * prima di Pasqua e a Pasqua; vale zero per i codici che non contano il weekend.
   */
  @Test
  public void weekendDayCountsOneDay() {
    absenceService.enumInitializator();
    Person person = h2Examples.activeNormalEmployee(BEGIN_CONTRACT);

    for (LocalDate date : new LocalDate[] {SATURDAY_BEFORE_EASTER, SUNDAY_BEFORE_EASTER, EASTER,
        SATURDAY_IN_JULY}) {
      assertEquals(date.toString(), 100, units(person, DefaultAbsenceType.A_45, date));
    }
    assertEquals(0, units(person, DefaultAbsenceType.A_31, SATURDAY_BEFORE_EASTER));
  }

  /**
   * Il congedo matrimoniale (15 giorni) preso dal 1° al 15 marzo 2024, weekend compresi,
   * esaurisce il limite: un altro giorno è oltre il limite.
   */
  @Test
  public void weekendsBeforeEasterCountInTheLimit() {
    absenceService.enumInitializator();
    Person person = h2Examples.activeNormalEmployee(BEGIN_CONTRACT);
    Set<LocalDate> dates = Sets.newHashSet();
    for (int i = 0; i < 15; i++) {
      dates.add(new LocalDate(2024, 3, 1).plusDays(i));
    }
    h2AbsenceSupport.multipleAllDayInstances(person, DefaultAbsenceType.A_45, dates);

    InsertReport report = absenceService.insert(person,
        absenceComponentDao.groupAbsenceTypeByName(DefaultGroup.G_CONGEDO_MATRIMONIO.name())
            .get(), new LocalDate(2024, 3, 18), null,
        absenceComponentDao.absenceTypeByCode(DefaultAbsenceType.A_45.getCode()).get(),
        absenceComponentDao.getOrBuildJustifiedType(JustifiedTypeName.all_day),
        null, null, false, null);

    assertEquals(report.toString(), 0, report.howManySuccess());
    assertTrue(report.toString(), report.insertTemplateRows.stream()
        .flatMap(row -> row.absenceErrors.stream())
        .anyMatch(error -> error.absenceProblem == AbsenceProblem.LimitExceeded));
  }

  private int units(Person person, DefaultAbsenceType type, LocalDate date) {
    return absenceEngineUtility.absenceJustifiedAmount(person,
        h2AbsenceSupport.absenceInstance(type, date, Optional.of(JustifiedTypeName.all_day), 0),
        AmountType.units);
  }
}
