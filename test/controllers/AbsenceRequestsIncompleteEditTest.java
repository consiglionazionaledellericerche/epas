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
import models.UsersRolesOffices;
import models.absences.definitions.DefaultGroup;
import models.flows.enumerate.AbsenceRequestType;
import org.joda.time.LocalDate;
import org.junit.Test;
import play.db.jpa.JPA;
import play.mvc.Http.Response;
import play.mvc.Router;
import play.test.FunctionalTest;

/**
 * Il form di modifica di una richiesta di assenza con parametri incompleti risponde 400 invece
 * di un errore 500 (#843).
 */
@StaticInject
public class AbsenceRequestsIncompleteEditTest extends FunctionalTest {

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static AbsenceService absenceService;
  @Inject
  private static AbsenceComponentDao absenceComponentDao;

  /**
   * Senza la persona le regole dei permessi andavano in errore su person.office.
   */
  @Test
  public void editWithoutPersonIsBadRequest() {
    loggedEmployee();
    Map<String, String> params = vacationParams();
    params.put("absenceRequest.startAt", LocalDate.now().plusDays(1).toString("dd/MM/yyyy"));
    params.put("absenceRequest.endTo", LocalDate.now().plusDays(1).toString("dd/MM/yyyy"));
    assertStatus(400, POST(editUrl(), params));
  }

  /**
   * Senza il gruppo il controllo sul nome del gruppo andava in NullPointerException.
   */
  @Test
  public void editWithoutGroupIsBadRequest() {
    Person employee = loggedEmployee();
    Map<String, String> params = vacationParams();
    params.remove("groupAbsenceType.id");
    params.put("absenceRequest.person.id", employee.id.toString());
    assertStatus(400, POST(editUrl(), params));
  }

  /**
   * Senza le date il form viene ripresentato con gli errori: prima il template andava in errore
   * su absenceForm.groupSelected, perché in quel caso il form delle assenze non c'è.
   */
  @Test
  public void editWithoutDatesShowsTheFormWithErrors() {
    Person employee = loggedEmployee();
    Map<String, String> params = vacationParams();
    params.put("absenceRequest.person.id", employee.id.toString());
    Response response = POST(editUrl(), params);
    assertStatus(400, response);
    assertContentMatch("Entrambi i campi data devono essere valorizzati", response);
  }

  /**
   * Lo stesso per le ferie prorogate: il template andava in errore sull'anno della data di
   * inizio mancante.
   */
  @Test
  public void vacationDelayEditWithoutDatesShowsTheFormWithErrors() {
    Person employee = loggedEmployee();
    Map<String, String> params = new HashMap<>();
    params.put("absenceRequest.type", AbsenceRequestType.VACATION_DELAY_REQUEST.name());
    params.put("absenceRequest.person.id", employee.id.toString());
    params.put("groupAbsenceType.id", absenceComponentDao.groupAbsenceTypeByName(
        AbsenceRequestManager.VACATION_DELAY_GROUP.name()).get().id.toString());
    Response response = POST(editUrl(), params);
    assertStatus(400, response);
    assertContentMatch("Entrambi i campi data devono essere valorizzati", response);
  }

  /**
   * Con le date il blocco delle ferie prorogate continua a segnalare una data fuori dall'anno in
   * cui la proroga si può usare.
   */
  @Test
  public void vacationDelayEditOutsideUsableYearShowsTheWarning() {
    Person employee = loggedEmployee();
    Map<String, String> params = new HashMap<>();
    params.put("absenceRequest.type", AbsenceRequestType.VACATION_DELAY_REQUEST.name());
    params.put("absenceRequest.person.id", employee.id.toString());
    params.put("groupAbsenceType.id", absenceComponentDao.groupAbsenceTypeByName(
        AbsenceRequestManager.VACATION_DELAY_GROUP.name()).get().id.toString());
    LocalDate outside = new LocalDate(AbsenceRequestManager.VACATION_DELAY_USABLE_YEAR - 1, 12, 1);
    params.put("absenceRequest.startAt", outside.toString("dd/MM/yyyy"));
    params.put("absenceRequest.endTo", outside.toString("dd/MM/yyyy"));
    Response response = POST(editUrl(), params);
    // 200 o 400 per gli errori di validazione della richiesta, non un errore 500
    assertTrue("status " + response.status, response.status < 500);
    assertContentMatch("Modifica le date per richiedere le ferie prorogate", response);
  }

  /**
   * Una richiesta completa continua ad aprire il form.
   */
  @Test
  public void completeEditShowsTheForm() {
    Person employee = loggedEmployee();
    Map<String, String> params = vacationParams();
    params.put("absenceRequest.person.id", employee.id.toString());
    params.put("absenceRequest.startAt", LocalDate.now().plusDays(1).toString("dd/MM/yyyy"));
    params.put("absenceRequest.endTo", LocalDate.now().plusDays(1).toString("dd/MM/yyyy"));
    assertIsOk(POST(editUrl(), params));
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
    JPA.em().getTransaction().commit();
    JPA.em().getTransaction().begin();

    POST("/login?username=" + employee.getUser().getUsername() + "&password="
        + H2Examples.DEFAULT_PASSWORD);
    return employee;
  }

  private Map<String, String> vacationParams() {
    Map<String, String> params = new HashMap<>();
    params.put("absenceRequest.type", AbsenceRequestType.VACATION_REQUEST.name());
    params.put("groupAbsenceType.id", absenceComponentDao
        .groupAbsenceTypeByName(DefaultGroup.FERIE_CNR.name()).get().id.toString());
    return params;
  }

  private String editUrl() {
    return Router.reverse("AbsenceRequests.edit").url;
  }
}
