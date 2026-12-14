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

package manager.services.absences.model;

import java.util.HashSet;
import java.util.Set;
import models.Person;
import models.absences.GroupAbsenceType;
import org.joda.time.LocalDate;
import org.junit.Test;
import play.test.UnitTest;

/**
 * Uguaglianza dei periodi di assenza: due periodi con stessa persona e stesse date ma gruppi
 * diversi non sono uguali (#809).
 */
public class AbsencePeriodEqualsTest extends UnitTest {

  private static final LocalDate FROM = new LocalDate(2026, 1, 1);
  private static final LocalDate TO = new LocalDate(2026, 12, 31);

  private static Person person(long id) {
    Person person = new Person();
    person.id = id;
    return person;
  }

  private static GroupAbsenceType group(long id) {
    GroupAbsenceType group = new GroupAbsenceType();
    group.id = id;
    return group;
  }

  private static AbsencePeriod period(Person person, GroupAbsenceType group) {
    AbsencePeriod period = new AbsencePeriod(person, group, null);
    period.from = FROM;
    period.to = TO;
    return period;
  }

  @Test
  public void differentGroupsAreNotEqual() {
    Person person = person(1L);
    AbsencePeriod first = period(person, group(10L));
    AbsencePeriod second = period(person, group(20L));

    assertFalse(first.equals(second));
    assertFalse(second.equals(first));

    Set<AbsencePeriod> periods = new HashSet<>();
    periods.add(first);
    periods.add(second);
    assertEquals(2, periods.size());
  }

  @Test
  public void samePersonGroupAndDatesAreEqualWithSameHashCode() {
    // Istanze diverse con gli stessi id: equals e hashCode devono essere coerenti.
    AbsencePeriod first = period(person(1L), group(10L));
    AbsencePeriod second = period(person(1L), group(10L));

    assertTrue(first.equals(second));
    assertEquals(first.hashCode(), second.hashCode());
  }

  @Test
  public void distinctUnsavedGroupsAreNotEqual() {
    // Due gruppi senza id sono entità diverse, come in BaseModel.equals.
    Person person = person(1L);
    AbsencePeriod first = period(person, new GroupAbsenceType());
    AbsencePeriod second = period(person, new GroupAbsenceType());

    assertFalse(first.equals(second));
    assertTrue(first.equals(first));
  }

  @Test
  public void differentPersonsAreNotEqual() {
    GroupAbsenceType group = group(10L);
    assertFalse(period(person(1L), group).equals(period(person(2L), group)));
  }
}
