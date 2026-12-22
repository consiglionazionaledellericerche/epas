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
import db.h2support.H2Examples;
import java.util.HashMap;
import java.util.Map;
import javax.inject.Inject;
import models.Contract;
import models.ContractMandatoryTimeSlot;
import models.ContractWorkingTimeType;
import models.Person;
import models.PersonalWorkingTime;
import models.Role;
import models.TimeSlot;
import models.User;
import models.enumerate.AccountRole;
import org.joda.time.LocalDate;
import org.joda.time.LocalTime;
import org.junit.Test;
import play.db.jpa.JPA;
import play.mvc.Http.Response;
import play.mvc.Router;
import play.test.FunctionalTest;

/**
 * Il salvataggio di una fascia oraria obbligatoria o di un orario personalizzato senza data di
 * inizio ripresenta il form con l'errore invece di un errore 500 (#834).
 */
@StaticInject
public class ContractPeriodsWithoutBeginDateTest extends FunctionalTest {

  @Inject
  private static H2Examples h2Examples;

  @Test
  public void mandatoryTimeSlotWithoutBeginDateShowsTheError() {
    Map<String, String> params = loggedAdminParams("cmts");
    Response response =
        POST(Router.reverse("Contracts.saveContractMandatoryTimeSlot").url, params);
    assertIsOk(response);
    assertContentMatch("Obbligatorio", response);
    assertEquals(0L, ContractMandatoryTimeSlot.count("contract.id = ?1",
        Long.valueOf(params.get("cmts.contract.id"))));
  }

  @Test
  public void personalWorkingTimeWithoutBeginDateShowsTheError() {
    Map<String, String> params = loggedAdminParams("pwt");
    Response response = POST(Router.reverse("Contracts.savePersonalWorkingTime").url, params);
    assertIsOk(response);
    assertContentMatch("Obbligatorio", response);
    assertEquals(0L, PersonalWorkingTime.count("contract.id = ?1",
        Long.valueOf(params.get("pwt.contract.id"))));
  }

  /**
   * Il tipo orario confermato senza data di inizio non viene salvato: prima sostituiva i tipi
   * orario del contratto su un intervallo sbagliato (dall'inizio del contratto, o dalla data di
   * fine in poi).
   */
  @Test
  public void workingTimeTypeWithoutBeginDateIsNotSaved() {
    Map<String, String> params = loggedAdminParams("cwtt");
    Contract contract = Contract.findById(Long.valueOf(params.get("cwtt.contract.id")));
    ContractWorkingTimeType current = contract.getContractWorkingTimeType().iterator().next();
    params.remove("cwtt.timeSlot.id");
    params.put("cwtt.workingTimeType.id", current.getWorkingTimeType().id.toString());
    params.put("confirmed", "true");
    Response response = POST(Router.reverse("Contracts.saveContractWorkingTimeType").url, params);
    assertStatus(400, response);
    assertContentMatch("Obbligatorio", response);
    JPA.em().clear();
    contract = Contract.findById(contract.id);
    assertEquals(1, contract.getContractWorkingTimeType().size());
    assertEquals(current.getBeginDate(),
        contract.getContractWorkingTimeType().iterator().next().getBeginDate());
  }

  /**
   * Contratto a tempo indeterminato di un dipendente e fascia oraria della sua sede, con un
   * gestore dell'anagrafica collegato; parametri del periodo senza data di inizio.
   */
  private Map<String, String> loggedAdminParams(String prefix) {
    Person employee = h2Examples.activeNormalEmployee(new LocalDate(2026, 1, 1));
    Contract contract = employee.getContracts().get(0);
    TimeSlot timeSlot = new TimeSlot();
    timeSlot.setOffice(employee.getOffice());
    timeSlot.setDescription("Fascia di prova");
    timeSlot.setBeginSlot(new LocalTime(10, 0));
    timeSlot.setEndSlot(new LocalTime(12, 0));
    timeSlot.save();
    // le azioni sui periodi del contratto sono permesse al gestore dell'anagrafica
    User admin = h2Examples.userWithOfficeRole(employee.getOffice(), Role.PERSONNEL_ADMIN);
    admin.getRoles().add(AccountRole.REGISTRY_MANAGER);
    admin.save();
    JPA.em().getTransaction().commit();
    JPA.em().getTransaction().begin();

    POST("/login?username=" + admin.getUsername() + "&password=" + H2Examples.DEFAULT_PASSWORD);
    Map<String, String> params = new HashMap<>();
    params.put(prefix + ".contract.id", contract.id.toString());
    params.put(prefix + ".timeSlot.id", timeSlot.id.toString());
    return params;
  }
}
