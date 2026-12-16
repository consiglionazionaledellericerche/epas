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
    Person employee = h2Examples.activeNormalEmployee(new LocalDate(2026, 1, 1));
    addRole(employee, employee.getOffice(), Role.EMPLOYEE);

    Office closedOffice = h2Examples
        .normalEmployee(new LocalDate(2020, 1, 1), Optional.absent()).getOffice();
    closedOffice.setEndDate(LocalDate.now().minusDays(1));
    closedOffice.save();
    addRole(employee, closedOffice, Role.PERSONNEL_ADMIN);
    commit();

    POST("/login?username=" + employee.getUser().getUsername() + "&password="
        + H2Examples.DEFAULT_PASSWORD);
    String stampings = Router.reverse("Stampings.stampings").url + "?year="
        + LocalDate.now().getYear() + "&month=" + LocalDate.now().getMonthOfYear();
    Response response = GET(stampings);
    assertIsOk(response);
    // la sede selezionata è quella della persona, non una sede chiusa o nulla
    assertNotNull(response.cookies.get("PLAY_SESSION"));
    assertTrue(Pattern.compile("[-&]officeSelected=" + employee.getOffice().id + "(&|$)")
        .matcher(response.cookies.get("PLAY_SESSION").value).find());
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
