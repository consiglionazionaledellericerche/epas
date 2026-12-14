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

package cnr.sync.dto.v2;

import java.lang.management.ManagementFactory;
import models.Badge;
import models.Person;
import models.Qualification;
import org.junit.Test;
import play.test.UnitTest;

/**
 * Verifica che i DTO REST delle persone non generino nuove classi a ogni chiamata (#801) e che
 * il mapper condiviso tenga separati i valori delle persone mappate.
 */
public class PersonShowDtoTest extends UnitTest {

  private static Person person(String name, int qualification, String badge) {
    Person person = new Person();
    person.setName(name);
    person.setSurname("Cognome " + name);
    Qualification q = new Qualification();
    q.setQualification(qualification);
    person.setQualification(q);
    Badge b = new Badge();
    b.setCode(badge);
    person.getBadges().add(b);
    return person;
  }

  @Test
  public void buildMapsEachPerson() {
    PersonShowDto first = PersonShowDto.build(person("Anna", 3, "100"));
    PersonShowDto second = PersonShowDto.build(person("Bruno", 7, "200"));
    PersonShowDto noQualification = PersonShowDto.build(new Person());

    assertEquals("Anna", first.getName());
    assertEquals(Integer.valueOf(3), first.getQualification());
    assertTrue(first.getBadges().contains("100"));
    assertEquals("Bruno", second.getName());
    assertEquals("Cognome Bruno", second.getSurname());
    assertEquals(Integer.valueOf(7), second.getQualification());
    assertTrue(second.getBadges().contains("200"));
    assertNull(noQualification.getQualification());
    Person anna = person("Anna", 3, "100");
    assertEquals(anna.getFullname(), PersonShowTerseDto.build(anna).getFullname());
  }

  @Test
  public void buildDoesNotLoadNewClassesAtEachCall() {
    Person person = person("Carla", 5, "300");
    for (int i = 0; i < 20; i++) {
      PersonShowDto.build(person);
      PersonShowTerseDto.build(person);
    }
    long before = ManagementFactory.getClassLoadingMXBean().getTotalLoadedClassCount();
    for (int i = 0; i < 500; i++) {
      PersonShowDto.build(person);
      PersonShowTerseDto.build(person);
    }
    long loaded = ManagementFactory.getClassLoadingMXBean().getTotalLoadedClassCount() - before;
    // prima della correzione ogni chiamata a PersonShowDto.build generava 3 classi proxy
    assertTrue("classi caricate durante le chiamate: " + loaded, loaded < 100);
  }
}
