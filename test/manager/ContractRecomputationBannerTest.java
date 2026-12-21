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

package manager;

import common.injection.StaticInject;
import db.h2support.H2Examples;
import javax.inject.Inject;
import manager.ContractRecomputations.Request;
import models.Person;
import models.Role;
import models.UsersRolesOffices;
import org.joda.time.LocalDate;
import org.junit.After;
import org.junit.Test;
import play.db.jpa.JPA;
import play.mvc.Router;
import play.test.FunctionalTest;

/**
 * Il cartellino avvisa che il ricalcolo dopo una modifica del contratto è ancora in corso (#794).
 */
@StaticInject
public class ContractRecomputationBannerTest extends FunctionalTest {

  private static final String BANNER = "in corso il ricalcolo delle giornate";
  private static final String FAILED_BANNER = "non è riuscito";

  @Inject
  private static H2Examples h2Examples;

  @After
  public void emptyQueues() {
    ContractRecomputations.clear();
  }

  @Test
  public void timesheetShowsTheRecomputationInProgress() {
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
    String stampings = Router.reverse("Stampings.stampings").url + "?year="
        + LocalDate.now().getYear() + "&month=" + LocalDate.now().getMonthOfYear();

    assertFalse(getContent(GET(stampings)).contains(BANNER));

    // un ricalcolo in coda, senza job che lo esegua
    ContractRecomputations.enqueue(new Request(employee.id,
        employee.getContracts().get(0).id, null, false, false), 0);
    assertTrue(getContent(GET(stampings)).contains(BANNER));

    // ricalcolo terminato con un errore
    final Request request = new Request(employee.id, employee.getContracts().get(0).id, null,
        false, false);
    ContractRecomputations.done(request);
    ContractRecomputations.outcome(request, false);
    final String content = getContent(GET(stampings));
    assertFalse(content.contains(BANNER));
    assertTrue(content.contains(FAILED_BANNER));

    // un ricalcolo fallito di un contratto che non esiste più non viene segnalato
    ContractRecomputations.clear();
    ContractRecomputations.outcome(new Request(employee.id, Long.MAX_VALUE, null, false, false),
        false);
    assertFalse(getContent(GET(stampings)).contains(FAILED_BANNER));
    assertTrue(ContractRecomputations.failedRequests(employee.id).isEmpty());
  }
}
