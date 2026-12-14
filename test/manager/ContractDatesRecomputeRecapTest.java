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

import com.google.inject.Inject;
import common.injection.StaticInject;
import it.cnr.iit.epas.DateInterval;
import manager.recaps.recomputation.RecomputeRecap;
import org.joda.time.LocalDate;
import org.junit.Test;
import play.test.UnitTest;

/**
 * Riepilogo dei ricalcoli mostrato quando cambiano le date di un contratto: la giornata di oggi
 * va ricalcolata come le precedenti (#770).
 */
@StaticInject
public class ContractDatesRecomputeRecapTest extends UnitTest {

  @Inject
  private static PeriodManager periodManager;

  private RecomputeRecap recap(LocalDate previousBegin, LocalDate previousEnd,
      LocalDate newBegin, LocalDate newEnd) {
    return periodManager.buildTargetRecap(new DateInterval(previousBegin, previousEnd),
        new DateInterval(newBegin, newEnd), false);
  }

  @Test
  public void beginMovedToTodayRecomputesToday() {
    LocalDate today = LocalDate.now();
    RecomputeRecap recap = recap(today.plusDays(10), null, today, null);
    assertTrue(recap.needRecomputation);
    assertEquals(today, recap.recomputeFrom);
    assertEquals(today, recap.recomputeTo.get());
    assertEquals(1, recap.days);
  }

  @Test
  public void beginMovedToPastRecomputesFromBegin() {
    LocalDate today = LocalDate.now();
    RecomputeRecap recap = recap(today.plusDays(10), null, today.minusDays(4), null);
    assertTrue(recap.needRecomputation);
    assertEquals(today.minusDays(4), recap.recomputeFrom);
    assertEquals(today, recap.recomputeTo.get());
    assertEquals(5, recap.days);
  }

  @Test
  public void beginMovedToFutureNeedsNoRecomputation() {
    LocalDate today = LocalDate.now();
    RecomputeRecap recap = recap(today.plusDays(10), null, today.plusDays(1), null);
    assertFalse(recap.needRecomputation);
    assertEquals(0, recap.days);
  }

  @Test
  public void contractEndingTodayExtendedRecomputesToday() {
    LocalDate today = LocalDate.now();
    LocalDate begin = today.minusYears(1);
    RecomputeRecap recap = recap(begin, today, begin, today.plusMonths(6));
    assertTrue(recap.needRecomputation);
    assertEquals(today, recap.recomputeFrom);
    assertEquals(today, recap.recomputeTo.get());
    assertEquals(1, recap.days);
  }

  @Test
  public void bothDatesChangedRecomputesFromEarliest() {
    LocalDate today = LocalDate.now();
    LocalDate previousEnd = today.minusMonths(1);
    RecomputeRecap recap = recap(today.minusYears(1), previousEnd, today, null);
    assertTrue(recap.needRecomputation);
    assertEquals(previousEnd, recap.recomputeFrom);
    assertEquals(today, recap.recomputeTo.get());
  }

  @Test
  public void contractEndingInFutureExtendedNeedsNoRecomputation() {
    LocalDate today = LocalDate.now();
    LocalDate begin = today.minusYears(1);
    RecomputeRecap recap = recap(begin, today.plusDays(1), begin, today.plusMonths(6));
    assertFalse(recap.needRecomputation);
    assertEquals(0, recap.days);
  }
}
