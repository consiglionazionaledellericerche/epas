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
import models.BadgeSystem;
import models.Office;
import models.Person;
import models.PersonOffice;
import models.Qualification;
import models.Role;
import models.User;
import models.UsersRolesOffices;
import models.Zone;
import models.ZoneToZones;
import models.enumerate.AccountRole;
import org.joda.time.LocalDate;
import org.junit.Test;
import play.db.jpa.JPA;
import play.mvc.Http.Response;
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
    params.put("user.subjectId", "soggetto-2");
    // la richiesta va a buon fine, ma salva solo i campi previsti
    assertStatus(302, POST(Router.reverse("Users.save").url, params));

    JPA.em().clear();
    User reloaded = User.findById(admin.id);
    assertEquals("soggetto-2", reloaded.getSubjectId());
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
    badgeReader.assignUser(readerUser);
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
    params.put("confirmPassword", NEW_PASSWORD);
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
    badgeReader.assignUser(readerUser);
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
    badgeReader.assignUser(readerUser);
    badgeReader.save();
    User victim = h2Examples.activeNormalEmployee(BEGIN_2026).getUser();
    commit();

    login(admin.getUsername());
    Map<String, String> params = new HashMap<>();
    params.put("badgeReader.id", badgeReader.id.toString());
    params.put("badgeReader.code", badgeReader.getCode());
    params.put("badgeReader.user.id", victim.id.toString());
    params.put("badgeReader.description", "nuova descrizione");
    params.put("owner.id", office.id.toString());
    assertStatus(302, POST(Router.reverse("BadgeReaders.updateInfo").url, params));

    JPA.em().clear();
    BadgeReader reloaded = BadgeReader.findById(badgeReader.id);
    assertEquals("nuova descrizione", reloaded.getDescription());
    assertEquals(readerUser.id, reloaded.getUser().getId());
  }

  @Test
  public void userFormCannotRemoveOwnerOfUserWithoutPerson() {
    Person colleague = h2Examples.activeNormalEmployee(BEGIN_2026);
    Office office = colleague.getOffice();
    User admin = h2Examples.userWithOfficeRole(office, Role.TECHNICAL_ADMIN);
    User managed = new User();
    managed.setUsername("utente." + UUID.randomUUID());
    managed.setOwner(office);
    managed.save();
    commit();

    login(admin.getUsername());
    Map<String, String> params = new HashMap<>();
    params.put("user.id", managed.id.toString());
    params.put("user.username", managed.getUsername());
    params.put("user.owner.id", "");
    assertStatus(403, POST(Router.reverse("Users.save").url, params));

    JPA.em().clear();
    assertEquals(office.id, ((User) User.findById(managed.id)).getOwner().id);
  }

  @Test
  public void userFormCannotRemoveOwnerOfUserWithPersonInOtherOffice() {
    Person colleague = h2Examples.activeNormalEmployee(BEGIN_2026);
    Office office = colleague.getOffice();
    User admin = h2Examples.userWithOfficeRole(office, Role.TECHNICAL_ADMIN);
    Person other = h2Examples.activeNormalEmployee(BEGIN_2026);
    User managed = other.getUser();
    managed.setOwner(office);
    managed.save();
    commit();

    login(admin.getUsername());
    Map<String, String> params = new HashMap<>();
    params.put("user.id", managed.id.toString());
    params.put("user.username", managed.getUsername());
    params.put("user.owner.id", "");
    assertStatus(403, POST(Router.reverse("Users.save").url, params));

    JPA.em().clear();
    assertEquals(office.id, ((User) User.findById(managed.id)).getOwner().id);
  }

  @Test
  public void userFormRemovesOwnerWhenAllowedOnThePersonOffice() {
    Person person = h2Examples.activeNormalEmployee(BEGIN_2026);
    Office office = person.getOffice();
    User admin = h2Examples.userWithOfficeRole(office, Role.TECHNICAL_ADMIN);
    User managed = person.getUser();
    managed.setOwner(office);
    managed.save();
    commit();

    login(admin.getUsername());
    Map<String, String> params = new HashMap<>();
    params.put("user.id", managed.id.toString());
    params.put("user.username", managed.getUsername());
    params.put("user.owner.id", "");
    assertStatus(302, POST(Router.reverse("Users.save").url, params));

    JPA.em().clear();
    assertNull(((User) User.findById(managed.id)).getOwner());
  }

  @Test
  public void userFormKeepsTheCurrentOwnerAmongTheChoices() {
    Person person = h2Examples.activeNormalEmployee(BEGIN_2026);
    User admin = h2Examples.userWithOfficeRole(person.getOffice(), Role.TECHNICAL_ADMIN);
    Office foreign = h2Examples.activeNormalEmployee(BEGIN_2026).getOffice();
    User managed = person.getUser();
    managed.setOwner(foreign);
    managed.save();
    commit();

    login(admin.getUsername());
    Map<String, Object> args = new HashMap<>();
    args.put("userId", managed.id);
    Response page = GET(Router.reverse("Users.edit", args).url);
    assertIsOk(page);
    assertTrue(getContent(page).matches(
        "(?s).*<option value=\"" + foreign.id + "\" selected>.*"));
  }

  @Test
  public void registryManagerAccountEditsPersonsWithoutOffice() {
    Person person = h2Examples.activeNormalEmployee(BEGIN_2026);
    Office office = person.getOffice();
    Qualification qualification = Qualification.find("byQualification", 4).first();
    if (qualification == null) {
      qualification = new Qualification();
      qualification.setQualification(4);
      qualification.setDescription("Qualifica di prova");
      qualification.save();
    }
    person.setQualification(qualification);
    person.setEmail("persona." + UUID.randomUUID() + "@example.org");
    person.save();
    // persona senza afferenze
    PersonOffice.delete("person = ?1", person);
    User registry = h2Examples.activeNormalEmployee(BEGIN_2026).getUser();
    registry.getRoles().add(AccountRole.REGISTRY_MANAGER);
    registry.save();
    commit();

    login(registry.getUsername());
    Map<String, String> params = personParams(person, office);
    params.put("person.surname", "Corretto");
    assertStatus(302, POST(Router.reverse("Persons.update").url, params));

    // l'anagrafica è aggiornata; la sede non si assegna da qui ma dalle afferenze
    JPA.em().clear();
    Person reloaded = Person.findById(person.id);
    assertEquals("Corretto", reloaded.getSurname());
    assertNull(reloaded.getOffice());
  }

  @Test
  public void refusedRequestsDoNotSaveBoundEntities() {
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
    params.put("user.willBeSaved", "true");
    params.put("user.disabled", "true");
    assertStatus(403, POST(Router.reverse("Users.save").url, params));

    JPA.em().clear();
    assertFalse(((User) User.findById(otherUser.id)).isDisabled());
  }

  @Test
  public void internalParamsInQueryStringOfNonFormRequestsAreIgnored() {
    Person colleague = h2Examples.activeNormalEmployee(BEGIN_2026);
    User admin = h2Examples.userWithOfficeRole(colleague.getOffice(), Role.TECHNICAL_ADMIN);
    Person other = h2Examples.activeNormalEmployee(BEGIN_2026);
    User otherUser = other.getUser();
    otherUser.setOwner(other.getOffice());
    otherUser.save();
    commit();

    login(admin.getUsername());
    // %ZZ non è decodificabile e la chiave è codificata: Play la decodifica comunque
    String url = Router.reverse("Users.save").url + "?x=%ZZ&user.id=" + otherUser.id
        + "&user.will%42eSaved=true&user.disabled=true";
    assertStatus(403, POST(url, "application/json", "{}"));

    JPA.em().clear();
    assertFalse(((User) User.findById(otherUser.id)).isDisabled());
  }

  @Test
  public void permissionHelpersAreNotActions() throws NoSuchMethodException {
    assertNotNull(BadgeReaders.class.getMethod("ownerOrUser", User.class)
        .getAnnotation(play.mvc.Util.class));
  }

  private static BadgeReader readerOf(Office owner) {
    User readerUser = new User();
    readerUser.setUsername("reader." + UUID.randomUUID());
    readerUser.updatePassword(H2Examples.DEFAULT_PASSWORD);
    readerUser.setOwner(owner);
    readerUser.save();
    BadgeReader badgeReader = new BadgeReader();
    badgeReader.setCode("lettore-" + UUID.randomUUID());
    badgeReader.assignUser(readerUser);
    badgeReader.save();
    return badgeReader;
  }

  private static Zone zoneOf(BadgeReader reader) {
    Zone zone = new Zone();
    zone.setName("zona-" + UUID.randomUUID());
    zone.setBadgeReader(reader);
    zone.save();
    return zone;
  }

  private static long linkCount() {
    return ZoneToZones.count();
  }

  @Test
  public void zoneFormsWorkOnZonesOfTheOwnReaders() {
    Person colleague = h2Examples.activeNormalEmployee(BEGIN_2026);
    User admin = h2Examples.userWithOfficeRole(colleague.getOffice(), Role.TECHNICAL_ADMIN);
    BadgeReader reader = readerOf(colleague.getOffice());
    Zone first = zoneOf(reader);
    Zone second = zoneOf(reader);
    commit();

    login(admin.getUsername());
    final long links = linkCount();
    Map<String, String> params = new HashMap<>();
    params.put("link.zoneBase.id", first.id.toString());
    params.put("link.zoneLinked.id", second.id.toString());
    params.put("link.delay", "5");
    assertStatus(302, POST(Router.reverse("Zones.saveLinks").url, params));
    JPA.em().clear();
    assertEquals(links + 1, linkCount());
    // lo stesso collegamento non si ripete e l'errore non resta per la pagina successiva
    Response duplicate = POST(Router.reverse("Zones.saveLinks").url, params);
    assertIsOk(duplicate);
    assertTrue(getContent(duplicate).contains("Esiste gi"));
    final play.mvc.Http.Cookie flashCookie = duplicate.cookies.get("PLAY_FLASH");
    assertTrue(flashCookie == null || !flashCookie.value.contains("Esiste"));
    assertEquals(links + 1, linkCount());

    Map<String, String> zone = new HashMap<>();
    zone.put("readerId", reader.id.toString());
    zone.put("zone.name", "zona-" + UUID.randomUUID());
    assertStatus(302, POST(Router.reverse("Zones.save").url, zone));
  }

  @Test
  public void zoneFormsCannotUseZonesOfOtherOffices() {
    Person colleague = h2Examples.activeNormalEmployee(BEGIN_2026);
    User admin = h2Examples.userWithOfficeRole(colleague.getOffice(), Role.TECHNICAL_ADMIN);
    BadgeReader reader = readerOf(colleague.getOffice());
    Zone own = zoneOf(reader);
    Zone ownOther = zoneOf(reader);
    Office foreignOffice = h2Examples.activeNormalEmployee(BEGIN_2026).getOffice();
    BadgeReader foreignReader = readerOf(foreignOffice);
    BadgeSystem foreignSystem = new BadgeSystem();
    foreignSystem.setName("sistema-" + UUID.randomUUID());
    foreignSystem.setOffice(foreignOffice);
    foreignSystem.save();
    foreignReader.getBadgeSystems().add(foreignSystem);
    foreignReader.save();
    Zone foreign = zoneOf(foreignReader);
    Zone foreignOther = zoneOf(foreignReader);
    commit();

    login(admin.getUsername());
    final long links = linkCount();
    // collegamento verso una zona di un'altra sede
    Map<String, String> params = new HashMap<>();
    params.put("link.zoneBase.id", own.id.toString());
    params.put("link.zoneLinked.id", foreign.id.toString());
    params.put("link.delay", "5");
    assertStatus(400, POST(Router.reverse("Zones.saveLinks").url, params));
    // zone di un'altra sede spostate in memoria sul proprio lettore
    params.put("link.zoneBase.id", foreign.id.toString());
    params.put("link.zoneBase.badgeReader.id", reader.id.toString());
    params.put("link.zoneLinked.id", foreignOther.id.toString());
    params.put("link.zoneLinked.badgeReader.id", reader.id.toString());
    assertStatus(403, POST(Router.reverse("Zones.saveLinks").url, params));
    // un collegamento tra zone proprie non modifica il lettore di un'altra sede
    Map<String, String> sneaky = new HashMap<>();
    sneaky.put("link.zoneBase.id", own.id.toString());
    sneaky.put("link.zoneLinked.id", ownOther.id.toString());
    sneaky.put("link.delay", "5");
    sneaky.put("link.zoneBase.badgeReader.id", foreignReader.id.toString());
    sneaky.put("link.zoneBase.badgeReader.badgeSystems.id", "");
    assertStatus(302, POST(Router.reverse("Zones.saveLinks").url, sneaky));
    // né lo fa una nuova zona, né questa può essere una zona già esistente
    Map<String, String> zone = new HashMap<>();
    zone.put("readerId", reader.id.toString());
    zone.put("zone.id", foreign.id.toString());
    zone.put("zone.name", "zona-" + UUID.randomUUID());
    zone.put("zone.badgeReader.id", foreignReader.id.toString());
    zone.put("zone.badgeReader.badgeSystems.id", "");
    assertStatus(302, POST(Router.reverse("Zones.save").url, zone));

    // il form dei collegamenti non mostra zone di altre sedi indicate nei parametri
    ZoneToZones ownLink = ZoneToZones.find("zoneBase = ?1", own).first();
    Map<String, Object> linkArgs = new HashMap<>();
    linkArgs.put("badgeReaderId", reader.id);
    Response page = GET(Router.reverse("Zones.linkZones", linkArgs).url + "&link.id="
        + ownLink.id + "&link.zoneBase.id=" + foreign.id);
    assertIsOk(page);
    assertFalse(getContent(page).contains(foreign.getName()));

    JPA.em().clear();
    assertEquals(links + 1, linkCount());
    Zone stored = Zone.findById(foreign.id);
    assertEquals(foreignReader.id, stored.getBadgeReader().id);
    assertEquals(1, ((BadgeReader) BadgeReader.findById(foreignReader.id))
        .getBadgeSystems().size());
  }

  @Test
  public void personFormAnswersNotFoundForMissingPersons() {
    Person colleague = h2Examples.activeNormalEmployee(BEGIN_2026);
    User registry = h2Examples.activeNormalEmployee(BEGIN_2026).getUser();
    registry.getRoles().add(AccountRole.REGISTRY_MANAGER);
    registry.save();
    commit();

    login(registry.getUsername());
    Map<String, String> params = personParams(colleague);
    params.put("person.id", "987654321");
    assertStatus(404, POST(Router.reverse("Persons.update").url, params));
  }

  @Test
  public void badgeReaderWithoutOwnerIsReservedToSystemAdministrators() {
    Person colleague = h2Examples.activeNormalEmployee(BEGIN_2026);
    User admin = h2Examples.userWithOfficeRole(colleague.getOffice(), Role.TECHNICAL_ADMIN);
    User readerUser = new User();
    readerUser.setUsername("reader." + UUID.randomUUID());
    readerUser.updatePassword(H2Examples.DEFAULT_PASSWORD);
    readerUser.save();
    BadgeReader badgeReader = new BadgeReader();
    badgeReader.setCode("lettore-" + UUID.randomUUID());
    badgeReader.assignUser(readerUser);
    badgeReader.save();
    commit();

    login(admin.getUsername());
    Map<String, Object> args = new HashMap<>();
    args.put("id", badgeReader.id);
    assertStatus(403, GET(Router.reverse("BadgeReaders.edit", args).url));
    Map<String, Object> zoneArgs = new HashMap<>();
    zoneArgs.put("badgeReaderId", badgeReader.id);
    assertStatus(403, GET(Router.reverse("Zones.insertZone", zoneArgs).url));
  }

  @Test
  public void personFormCannotChangeTheUserOfThePerson() {
    Person person = h2Examples.activeNormalEmployee(BEGIN_2026);
    Office office = person.getOffice();
    User admin = h2Examples.userWithOfficeRole(office, Role.REGISTRY_MANAGER);
    User victim = h2Examples.activeNormalEmployee(BEGIN_2026).getUser();
    final Long ownUserId = person.getUser().id;
    // la form richiede la qualifica
    Qualification qualification = Qualification.find("byQualification", 4).first();
    if (qualification == null) {
      qualification = new Qualification();
      qualification.setQualification(4);
      qualification.setDescription("Qualifica di prova");
      qualification.save();
    }
    person.setQualification(qualification);
    person.setEmail("persona." + UUID.randomUUID() + "@example.org");
    person.save();
    commit();

    login(admin.getUsername());
    Map<String, String> params = personParams(person);
    params.put("person.user.id", victim.id.toString());
    params.put("person.user.disabled", "true");
    params.put("person.user.roles", "ADMIN");
    final String number = "m-" + UUID.randomUUID();
    params.put("person.number", number);
    // la richiesta va a buon fine, ma l'utente della persona non cambia
    assertStatus(302, POST(Router.reverse("Persons.update").url, params));

    JPA.em().clear();
    Person reloaded = Person.findById(person.id);
    assertEquals(number, reloaded.getNumber());
    assertEquals(ownUserId, reloaded.getUser().getId());
    User reloadedVictim = User.findById(victim.id);
    assertFalse(reloadedVictim.isDisabled());
    assertTrue(reloadedVictim.getRoles().isEmpty());
  }

  @Test
  public void personFormCannotTakePersonsOfOtherOffices() {
    Person colleague = h2Examples.activeNormalEmployee(BEGIN_2026);
    Office office = colleague.getOffice();
    User admin = h2Examples.userWithOfficeRole(office, Role.REGISTRY_MANAGER);
    Person other = h2Examples.activeNormalEmployee(BEGIN_2026);
    final Long foreignOfficeId = other.getOffice().id;
    commit();

    login(admin.getUsername());
    Map<String, String> params = personParams(other);
    params.put("person.office.id", office.id.toString());
    assertStatus(403, POST(Router.reverse("Persons.update").url, params));

    JPA.em().clear();
    assertEquals(foreignOfficeId, ((Person) Person.findById(other.id)).getOffice().id);
  }

  @Test
  public void personFormCannotBorrowRolesThroughTheOffice() {
    Person colleague = h2Examples.activeNormalEmployee(BEGIN_2026);
    Office office = colleague.getOffice();
    User admin = h2Examples.userWithOfficeRole(office, Role.REGISTRY_MANAGER);
    UsersRolesOffices adminUro = UsersRolesOffices.find("byUser", admin).first();
    Person other = h2Examples.activeNormalEmployee(BEGIN_2026);
    final String number = other.getNumber();
    commit();

    login(admin.getUsername());
    Map<String, String> params = personParams(other);
    // assegnazione di ruolo dell'operatore su un'altra sede, aggiunta alla sede della persona
    params.put("person.office.usersRolesOffices.id", adminUro.id.toString());
    params.put("person.number", "m-" + UUID.randomUUID());
    assertStatus(403, POST(Router.reverse("Persons.update").url, params));

    JPA.em().clear();
    assertEquals(number, ((Person) Person.findById(other.id)).getNumber());
  }

  private Map<String, String> personParams(Person person) {
    return personParams(person, person.getOffice());
  }

  private Map<String, String> personParams(Person person, Office office) {
    Map<String, String> params = new HashMap<>();
    params.put("person.id", person.id.toString());
    params.put("person.name", person.getName());
    params.put("person.surname", person.getSurname());
    params.put("person.office.id", office.id.toString());
    if (person.getEmail() != null) {
      params.put("person.email", person.getEmail());
    }
    return params;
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
