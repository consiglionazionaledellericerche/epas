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

package manager.attestati.service;

import org.junit.Test;
import play.test.UnitTest;

/**
 * Ripartizione dei buoni pasto del mese tra le sedi di una persona trasferita.
 */
public class OfficeMealTicketsTest extends UnitTest {

  /**
   * Qualunque sia la ripartizione, la somma delle parti è uguale ai buoni del mese e nessuna
   * parte è negativa.
   */
  @Test
  public void sharesAddUpToTheMonth() {
    for (int papery = 0; papery <= 12; papery++) {
      for (int electronic = 0; electronic <= 12; electronic++) {
        for (int first = 0; first <= 8; first++) {
          for (int second = 0; second <= 8; second++) {
            final int third = 3;
            final int month = first + second + third;
            final int[] a = PersonMonthlySituationData
                .officeMealTickets(papery, electronic, 0, first, month);
            final int[] b = PersonMonthlySituationData
                .officeMealTickets(papery, electronic, first, second, month);
            final int[] c = PersonMonthlySituationData
                .officeMealTickets(papery, electronic, first + second, third, month);
            assertEquals(papery, a[0] + b[0] + c[0]);
            assertEquals(electronic, a[1] + b[1] + c[1]);
            for (int[] share : new int[][] {a, b, c}) {
              assertTrue(share[0] >= 0 && share[1] >= 0);
            }
          }
        }
      }
    }
  }

  @Test
  public void halfTicketsAreNotDuplicated() {
    // un buono in meno del maturato: arrotondando le singole parti sarebbero 2 + 2 = 4
    assertEquals(3, PersonMonthlySituationData.officeMealTickets(3, 0, 0, 2, 4)[0]
        + PersonMonthlySituationData.officeMealTickets(3, 0, 2, 2, 4)[0]);
  }

  @Test
  public void noTicketsInMonth() {
    assertEquals(0, PersonMonthlySituationData.officeMealTickets(0, 0, 0, 0, 0)[0]);
  }
}
