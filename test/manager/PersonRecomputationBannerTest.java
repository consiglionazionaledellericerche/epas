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
import java.util.HashMap;
import java.util.Map;
import javax.inject.Inject;
import manager.PersonRecomputations.Request;
import manager.configurations.EpasParam.EpasParamCategory;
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
public class PersonRecomputationBannerTest extends FunctionalTest {

  private static final String BANNER = "in corso il ricalcolo delle giornate";
  private static final String FAILED_BANNER = "non è riuscito";
  private static final String OFFICE_BANNER = "persone ancora da completare: 1";

  @Inject
  private static H2Examples h2Examples;

  @After
  public void emptyQueues() {
    PersonRecomputations.clear();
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
    PersonRecomputations.enqueue(new Request(employee.id,
        employee.getContracts().get(0).id, null, false, false), 0);
    assertTrue(getContent(GET(stampings)).contains(BANNER));

    // ricalcolo terminato con un errore
    final Request request = new Request(employee.id, employee.getContracts().get(0).id, null,
        false, false);
    PersonRecomputations.done(request);
    PersonRecomputations.outcome(request, false);
    final String content = getContent(GET(stampings));
    assertFalse(content.contains(BANNER));
    assertTrue(content.contains(FAILED_BANNER));

    // un ricalcolo fallito di un contratto che non esiste più non viene segnalato
    PersonRecomputations.clear();
    PersonRecomputations.outcome(new Request(employee.id, Long.MAX_VALUE, null, false, false),
        false);
    assertFalse(getContent(GET(stampings)).contains(FAILED_BANNER));
    assertTrue(PersonRecomputations.failedRequests(employee.id).isEmpty());
  }

  /**
   * La pagina dei parametri della sede indica quante persone della sede hanno un ricalcolo in
   * corso (#732).
   */
  @Test
  public void officeConfigurationsShowTheRecomputationsInProgress() {
    Person employee = h2Examples.activeNormalEmployee(new LocalDate(2026, 1, 1));
    String username = h2Examples.userWithOfficeRole(employee.getOffice(), Role.PERSONNEL_ADMIN)
        .getUsername();
    JPA.em().getTransaction().commit();
    JPA.em().getTransaction().begin();
    POST("/login?username=" + username + "&password=" + H2Examples.DEFAULT_PASSWORD);
    Map<String, Object> args = new HashMap<>();
    args.put("officeId", employee.getOffice().id);
    args.put("paramCategory", EpasParamCategory.GENERAL.name());
    String show = Router.reverse("Configurations.show", args).url;

    assertFalse(getContent(GET(show)).contains(OFFICE_BANNER));

    PersonRecomputations.enqueue(new Request(employee.id,
        PersonRecomputations.PERSON_SITUATION, new LocalDate(2026, 1, 1), false, false), 0);
    assertTrue(getContent(GET(show)).contains(OFFICE_BANNER));
  }
}
