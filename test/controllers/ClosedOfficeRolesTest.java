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
import common.injection.StaticInject;
import db.h2support.H2Examples;
import java.util.regex.Pattern;
import javax.inject.Inject;
import models.Office;
import models.Person;
import models.Role;
import models.UsersRolesOffices;
import org.joda.time.LocalDate;
import org.junit.Test;
import play.db.jpa.JPA;
import play.mvc.Http.Response;
import play.mvc.Router;
import play.test.FunctionalTest;

/**
 * Un utente con ruoli amministrativi solo su sedi chiuse usa ePAS sulla sede della propria
 * persona invece di ricevere un errore 500 a ogni pagina (#833).
 */
@StaticInject
public class ClosedOfficeRolesTest extends FunctionalTest {

  @Inject
  private static H2Examples h2Examples;

  @Test
  public void adminRolesOnlyOnClosedOfficesFallBackToOwnOffice() {
    Person employee = loggedEmployeeAdminOnlyOfClosedOffice();
    String stampings = Router.reverse("Stampings.stampings").url + "?year="
        + LocalDate.now().getYear() + "&month=" + LocalDate.now().getMonthOfYear();
    Response response = GET(stampings);
    assertIsOk(response);
    // la sede selezionata è quella della persona, non una sede chiusa o nulla
    assertNotNull(response.cookies.get("PLAY_SESSION"));
    assertTrue(Pattern.compile("[-&]officeSelected=" + employee.getOffice().id + "(&|$)")
        .matcher(response.cookies.get("PLAY_SESSION").value).find());
  }

  /**
   * Il cartellino di sé stesso dalle pagine amministrative (con la scelta della persona) non dà
   * un errore 500 quando nelle sedi amministrate, tutte chiuse, non ci sono persone da proporre.
   */
  @Test
  public void personSwitcherOnSelfWithOnlyClosedOfficesIsNotAnError() {
    Person employee = loggedEmployeeAdminOnlyOfClosedOffice();
    Response response = GET(Router.reverse("Stampings.personStamping").url + "?personId="
        + employee.id + "&year=" + LocalDate.now().getYear()
        + "&month=" + LocalDate.now().getMonthOfYear());
    assertTrue("status " + response.status, response.status < 500);
  }

  /**
   * Dipendente con il ruolo EMPLOYEE sulla propria sede e PERSONNEL_ADMIN solo su una sede chiusa
   * ieri, senza persone con contratto attivo, collegato con login.
   */
  private Person loggedEmployeeAdminOnlyOfClosedOffice() {
    Person employee = h2Examples.activeNormalEmployee(new LocalDate(2026, 1, 1));
    addRole(employee, employee.getOffice(), Role.EMPLOYEE);

    Person closedOfficeEmployee = h2Examples.normalEmployee(new LocalDate(2020, 1, 1),
        Optional.of(new LocalDate(2020, 12, 31)));
    Office closedOffice = closedOfficeEmployee.getOffice();
    closedOffice.setEndDate(LocalDate.now().minusDays(1));
    closedOffice.save();
    addRole(employee, closedOffice, Role.PERSONNEL_ADMIN);
    commit();

    POST("/login?username=" + employee.getUser().getUsername() + "&password="
        + H2Examples.DEFAULT_PASSWORD);
    return employee;
  }

  private void addRole(Person person, Office office, String roleName) {
    Role role = Role.find("byName", roleName).first();
    if (role == null) {
      role = new Role();
      role.setName(roleName);
      role.save();
    }
    UsersRolesOffices uro = new UsersRolesOffices();
    uro.setUser(person.getUser());
    uro.setOffice(office);
    uro.setRole(role);
    uro.save();
  }

  private void commit() {
    JPA.em().getTransaction().commit();
    JPA.em().getTransaction().begin();
  }
}
