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
import dao.CompetenceCodeDao;
import dao.absences.AbsenceComponentDao;
import db.h2support.H2Examples;
import java.util.HashMap;
import java.util.Map;
import javax.inject.Inject;
import manager.PersonOfficeManager;
import manager.UploadSituationManager;
import manager.services.absences.AbsenceService;
import models.Competence;
import models.CompetenceCode;
import models.CompetenceCodeGroup;
import models.ContractMonthRecap;
import models.Office;
import models.Person;
import models.PersonDay;
import models.PersonMonthRecap;
import models.Role;
import models.Stamping;
import models.Stamping.WayType;
import models.User;
import models.UsersRolesOffices;
import models.absences.Absence;
import models.absences.JustifiedType.JustifiedTypeName;
import models.absences.definitions.DefaultGroup;
import models.enumerate.AccountRole;
import models.enumerate.LimitType;
import models.enumerate.LimitUnit;
import org.joda.time.LocalDate;
import org.junit.Before;
import org.junit.Test;
import play.db.jpa.JPA;
import play.mvc.Http.Response;
import play.mvc.Router;
import play.test.FunctionalTest;

/**
 * Dopo un trasferimento ogni sede continua a vedere e modificare i giorni in cui la persona le
 * afferiva, e solo quelli, sia dalle pagine sia dai servizi REST.
 */
@StaticInject
public class TransferPermissionsTest extends FunctionalTest {

  private static final LocalDate BEGIN = new LocalDate(2026, 1, 1);
  private static final LocalDate BEFORE = new LocalDate(2026, 3, 10);
  private static final LocalDate TRANSFER = new LocalDate(2026, 3, 16);
  private static final LocalDate AFTER = new LocalDate(2026, 3, 18);

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static PersonOfficeManager personOfficeManager;
  @Inject
  private static AbsenceService absenceService;
  @Inject
  private static AbsenceComponentDao absenceComponentDao;
  @Inject
  private static CompetenceCodeDao competenceCodeDao;
  @Inject
  private static UploadSituationManager uploadSituationManager;

  private Person person;
  private Office source;
  private Office destination;
  private Stamping stampingBefore;
  private Stamping stampingAfter;
  private Absence absenceBefore;
  private Absence absenceAfter;

  /**
   * Una persona passata dalla sede A alla sede B il 16 marzo, con dati in entrambe.
   */
  @Before
  public void createPerson() {
    absenceService.enumInitializator();
    person = h2Examples.activeNormalEmployee(BEGIN);
    source = rename(person.getOffice(), "A");
    destination = rename(h2Examples.activeNormalEmployee(BEGIN).getOffice(), "B");
    person.setName("Nome");
    person.setSurname("Cognome" + person.id);
    person.setEmail("person" + person.id + "@example.org");
    person.setNumber("N" + person.id);
    person.save();
    stampingBefore = stamping(BEFORE);
    stampingAfter = stamping(AFTER);
    absenceBefore = absence(BEFORE.plusDays(1));
    absenceAfter = absence(AFTER.plusDays(1));
    personOfficeManager.changeOffice(person, destination, TRANSFER);
    competence(source, 31);
    competence(destination, 42);
    JPA.em().flush();
  }

  @Test
  public void absencesAreInsertedByTheOfficeOfTheDay() {
    final String sourceAdmin = admin(source, Role.PERSONNEL_ADMIN);
    final String destinationAdmin = admin(destination, Role.PERSONNEL_ADMIN);
    commit();

    login(sourceAdmin);
    assertStatus(302, saveAbsence(BEFORE.plusDays(2)));
    assertStatus(403, saveAbsence(AFTER.plusDays(5)));
    login(destinationAdmin);
    assertStatus(403, saveAbsence(BEFORE.minusDays(1)));
    assertStatus(302, saveAbsence(AFTER.plusDays(5)));
  }

  @Test
  public void restStampingsBelongToTheOfficeOfTheDay() {
    final String sourceClient = admin(source, Role.BADGE_READER);
    final String destinationClient = admin(destination, Role.BADGE_READER);
    commit();

    login(sourceClient);
    assertIsOk(GET("/rest/v3/stampings/show?id=" + stampingBefore.id));
    assertStatus(403, GET("/rest/v3/stampings/show?id=" + stampingAfter.id));
    login(destinationClient);
    assertStatus(403, GET("/rest/v3/stampings/show?id=" + stampingBefore.id));
    assertIsOk(GET("/rest/v3/stampings/show?id=" + stampingAfter.id));
    assertStatus(403, DELETE("/rest/v3/stampings/delete?id=" + stampingBefore.id));
    JPA.em().clear();
    assertNotNull(Stamping.findById(stampingBefore.id));
  }

  @Test
  public void restListsContainOnlyTheDaysOfTheOffice() {
    final String sourceClient = admin(source, Role.REST_CLIENT);
    final String destinationClient = admin(destination, Role.REST_CLIENT);
    final String other =
        admin(h2Examples.activeNormalEmployee(BEGIN).getOffice(), Role.REST_CLIENT);
    commit();

    final String days = "/rest/persons/" + person.getEmail()
        + "/days?start=2026-03-01&end=2026-03-31";
    final String month = "/rest/v3/persondays/getMonthSituationByPerson?email="
        + person.getEmail() + "&year=2026&month=3";
    final String absences = "/rest/absences/absencesInPeriod?email=" + person.getEmail()
        + "&begin=2026-03-01&end=2026-03-31";
    final String competences = "/rest/persons/" + person.getEmail()
        + "/competences?start=2026-03-01&end=2026-03-31&code=S1";

    login(sourceClient);
    for (String url : new String[] {days, month, absences}) {
      final String text = ok(url);
      assertTrue(url + text, text.contains("2026-03-1" + (url == absences ? "1" : "0")));
      assertFalse(url + text, text.contains(url == absences ? "2026-03-19" : "2026-03-18"));
    }
    assertTrue(ok(competences).contains("31"));
    assertFalse(ok(competences).contains("42"));
    login(destinationClient);
    for (String url : new String[] {days, month, absences}) {
      final String text = ok(url);
      assertFalse(url + text, text.contains("2026-03-1" + (url == absences ? "1" : "0")));
      assertTrue(url + text, text.contains(url == absences ? "2026-03-19" : "2026-03-18"));
    }
    assertTrue(ok(competences).contains("42"));
    assertFalse(ok(competences).contains("31"));
    login(other);
    for (String url : new String[] {days, month, absences, competences}) {
      assertStatus(403, GET(url));
    }
  }

  @Test
  public void restDayAndAbsenceChecksUseTheDate() {
    final String sourceClient = admin(source, Role.REST_CLIENT);
    // la verifica delle assenze richiede il riepilogo del mese
    final ContractMonthRecap recap = new ContractMonthRecap();
    recap.setContract(person.getContracts().get(0));
    recap.setYear(2026);
    recap.setMonth(3);
    recap.save();
    commit();

    login(sourceClient);
    final String day = "/rest/v3/persondays/getDaySituation?email=" + person.getEmail() + "&date=";
    assertIsOk(GET(day + "2026-03-10"));
    assertStatus(403, GET(day + "2026-03-18"));
    final String check = "/rest/absences/checkAbsence?email=" + person.getEmail()
        + "&absenceCode=92";
    assertIsOk(GET(check + "&begin=2026-03-12&end=2026-03-13"));
    // un periodo a cavallo del trasferimento non è di una sola sede
    assertStatus(403, GET(check + "&begin=2026-03-12&end=2026-03-20"));
    // il riepilogo del mese contiene i saldi del contratto: servono entrambe le sedi
    assertStatus(403, GET("/rest/persondays/getMonthSituation?email=" + person.getEmail()
        + "&year=2026&month=3"));
  }

  @Test
  public void restCertificationsArePartialForOneOffice() {
    final String sourceClient = admin(source, Role.REST_CLIENT);
    commit();

    login(sourceClient);
    final String url = "/rest/v2/certifications/getMonthSituation?email=" + person.getEmail()
        + "&year=2026&month=3";
    final String text = ok(url);
    assertTrue(text, text.contains("2026-03-11"));
    assertFalse(text, text.contains("2026-03-19"));
    assertTrue(text, text.contains("31"));
    assertFalse(text, text.contains("42"));
  }

  /**
   * Chi ha i permessi su entrambe le sedi vede il mese intero, anche se le due sedi hanno
   * assegnato lo stesso valore dello stesso codice.
   */
  @Test
  public void restCertificationsOfBothOfficesAreSummed() {
    for (Object competence : Competence.find("person.id = ?1", person.id).fetch()) {
      ((Competence) competence).setValueApproved(44);
      ((Competence) competence).save();
    }
    final User client = h2Examples.userWithOfficeRole(source, Role.REST_CLIENT);
    final UsersRolesOffices uro = new UsersRolesOffices();
    uro.setUser(client);
    uro.setOffice(destination);
    uro.setRole(Role.find("byName", Role.REST_CLIENT).first());
    uro.save();
    commit();

    login(client.getUsername());
    final String text = ok("/rest/v2/certifications/getMonthSituation?email=" + person.getEmail()
        + "&year=2026&month=3").replace(" ", "");
    assertTrue(text, text.contains("\"quantity\":88"));
    assertFalse(text, text.contains("\"quantity\":44"));
  }

  @Test
  public void attestatiFileContainsOnlyTheOfficeData() {
    final String inSource = uploadSituationManager.createFile(source, 2026, 3);
    assertTrue(inSource, inSource.contains(person.getNumber() + " C S1 31"));
    assertFalse(inSource, inSource.contains(person.getNumber() + " C S1 42"));
    assertTrue(inSource, inSource.contains(person.getNumber() + " A 92 11 11"));
    assertFalse(inSource, inSource.contains(person.getNumber() + " A 92 19 19"));
    final String inDestination = uploadSituationManager.createFile(destination, 2026, 3);
    assertTrue(inDestination, inDestination.contains(person.getNumber() + " C S1 42"));
    assertTrue(inDestination, inDestination.contains(person.getNumber() + " A 92 19 19"));
    assertFalse(inDestination, inDestination.contains(person.getNumber() + " A 92 11 11"));
    // nel mese successivo la persona è solo nella nuova sede
    assertFalse(uploadSituationManager.createFile(source, 2026, 4).contains(person.getNumber()));
  }

  @Test
  public void trainingHoursAreInsertedByTheOfficeOfTheDays() {
    final String sourceAdmin = admin(source, Role.PERSONNEL_ADMIN);
    commit();

    login(sourceAdmin);
    assertStatus(302, saveTraining(3, 5));
    assertStatus(403, saveTraining(12, 20));
    assertStatus(403, saveTraining(24, 25));
    JPA.em().clear();
    assertEquals(1, PersonMonthRecap.count("person.id = ?1", person.id));
  }

  @Test
  public void webActionsUseTheDate() {
    final String sourceAdmin = admin(source, Role.PERSONNEL_ADMIN);
    commit();

    login(sourceAdmin);
    assertIsOk(GET(url("TimeVariations.addVariation", ImmutableMap.of(
        "absenceId", absenceBefore.id))));
    assertStatus(403, GET(url("TimeVariations.addVariation", ImmutableMap.of(
        "absenceId", absenceAfter.id))));
  }

  @Test
  public void eachOfficeEditsItsOwnCompetence() {
    final String destinationAdmin = admin(destination, Role.PERSONNEL_ADMIN);
    final CompetenceCodeGroup group = new CompetenceCodeGroup();
    group.setLabel("Gruppo di test " + person.id);
    group.setLimitType(LimitType.monthly);
    group.setLimitValue(100);
    group.setLimitUnit(LimitUnit.hours);
    group.save();
    final CompetenceCode code = new CompetenceCode();
    code.setCode("Y" + person.id);
    code.setDescription("Codice di test");
    code.setLimitType(LimitType.monthly);
    code.setLimitValue(10);
    code.setLimitUnit(LimitUnit.hours);
    code.setCompetenceCodeGroup(group);
    code.save();
    commit();

    login(destinationAdmin);
    assertIsOk(GET(editCompetenceUrl(code, destination)));
    assertStatus(403, GET(editCompetenceUrl(code, source)));
  }

  @Test
  public void futureMassiveTransferKeepsRoles() {
    final User administrator = h2Examples.userWithOfficeRole(source, Role.PERSONNEL_ADMIN);
    final User developer = h2Examples.userWithOfficeRole(source, Role.PERSONNEL_ADMIN);
    developer.getRoles().add(AccountRole.ADMIN);
    developer.save();
    shortName(personOf(administrator));
    shortName(personOf(developer));
    commit();

    login(developer.getUsername());
    assertStatus(302, POST(Router.reverse("Offices.executeTransfer").url, ImmutableMap.of(
        "sourceOffice.id", source.id.toString(),
        "destinationOffice.id", destination.id.toString(),
        "transferDate", LocalDate.now().plusMonths(2).toString("dd/MM/yyyy"))));
    JPA.em().clear();
    final Person moved = Person.findById(personOf(administrator).id);
    assertEquals(2, moved.getPersonOffices().size());
    assertEquals(1, UsersRolesOffices.count("user.id = ?1 and office.id = ?2 and role.name = ?3",
        administrator.id, source.id, Role.PERSONNEL_ADMIN));
    assertEquals(0, UsersRolesOffices.count("user.id = ?1 and office.id = ?2",
        administrator.id, destination.id));
  }

  private static Person personOf(User user) {
    return Person.find("user.id = ?1", user.id).first();
  }

  private void shortName(Person toRename) {
    toRename.setName("Nome");
    toRename.setSurname("Cognome" + toRename.id);
    toRename.save();
  }

  private String ok(String url) {
    final Response response = GET(url);
    assertIsOk(response);
    return getContent(response);
  }

  private Response saveAbsence(LocalDate date) {
    final Map<String, String> params = new HashMap<>();
    params.put("personId", person.id.toString());
    params.put("from", date.toString("dd/MM/yyyy"));
    params.put("to", date.toString("dd/MM/yyyy"));
    params.put("groupAbsenceType.id", absenceComponentDao
        .groupAbsenceTypeByName(DefaultGroup.MISSIONE_GIORNALIERA.name()).get().id.toString());
    params.put("absenceType.id", absenceComponentDao.absenceTypeByCode("92").get().id.toString());
    params.put("justifiedType.id", absenceComponentDao
        .getOrBuildJustifiedType(JustifiedTypeName.complete_day_and_add_overtime).id.toString());
    return POST(Router.reverse("AbsenceGroups.save").url, params);
  }

  private Response saveTraining(int begin, int end) {
    final Map<String, String> params = new HashMap<>();
    params.put("person.id", person.id.toString());
    params.put("begin", String.valueOf(begin));
    params.put("end", String.valueOf(end));
    params.put("value", "4");
    params.put("month", "3");
    params.put("year", "2026");
    return POST(Router.reverse("PersonMonths.save").url, params);
  }

  private String editCompetenceUrl(CompetenceCode code, Office office) {
    return url("Competences.editCompetence", ImmutableMap.of("personId", person.id,
        "competenceCodeId", code.id,
        "year", 2026, "month", 3, "officeId", office.id));
  }

  private static String url(String action, Map<String, Object> args) {
    return Router.reverse(action, new HashMap<>(args)).url;
  }

  private Stamping stamping(LocalDate date) {
    final PersonDay personDay = new PersonDay(person, date, 0, 0, 0);
    personDay.save();
    final Stamping stamping = new Stamping(personDay, date.toLocalDateTime(
        new org.joda.time.LocalTime(9, 0)));
    stamping.setWay(WayType.in);
    stamping.save();
    return stamping;
  }

  private Absence absence(LocalDate date) {
    final PersonDay personDay = new PersonDay(person, date, 0, 0, 0);
    personDay.save();
    final Absence absence = new Absence();
    absence.setPersonDay(personDay);
    absence.setAbsenceType(absenceComponentDao.absenceTypeByCode("92").get());
    absence.setJustifiedType(absenceComponentDao
        .getOrBuildJustifiedType(JustifiedTypeName.complete_day_and_add_overtime));
    absence.save();
    personDay.getAbsences().add(absence);
    return absence;
  }

  private void competence(Office office, int value) {
    final Competence competence = new Competence(person,
        competenceCodeDao.getCompetenceCodeByCode("S1"), 2026, 3);
    competence.setOffice(office);
    competence.setValueApproved(value);
    competence.save();
  }

  private static Office rename(Office office, String name) {
    office.setName("Sede " + name + " " + office.id);
    office.setCodeId(name + "-" + office.id);
    office.save();
    return office;
  }

  private static String admin(Office office, String role) {
    return h2Examples.userWithOfficeRole(office, role).getUsername();
  }

  private static void commit() {
    JPA.em().getTransaction().commit();
    JPA.em().getTransaction().begin();
  }

  private void login(String username) {
    clearCookies();
    POST("/login?username=" + username + "&password=" + H2Examples.DEFAULT_PASSWORD);
  }
}
