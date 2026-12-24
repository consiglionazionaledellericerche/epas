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

package controllers;

import com.google.common.base.Optional;
import com.google.common.collect.Lists;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import common.injection.StaticInject;
import db.h2support.H2Examples;
import db.h2support.base.H2AbsenceSupport;
import java.util.List;
import javax.inject.Inject;
import manager.services.absences.AbsenceService;
import models.Office;
import models.Person;
import models.Role;
import models.User;
import models.absences.JustifiedType.JustifiedTypeName;
import models.absences.definitions.DefaultAbsenceType;
import org.joda.time.LocalDate;
import org.junit.Before;
import org.junit.Test;
import play.db.jpa.JPA;
import play.mvc.Http.Request;
import play.mvc.Http.Response;
import play.test.FunctionalTest;

/**
 * Test funzionali sulle aspettative via REST (v2).
 */
@StaticInject
public class LeavesRestTest extends FunctionalTest {

  private static final LocalDate BEGIN = new LocalDate(2020, 1, 1);
  private static final LocalDate LEAVE = new LocalDate(2026, 3, 2);

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static H2AbsenceSupport h2AbsenceSupport;
  @Inject
  private static AbsenceService absenceService;

  private Person person;
  private Person colleague;
  private Person other;
  private String username;

  /**
   * Due sedi, con due persone in aspettativa nella prima e una nella seconda.
   */
  @Before
  public void setUp() {
    absenceService.enumInitializator();
    person = h2Examples.activeNormalEmployee(BEGIN);
    colleague = h2Examples.activeNormalEmployee(person.getOffice(), BEGIN);
    other = h2Examples.activeNormalEmployee(BEGIN);
    final User reader = h2Examples.userWithOfficeRole(person.getOffice(), Role.PERSON_DAY_READER);
    username = reader.getUsername();
    for (Person p : Lists.newArrayList(person, colleague, other)) {
      for (int i = 0; i < 3; i++) {
        h2AbsenceSupport.absence(DefaultAbsenceType.A_54, LEAVE.plusDays(i),
            Optional.of(JustifiedTypeName.all_day), 0, p);
      }
    }
    JPA.em().getTransaction().commit();
    JPA.em().getTransaction().begin();
  }

  @Test
  public void byOfficeReturnsOnlyPeopleOfThatOffice() {
    final Response response = get("byOfficeAndYear?id=" + person.getOffice().id + "&year=2026");
    assertIsOk(response);
    final List<Long> people = people(response);
    // un solo periodo per persona
    assertEquals(2, people.size());
    assertTrue(people.contains(person.id));
    assertTrue(people.contains(colleague.id));
    assertFalse(people.contains(other.id));
  }

  @Test
  public void byOfficeFiltersTheYear() {
    final Response response = get("byOfficeAndYear?id=" + person.getOffice().id + "&year=2025");
    assertIsOk(response);
    assertTrue(people(response).isEmpty());
  }

  @Test
  public void anotherOfficeIsForbidden() {
    final Office otherOffice = other.getOffice();
    assertStatus(403, get("byOfficeAndYear?id=" + otherOffice.id + "&year=2026"));
  }

  @Test
  public void byPersonIsUnchanged() {
    final Response response = get("byPersonAndYear?id=" + person.id + "&year=2026");
    assertIsOk(response);
    assertEquals(Lists.newArrayList(person.id), people(response));
  }

  private Response get(String action) {
    final Request request = newRequest();
    request.user = username;
    request.password = H2Examples.DEFAULT_PASSWORD;
    return GET(request, "/rest/v2/leaves/" + action);
  }

  private static List<Long> people(Response response) {
    final List<Long> ids = Lists.newArrayList();
    for (JsonElement period : new JsonParser().parse(getContent(response)).getAsJsonArray()) {
      ids.add(period.getAsJsonObject().getAsJsonObject("person").get("id").getAsLong());
    }
    return ids;
  }
}
