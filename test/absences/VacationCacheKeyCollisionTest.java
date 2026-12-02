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
import manager.services.absences.model.VacationSituation.VacationSituationCached;
import manager.services.absences.model.VacationSituation.VacationSummary;
import manager.services.absences.model.VacationSituation.VacationSummary.TypeSummary;
import manager.services.absences.model.VacationSituation.VacationSummaryCached;
import models.Contract;
import models.Person;
import models.absences.GroupAbsenceType;
import models.absences.definitions.DefaultAbsenceType;
import models.absences.definitions.DefaultGroup;
import org.joda.time.LocalDate;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import play.cache.Cache;
import play.test.UnitTest;

/**
 * Situazioni ferie in cache (issue #711): le situazioni di anni diversi non devono condividere
 * i riepiloghi in cache, e una situazione in cache vale solo per la data in cui è stata calcolata.
 */
@StaticInject
public class VacationCacheKeyCollisionTest extends UnitTest {

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static H2AbsenceSupport h2AbsenceSupport;
  @Inject
  private static AbsenceService absenceService;
  @Inject
  private static AbsenceComponentDao absenceComponentDao;

  private GroupAbsenceType group;
  private Contract contract;

  /**
   * Dipendente dal 2019 con ferie dell'anno precedente usate nell'anno precedente e nell'anno
   * corrente.
   */
  @Before
  public void employee() {
    absenceService.enumInitializator();
    group = absenceComponentDao.groupAbsenceTypeByName(DefaultGroup.FERIE_CNR.name()).get();
    final int year = LocalDate.now().getYear();
    Person person = h2Examples.normalEmployee(new LocalDate(2019, 1, 1), Optional.absent());
    h2AbsenceSupport.absence(DefaultAbsenceType.A_32, new LocalDate(year - 1, 7, 1),
        Optional.absent(), 0, person);
    h2AbsenceSupport.absence(DefaultAbsenceType.A_31, new LocalDate(year, 1, 15),
        Optional.absent(), 0, person);
    h2AbsenceSupport.absence(DefaultAbsenceType.A_31, new LocalDate(year, 2, 16),
        Optional.absent(), 0, person);
    h2AbsenceSupport.absence(DefaultAbsenceType.A_32, new LocalDate(year, 3, 2),
        Optional.absent(), 0, person);
    person.refresh();
    contract = person.getContracts().get(0);
  }

  @After
  public void cleanCache() {
    if (contract != null) {
      absenceService.emptyVacationCache(contract);
    }
  }

  private VacationSituation situation(int year, boolean cache) {
    return absenceService.buildVacationSituation(contract, year, group, Optional.absent(), cache);
  }

  private static void assertSameSummary(String message, VacationSummary expected,
      VacationSummaryCached actual) {
    assertEquals(message + ": data", expected.date, actual.date);
    assertEquals(message + ": totali", expected.total(), actual.total);
    assertEquals(message + ": maturate", expected.accrued(), actual.accrued);
    assertEquals(message + ": usate", expected.used(), actual.used);
    assertEquals(message + ": utilizzabili", expected.usable(), actual.usable);
    assertEquals(message + ": scadute", expected.expired(), actual.expired);
    assertEquals(message + ": rimanenti", expected.usableTotal(), actual.usableTotal);
  }

  /**
   * Situazione dell'anno corrente in cache, poi quella dell'anno precedente, poi di nuovo quella
   * dell'anno corrente: le ferie dell'anno precedente sono quelle calcolate a oggi, non al 31/12.
   */
  @Test
  public void previousYearSituationDoesNotChangeCurrentYearSituation() {
    final int year = LocalDate.now().getYear();
    VacationSituation expected = situation(year, false);

    situation(year, true);
    situation(year - 1, true);
    VacationSituation cached = situation(year, true);

    assertSameSummary("ferie " + (year - 1) + " nella situazione " + year,
        expected.lastYear, cached.lastYearCached);
  }

  /**
   * Situazione dell'anno precedente in cache, poi quella dell'anno corrente, poi di nuovo quella
   * dell'anno precedente: le ferie dell'anno precedente sono quelle calcolate al 31/12.
   */
  @Test
  public void currentYearSituationDoesNotChangePreviousYearSituation() {
    final int year = LocalDate.now().getYear();
    VacationSituation expected = situation(year - 1, false);

    situation(year - 1, true);
    situation(year, true);
    VacationSituation cached = situation(year - 1, true);

    assertSameSummary("ferie " + (year - 1) + " nella situazione " + (year - 1),
        expected.currentYear, cached.currentYearCached);
  }

  /**
   * Una situazione in cache calcolata in un altro giorno non viene usata.
   */
  @Test
  public void situationCachedOnAnotherDayIsRecomputed() {
    final int year = LocalDate.now().getYear();
    VacationSituation expected = situation(year, false);

    final LocalDate yesterday = LocalDate.now().minusDays(1);
    VacationSummaryCached stale =
        new VacationSummaryCached(null, year, yesterday, TypeSummary.VACATION);
    Cache.set(AbsenceService.vacationCacheKey(contract, year),
        new VacationSituationCached(yesterday, stale, stale, stale));

    VacationSituation cached = situation(year, true);

    assertSameSummary("ferie " + year, expected.currentYear, cached.currentYearCached);
  }
}
