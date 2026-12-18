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

import common.injection.StaticInject;
import dao.absences.AbsenceComponentDao;
import db.h2support.H2Examples;
import java.util.HashMap;
import java.util.Map;
import javax.inject.Inject;
import manager.flows.AbsenceRequestManager;
import manager.services.absences.AbsenceService;
import models.Person;
import models.Role;
import models.User;
import models.UsersRolesOffices;
import models.absences.AbsenceType;
import models.absences.GroupAbsenceType;
import models.absences.definitions.DefaultGroup;
import models.flows.enumerate.AbsenceRequestType;
import org.joda.time.DateTimeConstants;
import org.joda.time.LocalDate;
import org.junit.Test;
import play.db.jpa.JPA;
import play.mvc.Http.Response;
import play.mvc.Router;
import play.test.FunctionalTest;

/**
 * Gruppi e codici di assenza scaduti alla data nelle form di inserimento e nelle richieste di
 * ferie prorogate: niente errori 500 (#745, #749).
 */
@StaticInject
public class ExpiredAbsenceCodesTest extends FunctionalTest {

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static AbsenceService absenceService;
  @Inject
  private static AbsenceComponentDao absenceComponentDao;

  /**
   * Il gruppo della proroga ferie 2024 (unico codice 31_2024, valido fino al 1/7/2026) aperto
   * dopo la scadenza: la form si apre con il codice e il report ne segnala la scadenza.
   */
  @Test
  public void insertFormWithExpiredGroupOpens() {
    Person employee = loggedAdminOf();
    Response response = GET(insertUrl(employee) + "&groupAbsenceType.id="
        + group(DefaultGroup.PROROGA_FERIE_2024).id);
    assertIsOk(response);
    assertContentMatch("31_2024", response);
  }

  /**
   * La select dei gruppi non propone il gruppo scaduto quando è selezionato un altro gruppo.
   */
  @Test
  public void expiredGroupIsNotProposed() {
    Person employee = loggedAdminOf();
    GroupAbsenceType expired = group(DefaultGroup.PROROGA_FERIE_2024);
    // le ferie sono nella stessa tab della proroga ferie
    GroupAbsenceType other = group(DefaultGroup.FERIE_CNR);
    assertEquals(expired.getCategory().getTab(), other.getCategory().getTab());
    Response response = GET(insertUrl(employee) + "&groupAbsenceType.id=" + other.id);
    assertIsOk(response);
    String content = getContent(response);
    content = content.substring(content.indexOf("name=\"groupAbsenceType.id\""));
    content = content.substring(0, content.indexOf("</select>"));
    assertFalse(content.contains("<option value=\"" + expired.id + "\""));
  }

  /**
   * Una richiesta di ferie prorogate con date fuori dalla validità del codice di proroga viene
   * ripresentata con gli errori di validazione invece di un errore 500.
   */
  @Test
  public void vacationDelayRequestOutsideCodeValidityIsNotAnError() {
    Person employee = loggedEmployee();
    AbsenceType code = absenceComponentDao
        .absenceTypeByCode(AbsenceRequestManager.VACATION_DELAY_CODE).get();
    LocalDate outside = code.getValidTo().plusMonths(1);
    Map<String, String> params = new HashMap<>();
    params.put("absenceRequest.type", AbsenceRequestType.VACATION_DELAY_REQUEST.name());
    params.put("absenceRequest.person.id", employee.id.toString());
    params.put("groupAbsenceType.id", group(AbsenceRequestManager.VACATION_DELAY_GROUP).id
        .toString());
    params.put("absenceRequest.startAt", outside.toString("dd/MM/yyyy"));
    params.put("absenceRequest.endTo", outside.toString("dd/MM/yyyy"));
    Response response = POST(Router.reverse("AbsenceRequests.edit").url, params);
    assertTrue("status " + response.status, response.status < 500);
    assertContentMatch("Si vuole usare un codice non valido nei giorni richiesti", response);
  }

  /**
   * Scaduto il codice di proroga, la lista non propone la nuova richiesta di ferie prorogate e
   * la form di nuova richiesta riporta alla lista con un messaggio.
   */
  @Test
  public void vacationDelayRequestClosedAfterCodeExpiry() {
    Person employee = loggedEmployee();
    AbsenceType code = absenceComponentDao
        .absenceTypeByCode(AbsenceRequestManager.VACATION_DELAY_CODE).get();
    LocalDate validTo = code.getValidTo();
    code.setValidTo(LocalDate.now().minusDays(1));
    code.save();
    commit();
    try {
      Response blank = GET(Router.reverse("AbsenceRequests.blank").url + "?type="
          + AbsenceRequestType.VACATION_DELAY_REQUEST);
      assertStatus(302, blank);
      Response list = GET(Router.reverse("AbsenceRequests.list").url + "?type="
          + AbsenceRequestType.VACATION_DELAY_REQUEST);
      assertIsOk(list);
      assertContentMatch("Il periodo per richiedere le ferie "
          + AbsenceRequestManager.VACATION_DELAY_YEAR + " prorogate è terminato", list);
      assertFalse(getContent(list).contains("absencerequests/blank"));
    } finally {
      code = AbsenceType.findById(code.id);
      code.setValidTo(validTo);
      code.save();
      commit();
    }
  }

  private Person loggedAdminOf() {
    absenceService.enumInitializator();
    Person employee = h2Examples.activeNormalEmployee(new LocalDate(2026, 1, 1));
    User admin = h2Examples.userWithOfficeRole(employee.getOffice(), Role.PERSONNEL_ADMIN);
    commit();
    POST("/login?username=" + admin.getUsername() + "&password=" + H2Examples.DEFAULT_PASSWORD);
    return employee;
  }

  private Person loggedEmployee() {
    absenceService.enumInitializator();
    Person employee = h2Examples.activeNormalEmployee(new LocalDate(2026, 1, 1));
    Role role = Role.find("byName", Role.EMPLOYEE).first();
    if (role == null) {
      role = new Role();
      role.setName(Role.EMPLOYEE);
      role.save();
    }
    UsersRolesOffices uro = new UsersRolesOffices();
    uro.setUser(employee.getUser());
    uro.setOffice(employee.getOffice());
    uro.setRole(role);
    uro.save();
    commit();
    POST("/login?username=" + employee.getUser().getUsername() + "&password="
        + H2Examples.DEFAULT_PASSWORD);
    return employee;
  }

  private GroupAbsenceType group(DefaultGroup group) {
    return absenceComponentDao.groupAbsenceTypeByName(group.name()).get();
  }

  private String insertUrl(Person person) {
    return "/absencegroups/insert?personId=" + person.id + "&from="
        + lastWorkingDay().toString("dd/MM/yyyy");
  }

  private LocalDate lastWorkingDay() {
    LocalDate date = LocalDate.now().minusDays(1);
    while (date.getDayOfWeek() > DateTimeConstants.FRIDAY) {
      date = date.minusDays(1);
    }
    return date;
  }

  private void commit() {
    JPA.em().getTransaction().commit();
    JPA.em().getTransaction().begin();
  }
}
