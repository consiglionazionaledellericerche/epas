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
import common.security.PasswordHasher;
import db.h2support.H2Examples;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.inject.Inject;
import models.BadgeReader;
import models.Office;
import models.Person;
import models.Role;
import models.User;
import org.joda.time.LocalDate;
import org.junit.Test;
import play.db.jpa.JPA;
import play.mvc.Router;
import play.test.FunctionalTest;

/**
 * Le form che salvano un utente modificano solo i campi previsti, e i permessi sono verificati
 * sulla sede salvata dell'utente, non su quella indicata nella form.
 */
@StaticInject
public class UserFormBindingTest extends FunctionalTest {

  private static final LocalDate BEGIN_2026 = new LocalDate(2026, 1, 1);
  private static final String NEW_PASSWORD = "Tr0ta-Lago-Versilia-42";

  @Inject
  private static H2Examples h2Examples;

  @Test
  public void userFormDoesNotChangeSystemRolesOrPasswordHash() {
    Person colleague = h2Examples.activeNormalEmployee(BEGIN_2026);
    Office office = colleague.getOffice();
    User admin = h2Examples.userWithOfficeRole(office, Role.TECHNICAL_ADMIN);
    admin.setOwner(office);
    admin.save();
    commit();

    login(admin.getUsername());
    Map<String, String> params = new HashMap<>();
    params.put("user.id", admin.id.toString());
    params.put("user.username", admin.getUsername());
    params.put("user.owner.id", office.id.toString());
    params.put("user.roles", "ADMIN");
    params.put("user.passwordHash", PasswordHasher.hash(NEW_PASSWORD));
    params.put("user.recoveryToken", "token-scelto");
    POST(Router.reverse("Users.save").url, params);

    JPA.em().clear();
    User reloaded = User.findById(admin.id);
    assertTrue(reloaded.getRoles().isEmpty());
    assertFalse(reloaded.checkPassword(NEW_PASSWORD));
    assertNull(reloaded.getRecoveryToken());
  }

  @Test
  public void userFormCannotTakeUsersOfOtherOffices() {
    Person colleague = h2Examples.activeNormalEmployee(BEGIN_2026);
    Office office = colleague.getOffice();
    User admin = h2Examples.userWithOfficeRole(office, Role.TECHNICAL_ADMIN);
    Person other = h2Examples.activeNormalEmployee(BEGIN_2026);
    User otherUser = other.getUser();
    otherUser.setOwner(other.getOffice());
    otherUser.save();
    commit();

    login(admin.getUsername());
    Map<String, String> params = new HashMap<>();
    params.put("user.id", otherUser.id.toString());
    params.put("user.username", otherUser.getUsername());
    params.put("user.owner.id", office.id.toString());
    params.put("password", NEW_PASSWORD);
    params.put("confirmPassword", NEW_PASSWORD);
    assertStatus(403, POST(Router.reverse("Users.save").url, params));

    JPA.em().clear();
    User reloaded = User.findById(otherUser.id);
    assertEquals(other.getOffice().id, reloaded.getOwner().id);
    assertFalse(reloaded.checkPassword(NEW_PASSWORD));
  }

  @Test
  public void userFormCannotMoveOwnUserToForeignOffice() {
    Person colleague = h2Examples.activeNormalEmployee(BEGIN_2026);
    Office office = colleague.getOffice();
    User admin = h2Examples.userWithOfficeRole(office, Role.TECHNICAL_ADMIN);
    User managed = new User();
    managed.setUsername("utente." + UUID.randomUUID());
    managed.setOwner(office);
    managed.save();
    Office foreign = h2Examples.activeNormalEmployee(BEGIN_2026).getOffice();
    commit();

    login(admin.getUsername());
    Map<String, String> params = new HashMap<>();
    params.put("user.id", managed.id.toString());
    params.put("user.username", managed.getUsername());
    params.put("user.owner.id", foreign.id.toString());
    assertStatus(403, POST(Router.reverse("Users.save").url, params));

    JPA.em().clear();
    assertEquals(office.id, ((User) User.findById(managed.id)).getOwner().id);
  }

  @Test
  public void userFormStillSavesAllowedFields() {
    Person colleague = h2Examples.activeNormalEmployee(BEGIN_2026);
    Office office = colleague.getOffice();
    User admin = h2Examples.userWithOfficeRole(office, Role.TECHNICAL_ADMIN);
    User managed = new User();
    managed.setUsername("utente." + UUID.randomUUID());
    managed.setOwner(office);
    managed.save();
    commit();

    login(admin.getUsername());
    String username = "rinominato." + UUID.randomUUID();
    Map<String, String> params = new HashMap<>();
    params.put("user.id", managed.id.toString());
    params.put("user.username", username);
    params.put("user.subjectId", "soggetto-1");
    params.put("user.owner.id", office.id.toString());
    params.put("user.disabled", "true");
    params.put("password", NEW_PASSWORD);
    params.put("confirmPassword", NEW_PASSWORD);
    assertStatus(302, POST(Router.reverse("Users.save").url, params));

    JPA.em().clear();
    User reloaded = User.findById(managed.id);
    assertEquals(username, reloaded.getUsername());
    assertEquals("soggetto-1", reloaded.getSubjectId());
    assertTrue(reloaded.isDisabled());
    assertTrue(reloaded.checkPassword(NEW_PASSWORD));
  }

  @Test
  public void badgeReaderFormCannotTakeReadersOfOtherOffices() {
    Person colleague = h2Examples.activeNormalEmployee(BEGIN_2026);
    Office office = colleague.getOffice();
    User admin = h2Examples.userWithOfficeRole(office, Role.TECHNICAL_ADMIN);
    Office foreign = h2Examples.activeNormalEmployee(BEGIN_2026).getOffice();
    User readerUser = new User();
    readerUser.setUsername("reader." + UUID.randomUUID());
    readerUser.updatePassword(H2Examples.DEFAULT_PASSWORD);
    readerUser.setOwner(foreign);
    readerUser.save();
    BadgeReader badgeReader = new BadgeReader();
    badgeReader.setCode("lettore-" + UUID.randomUUID());
    badgeReader.setUser(readerUser);
    badgeReader.save();
    commit();

    login(admin.getUsername());
    Map<String, String> params = new HashMap<>();
    params.put("user.id", readerUser.id.toString());
    params.put("user.owner.id", office.id.toString());
    params.put("user.roles", "ADMIN");
    params.put("newPass", NEW_PASSWORD);
    assertStatus(403, POST(Router.reverse("BadgeReaders.changePassword").url, params));

    JPA.em().clear();
    User reloaded = User.findById(readerUser.id);
    assertEquals(foreign.id, reloaded.getOwner().id);
    assertTrue(reloaded.getRoles().isEmpty());
    assertFalse(reloaded.checkPassword(NEW_PASSWORD));
  }

  @Test
  public void badgeReaderCreationCannotReuseExistingUsers() {
    Person colleague = h2Examples.activeNormalEmployee(BEGIN_2026);
    Office office = colleague.getOffice();
    User admin = h2Examples.userWithOfficeRole(office, Role.TECHNICAL_ADMIN);
    User victim = h2Examples.activeNormalEmployee(BEGIN_2026).getUser();
    commit();

    login(admin.getUsername());
    String code = "lettore-" + UUID.randomUUID();
    Map<String, String> params = new HashMap<>();
    params.put("badgeReader.code", code);
    params.put("office.id", office.id.toString());
    params.put("user.id", victim.id.toString());
    params.put("user.username", victim.getUsername());
    params.put("user.password", NEW_PASSWORD);
    assertStatus(400, POST(Router.reverse("BadgeReaders.save").url, params));

    JPA.em().clear();
    assertNull(BadgeReader.find("byCode", code).first());
    assertFalse(((User) User.findById(victim.id)).checkPassword(NEW_PASSWORD));
  }

  @Test
  public void badgeReaderInfoCannotMoveReadersOfOtherOffices() {
    Person colleague = h2Examples.activeNormalEmployee(BEGIN_2026);
    Office office = colleague.getOffice();
    User admin = h2Examples.userWithOfficeRole(office, Role.TECHNICAL_ADMIN);
    Office foreign = h2Examples.activeNormalEmployee(BEGIN_2026).getOffice();
    User readerUser = new User();
    readerUser.setUsername("reader." + UUID.randomUUID());
    readerUser.updatePassword(H2Examples.DEFAULT_PASSWORD);
    readerUser.setOwner(foreign);
    readerUser.save();
    BadgeReader badgeReader = new BadgeReader();
    badgeReader.setCode("lettore-" + UUID.randomUUID());
    badgeReader.setUser(readerUser);
    badgeReader.save();
    commit();

    login(admin.getUsername());
    Map<String, String> params = new HashMap<>();
    params.put("badgeReader.id", badgeReader.id.toString());
    params.put("badgeReader.code", badgeReader.getCode());
    params.put("badgeReader.user.owner.id", office.id.toString());
    params.put("owner.id", office.id.toString());
    assertStatus(403, POST(Router.reverse("BadgeReaders.updateInfo").url, params));

    JPA.em().clear();
    assertEquals(foreign.id, ((User) User.findById(readerUser.id)).getOwner().id);
  }

  @Test
  public void badgeReaderInfoCannotChangeTheReaderUser() {
    Person colleague = h2Examples.activeNormalEmployee(BEGIN_2026);
    Office office = colleague.getOffice();
    User admin = h2Examples.userWithOfficeRole(office, Role.TECHNICAL_ADMIN);
    User readerUser = new User();
    readerUser.setUsername("reader." + UUID.randomUUID());
    readerUser.updatePassword(H2Examples.DEFAULT_PASSWORD);
    readerUser.setOwner(office);
    readerUser.save();
    BadgeReader badgeReader = new BadgeReader();
    badgeReader.setCode("lettore-" + UUID.randomUUID());
    badgeReader.setUser(readerUser);
    badgeReader.save();
    User victim = h2Examples.activeNormalEmployee(BEGIN_2026).getUser();
    commit();

    login(admin.getUsername());
    Map<String, String> params = new HashMap<>();
    params.put("badgeReader.id", badgeReader.id.toString());
    params.put("badgeReader.code", badgeReader.getCode());
    params.put("badgeReader.user.id", victim.id.toString());
    params.put("owner.id", office.id.toString());
    POST(Router.reverse("BadgeReaders.updateInfo").url, params);

    JPA.em().clear();
    assertEquals(readerUser.id, ((BadgeReader) BadgeReader.findById(badgeReader.id))
        .getUser().id);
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
