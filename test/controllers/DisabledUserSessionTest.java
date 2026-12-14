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
import javax.inject.Inject;
import models.Person;
import models.Role;
import models.User;
import models.UsersRolesOffices;
import org.joda.time.LocalDate;
import org.junit.Test;
import play.db.jpa.JPA;
import play.mvc.Http.Response;
import play.mvc.Router;
import play.test.FunctionalTest;

/**
 * Un utente disattivato mentre ha una sessione aperta riceve un 403 e la sessione viene chiusa,
 * invece di un errore 500 nei controlli dei permessi (#802).
 */
@StaticInject
public class DisabledUserSessionTest extends FunctionalTest {

  @Inject
  private static H2Examples h2Examples;

  @Test
  public void disabledUserWithOpenSessionIsRejected() {
    Person employee = h2Examples.activeNormalEmployee(new LocalDate(2026, 1, 1));
    addRole(employee, Role.EMPLOYEE);
    commit();

    POST("/login?username=" + employee.getUser().getUsername() + "&password="
        + H2Examples.DEFAULT_PASSWORD);
    String stampings = Router.reverse("Stampings.stampings").url + "?year="
        + LocalDate.now().getYear() + "&month=" + LocalDate.now().getMonthOfYear();
    assertIsOk(GET(stampings));

    User user = User.findById(employee.getUser().getId());
    user.setDisabled(true);
    user.save();
    commit();

    Response rejected = GET(stampings);
    assertStatus(403, rejected);

    // la sessione è stata chiusa: la richiesta successiva va al login
    Response next = GET(stampings);
    assertStatus(302, next);
    assertTrue(next.getHeader("Location").contains("/login"));
  }

  private void addRole(Person person, String roleName) {
    Role role = Role.find("byName", roleName).first();
    if (role == null) {
      role = new Role();
      role.setName(roleName);
      role.save();
    }
    UsersRolesOffices uro = new UsersRolesOffices();
    uro.setUser(person.getUser());
    uro.setOffice(person.getOffice());
    uro.setRole(role);
    uro.save();
  }

  private void commit() {
    JPA.em().getTransaction().commit();
    JPA.em().getTransaction().begin();
  }
}
