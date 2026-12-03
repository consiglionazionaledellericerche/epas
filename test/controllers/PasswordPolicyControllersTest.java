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

import com.google.common.collect.ImmutableMap;
import common.injection.StaticInject;
import db.h2support.H2Examples;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.inject.Inject;
import models.BadgeReader;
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
 * I requisiti delle password (common.security.PasswordPolicy) sono applicati al cambio
 * password del dipendente e alle password dei lettori badge.
 */
@StaticInject
public class PasswordPolicyControllersTest extends FunctionalTest {

  private static final LocalDate BEGIN_2026 = new LocalDate(2026, 1, 1);
  private static final String STRONG = "Tr0ta-Lago-Versilia";
  private static final String STRONG_READER = "Xk7#pQ2v-Lm9!Rt4wZ";

  @Inject
  private static H2Examples h2Examples;

  @Test
  public void employeeCannotSetWeakPassword() {
    Person person = h2Examples.activeNormalEmployee(BEGIN_2026);
    String username = roleOn(person, person.getUser(), Role.EMPLOYEE);
    commit();

    login(username);
    Response page = GET(Router.reverse("Persons.changePassword").url);
    assertIsOk(page);
    assertContentMatch("Almeno 12 caratteri", page);
    String url = Router.reverse("Persons.savePassword").url;
    for (String weak : new String[] {"Nuova1", "Password2026!", username + "-Lungo-2026"}) {
      Response response = POST(url, ImmutableMap.of("vecchiaPassword",
          H2Examples.DEFAULT_PASSWORD, "nuovaPassword", weak, "confermaPassword", weak));
      assertTrue(weak, Security.authenticate(username, H2Examples.DEFAULT_PASSWORD));
      // le password inserite non tornano nella pagina
      assertFalse(weak, getContent(response).contains(weak));
      assertFalse(getContent(response).contains("value=\"" + H2Examples.DEFAULT_PASSWORD));
    }

    POST(url, ImmutableMap.of("vecchiaPassword", H2Examples.DEFAULT_PASSWORD,
        "nuovaPassword", STRONG, "confermaPassword", STRONG));
    JPA.em().clear();
    assertTrue(Security.authenticate(username, STRONG));
  }

  @Test
  public void badgeReaderPasswordChangeNeedsPolicyAndConfirmation() {
    Person colleague = h2Examples.activeNormalEmployee(BEGIN_2026);
    User readerUser = readerUser(colleague);
    String admin = h2Examples.userWithOfficeRole(colleague.getOffice(), Role.TECHNICAL_ADMIN)
        .getUsername();
    commit();

    login(admin);
    Map<String, Object> args = new HashMap<>();
    args.put("id", readerUser.getBadgeReader().id);
    Response page = GET(Router.reverse("BadgeReaders.edit", args).url);
    assertIsOk(page);
    assertContentMatch("Almeno 16 caratteri", page);
    assertContentMatch("data-generate-password=\"#newPass,#confirmNewPass\"", page);
    assertIsOk(GET(Router.reverse("BadgeReaders.blank").url));
    String url = Router.reverse("BadgeReaders.changePassword").url;
    // 13 caratteri: sufficienti per un utente, non per un lettore badge
    Response response = POST(url, ImmutableMap.of("user.id", readerUser.id.toString(),
        "newPass", "Tr0ta-Lago-Ve", "confirmNewPass", "Tr0ta-Lago-Ve"));
    // errori mostrati dopo il redirect alla pagina del lettore, senza la password nella pagina
    assertStatus(302, response);
    assertFalse(Security.authenticate(readerUser.getUsername(), "Tr0ta-Lago-Ve"));
    page = GET(Router.reverse("BadgeReaders.edit", args).url);
    assertIsOk(page);
    assertContentMatch("Deve contenere almeno 16 caratteri", page);
    assertFalse(getContent(page).contains("Tr0ta-Lago-Ve"));

    response = POST(url, ImmutableMap.of("user.id", readerUser.id.toString(),
        "newPass", STRONG_READER, "confirmNewPass", STRONG_READER + "x"));
    assertStatus(302, response);
    assertFalse(Security.authenticate(readerUser.getUsername(), STRONG_READER));
    // il browser segue il redirect, che mostra (e consuma) gli errori
    assertContentMatch("Le password non corrispondono",
        GET(Router.reverse("BadgeReaders.edit", args).url));

    response = POST(url, ImmutableMap.of("user.id", readerUser.id.toString(),
        "newPass", STRONG_READER, "confirmNewPass", STRONG_READER));
    assertStatus(302, response);
    JPA.em().clear();
    assertTrue(Security.authenticate(readerUser.getUsername(), STRONG_READER));
  }

  @Test
  public void badgeReaderIsNotCreatedWithWeakPassword() {
    Person colleague = h2Examples.activeNormalEmployee(BEGIN_2026);
    String admin = h2Examples.userWithOfficeRole(colleague.getOffice(), Role.TECHNICAL_ADMIN)
        .getUsername();
    commit();

    login(admin);
    Response blank = GET(Router.reverse("BadgeReaders.blank").url);
    assertIsOk(blank);
    assertContentMatch("#user_password,#confirmPassword", blank);
    String code = "lettore-" + UUID.randomUUID();
    String url = Router.reverse("BadgeReaders.save").url;
    ImmutableMap.Builder<String, String> params = ImmutableMap.<String, String>builder()
        .put("badgeReader.code", code)
        .put("office.id", colleague.getOffice().id.toString())
        .put("user.username", "reader." + UUID.randomUUID());
    assertStatus(400, POST(url, params.put("user.password", "corta")
        .put("confirmPassword", "corta").build()));
    assertNull(BadgeReader.find("byCode", code).first());
  }

  private User readerUser(Person colleague) {
    User readerUser = new User();
    readerUser.setUsername("reader." + UUID.randomUUID());
    readerUser.updatePassword(H2Examples.DEFAULT_PASSWORD);
    readerUser.setOwner(colleague.getOffice());
    readerUser.save();
    BadgeReader badgeReader = new BadgeReader();
    badgeReader.setCode("lettore-" + UUID.randomUUID());
    badgeReader.assignUser(readerUser);
    badgeReader.save();
    readerUser.getBadgeReaders().add(badgeReader);
    return readerUser;
  }

  private String roleOn(Person person, User user, String roleName) {
    Role role = Role.find("byName", roleName).first();
    if (role == null) {
      role = new Role();
      role.setName(roleName);
      role.save();
    }
    UsersRolesOffices uro = new UsersRolesOffices();
    uro.setUser(user);
    uro.setOffice(person.getOffice());
    uro.setRole(role);
    uro.save();
    return user.getUsername();
  }

  private void commit() {
    JPA.em().getTransaction().commit();
    JPA.em().getTransaction().begin();
  }

  private void login(String username) {
    clearCookies();
    POST("/login?username=" + username + "&password=" + H2Examples.DEFAULT_PASSWORD);
  }
}
