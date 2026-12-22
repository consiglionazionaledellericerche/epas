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

package manager.recaps;

import com.google.common.collect.ImmutableList;
import java.util.List;
import models.Person;
import models.PersonDay;
import models.absences.Absence;
import models.absences.JustifiedType;
import models.absences.JustifiedType.JustifiedTypeName;
import org.joda.time.LocalDate;
import org.junit.Test;
import play.test.UnitTest;

/**
 * Le celle del tabellone delle assenze annuali: giorni esistenti nel mese e assenze del giorno.
 */
public class YearlyAbsencesRecapTest extends UnitTest {

  /**
   * I giorni oltre la fine del mese non esistono, tenendo conto degli anni bisestili.
   */
  @Test
  public void existsDayFollowsTheLengthOfTheMonth() {
    final YearlyAbsencesRecap recap2025 = new YearlyAbsencesRecap(new Person(), 2025,
        ImmutableList.of());
    assertTrue(recap2025.existsDay(1, 31));
    assertTrue(recap2025.existsDay(2, 28));
    assertFalse(recap2025.existsDay(2, 29));
    assertFalse(recap2025.existsDay(4, 31));

    final YearlyAbsencesRecap recap2024 = new YearlyAbsencesRecap(new Person(), 2024,
        ImmutableList.of());
    assertTrue(recap2024.existsDay(2, 29));
    assertFalse(recap2024.existsDay(2, 30));
  }

  /**
   * Ogni assenza è nella cella del proprio mese e giorno; le altre celle sono vuote.
   */
  @Test
  public void absencesAreInTheCellOfTheirDay() {
    final Person person = new Person();
    final Absence first = absence(person, new LocalDate(2025, 5, 13));
    final Absence second = absence(person, new LocalDate(2025, 5, 13));
    final Absence other = absence(person, new LocalDate(2025, 12, 31));

    final YearlyAbsencesRecap recap = new YearlyAbsencesRecap(person, 2025,
        ImmutableList.of(first, second, other));

    final List<Absence> may13 = recap.absences(5, 13);
    assertEquals(2, may13.size());
    assertTrue(may13.contains(first));
    assertTrue(may13.contains(second));
    assertEquals(ImmutableList.of(other), recap.absences(12, 31));
    assertTrue(recap.absences(13, 5).isEmpty());
    assertTrue(recap.absences(2, 30).isEmpty());
  }

  private static Absence absence(Person person, LocalDate date) {
    final JustifiedType justifiedType = new JustifiedType();
    justifiedType.setName(JustifiedTypeName.all_day);
    final Absence absence = new Absence();
    absence.setPersonDay(new PersonDay(person, date));
    absence.setJustifiedType(justifiedType);
    return absence;
  }
}
