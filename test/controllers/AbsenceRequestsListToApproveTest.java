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
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.inject.Inject;
import manager.configurations.ConfigurationManager;
import manager.configurations.EpasParam;
import models.Office;
import models.Person;
import models.Role;
import models.User;
import models.UsersRolesOffices;
import models.flows.AbsenceRequest;
import models.flows.AbsenceRequestEvent;
import models.flows.Affiliation;
import models.flows.Group;
import models.flows.enumerate.AbsenceRequestEventType;
import models.flows.enumerate.AbsenceRequestType;
import org.hibernate.Session;
import org.hibernate.stat.Statistics;
import org.joda.time.LocalDate;
import org.joda.time.LocalDateTime;
import org.joda.time.LocalTime;
import org.junit.Test;
import play.Logger;
import play.db.jpa.JPA;
import play.mvc.Http.Response;
import play.test.FunctionalTest;

/**
 * Pagina delle richieste di ferie da approvare (issue #713): ogni richiesta compare una volta
 * sola in ciascuna scheda, il numero di query non cresce con il numero di richieste e i flussi
 * terminati sono caricati a parte, solo per gli ultimi mesi.
 */
@StaticInject
public class AbsenceRequestsListToApproveTest extends FunctionalTest {

  private static final LocalDate BEGIN_2026 = new LocalDate(2026, 1, 1);
  private static final String URL = "/absencerequests/listtoapprove?type=VACATION_REQUEST";
  private static final String APPROVED_URL =
      "/absencerequests/listapproved?type=VACATION_REQUEST";

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static ConfigurationManager configurationManager;

  /**
   * Il responsabile di sede, anche amministratore del personale, vede ogni richiesta una volta
   * sola nelle schede da approvare, attive e terminate.
   */
  @Test
  public void seatSupervisorSeesEachRequestOnce() {
    Person colleague = h2Examples.activeNormalEmployee(BEGIN_2026);
    Office office = colleague.getOffice();
    enableFlows(office);
    User supervisor = supervisorAndAdmin(office);
    pendingRequest(colleague, supervisor);
    closedRequest(colleague, supervisor);
    commit();

    login(supervisor.getUsername());
    Response response = GET(URL);
    assertIsOk(response);
    String body = getContent(response);

    String name = colleague.getFullname();
    assertEquals("da approvare", 1, occurrences(tab(body, "approvandi"), name));
    assertEquals("attivi", 1, occurrences(tab(body, "attivo"), name));
    assertEquals("terminati non caricati con la pagina", 0,
        occurrences(tab(body, "nonAttivo"), name));
    assertTrue(tab(body, "nonAttivo").contains("data-load-on-show=\"/absencerequests/"
        + "listapproved?type=VACATION_REQUEST\""));
    assertEquals("terminati", 1, occurrences(approved(APPROVED_URL), name));
    // lo stato attuale è l'ultimo evento della richiesta
    assertEquals("stato attuale da approvare", 1, occurrences(tab(body, "approvandi"),
        "Richiesta approvata dal responsabile del gruppo di lavoro"));
    assertEquals("stato attuale attivi", 1, occurrences(tab(body, "attivo"),
        "Richiesta approvata dal responsabile del gruppo di lavoro"));
  }

  /**
   * Il responsabile di gruppo vede una volta sola le richieste di una persona affiliata a due
   * suoi gruppi.
   */
  @Test
  public void groupManagerSeesEachRequestOnce() {
    Person colleague = h2Examples.activeNormalEmployee(BEGIN_2026);
    Office office = colleague.getOffice();
    enableFlows(office);
    User manager = h2Examples.userWithOfficeRole(office, Role.GROUP_MANAGER);
    Person managerPerson = Person.find("byUser", manager).first();
    affiliation(colleague, group(managerPerson));
    affiliation(colleague, group(managerPerson));

    AbsenceRequest toApprove = request(colleague, LocalDateTime.now().plusDays(21));
    toApprove.setManagerApprovalRequired(true);
    toApprove.setOfficeHeadApprovalRequired(true);
    toApprove.setFlowStarted(true);
    toApprove.save();
    event(toApprove, manager, AbsenceRequestEventType.STARTING_APPROVAL_FLOW, 1);
    pendingRequest(colleague, manager);
    AbsenceRequest closed = request(colleague, LocalDateTime.now().minusDays(7));
    closed.setManagerApprovalRequired(true);
    closed.setManagerApproved(LocalDateTime.now().minusDays(8));
    closed.setOfficeHeadApprovalRequired(false);
    closed.setFlowStarted(true);
    closed.setFlowEnded(true);
    closed.save();
    event(closed, manager, AbsenceRequestEventType.COMPLETE, 1);
    commit();

    login(manager.getUsername());
    Response response = GET(URL);
    assertIsOk(response);
    String body = getContent(response);

    String name = colleague.getFullname();
    assertEquals("da approvare", 1, occurrences(tab(body, "approvandi"), name));
    assertEquals("attivi", 1, occurrences(tab(body, "attivo"), name));
    assertEquals("terminati", 1, occurrences(approved(APPROVED_URL), name));
  }

  /**
   * I flussi terminati sono quelli iniziati negli ultimi 3 mesi, oppure nel numero di mesi
   * scelto tra quelli previsti.
   */
  @Test
  public void approvedRequestsOfTheSelectedMonths() {
    Person recent = h2Examples.activeNormalEmployee(BEGIN_2026);
    Office office = recent.getOffice();
    enableFlows(office);
    Person old = h2Examples.activeNormalEmployee(office, BEGIN_2026);
    Person boundary = h2Examples.activeNormalEmployee(office, BEGIN_2026);
    User supervisor = supervisorAndAdmin(office);
    closedRequest(recent, supervisor);
    closedRequest(old, supervisor, LocalDateTime.now().minusMonths(5));
    // una richiesta giornaliera che inizia il primo giorno del periodo è compresa
    closedRequest(boundary, supervisor,
        LocalDate.now().minusMonths(3).toLocalDateTime(LocalTime.MIDNIGHT));
    commit();

    login(supervisor.getUsername());
    String threeMonths = approved(APPROVED_URL);
    assertEquals(1, occurrences(threeMonths, recent.getFullname()));
    assertEquals(0, occurrences(threeMonths, old.getFullname()));
    assertEquals(1, occurrences(threeMonths, boundary.getFullname()));
    assertTrue(threeMonths.contains("<option value=\"3\" selected>"));

    String sixMonths = approved(APPROVED_URL + "&months=6");
    assertEquals(1, occurrences(sixMonths, recent.getFullname()));
    assertEquals(1, occurrences(sixMonths, old.getFullname()));

    // un numero di mesi non previsto vale come il default
    String invalid = approved(APPROVED_URL + "&months=120");
    assertEquals(0, occurrences(invalid, old.getFullname()));
  }

  /**
   * Il numero di query della pagina non dipende dal numero di richieste.
   */
  @Test
  public void queriesDoNotGrowWithRequests() {
    long[] three = queriesForOfficeWith(3);
    long[] nine = queriesForOfficeWith(9);
    Logger.info("AbsenceRequests.listToApprove: query con 3 persone = %s, con 9 persone = %s",
        three[0], nine[0]);
    Logger.info("AbsenceRequests.listApproved: query con 3 persone = %s, con 9 persone = %s",
        three[1], nine[1]);
    assertTrue("listToApprove, query con 3 persone: " + three[0] + ", con 9 persone: " + nine[0],
        nine[0] - three[0] <= 2);
    assertTrue("listApproved, query con 3 persone: " + three[1] + ", con 9 persone: " + nine[1],
        nine[1] - three[1] <= 2);
  }

  private long[] queriesForOfficeWith(int count) {
    Person first = h2Examples.activeNormalEmployee(BEGIN_2026);
    Office office = first.getOffice();
    enableFlows(office);
    User supervisor = supervisorAndAdmin(office);
    List<Person> people = new java.util.ArrayList<>();
    people.add(first);
    for (int i = 1; i < count; i++) {
      people.add(h2Examples.activeNormalEmployee(office, BEGIN_2026));
    }
    for (Person person : people) {
      pendingRequest(person, supervisor);
      waitingManagerRequest(person, supervisor);
      closedRequest(person, supervisor);
    }
    commit();

    login(supervisor.getUsername());
    return new long[] {queries(URL), queries(APPROVED_URL)};
  }

  /**
   * Query eseguite dalla seconda richiesta della pagina, la prima carica le cache.
   */
  private long queries(String url) {
    assertIsOk(GET(url));
    Statistics statistics = ((Session) JPA.em().getDelegate()).getSessionFactory()
        .getStatistics();
    statistics.clear();
    assertIsOk(GET(url));
    return statistics.getPrepareStatementCount();
  }

  private String approved(String url) {
    Response response = GET(url);
    assertIsOk(response);
    return getContent(response);
  }

  private User supervisorAndAdmin(Office office) {
    User user = h2Examples.userWithOfficeRole(office, Role.SEAT_SUPERVISOR);
    Role admin = Role.find("byName", Role.PERSONNEL_ADMIN).first();
    if (admin == null) {
      admin = new Role();
      admin.setName(Role.PERSONNEL_ADMIN);
      admin.save();
    }
    UsersRolesOffices uro = new UsersRolesOffices();
    uro.setUser(user);
    uro.setOffice(office);
    uro.setRole(admin);
    uro.save();
    user.getUsersRolesOffices().add(uro);
    return user;
  }

  /**
   * Richiesta già approvata dal responsabile di gruppo, in attesa del responsabile di sede.
   */
  private void pendingRequest(Person person, User owner) {
    AbsenceRequest request = request(person, LocalDateTime.now().plusDays(7));
    request.setManagerApprovalRequired(true);
    request.setManagerApproved(LocalDateTime.now().minusDays(1));
    request.setOfficeHeadApprovalRequired(true);
    request.setFlowStarted(true);
    request.save();
    event(request, owner, AbsenceRequestEventType.STARTING_APPROVAL_FLOW, 2);
    event(request, owner, AbsenceRequestEventType.MANAGER_APPROVAL, 1);
  }

  /**
   * Richiesta in attesa del responsabile di gruppo: per il responsabile di sede è solo attiva.
   */
  private void waitingManagerRequest(Person person, User owner) {
    AbsenceRequest request = request(person, LocalDateTime.now().plusDays(14));
    request.setManagerApprovalRequired(true);
    request.setOfficeHeadApprovalRequired(true);
    request.setFlowStarted(true);
    request.save();
    event(request, owner, AbsenceRequestEventType.STARTING_APPROVAL_FLOW, 1);
  }

  /**
   * Richiesta approvata dal responsabile di sede e terminata.
   */
  private void closedRequest(Person person, User owner) {
    closedRequest(person, owner, LocalDateTime.now().minusDays(7));
  }

  private void closedRequest(Person person, User owner, LocalDateTime start) {
    AbsenceRequest request = request(person, start);
    request.setManagerApprovalRequired(false);
    request.setOfficeHeadApprovalRequired(true);
    request.setOfficeHeadApproved(start.minusDays(1));
    request.setFlowStarted(true);
    request.setFlowEnded(true);
    request.save();
    event(request, owner, AbsenceRequestEventType.STARTING_APPROVAL_FLOW, 2);
    event(request, owner, AbsenceRequestEventType.COMPLETE, 1);
  }

  private AbsenceRequest request(Person person, LocalDateTime start) {
    AbsenceRequest request = new AbsenceRequest();
    request.setType(AbsenceRequestType.VACATION_REQUEST);
    request.setPerson(person);
    request.setStartAt(start);
    request.setEndTo(start.plusDays(1));
    request.setAdministrativeApprovalRequired(false);
    request.setOfficeHeadApprovalForManagerRequired(false);
    return request;
  }

  private void event(AbsenceRequest request, User owner, AbsenceRequestEventType type,
      int hoursAgo) {
    AbsenceRequestEvent event = AbsenceRequestEvent.builder()
        .absenceRequest(request).owner(owner).eventType(type)
        .createdAt(LocalDateTime.now().minusHours(hoursAgo)).build();
    event.save();
    request.getEvents().add(0, event);
  }

  private Group group(Person manager) {
    Group group = new Group();
    group.setName("gruppo-" + UUID.randomUUID());
    group.setOffice(manager.getOffice());
    group.setManager(manager);
    group.save();
    manager.getGroupsPeople().add(group);
    return group;
  }

  private void affiliation(Person person, Group group) {
    Affiliation affiliation = new Affiliation();
    affiliation.setGroup(group);
    affiliation.setPerson(person);
    affiliation.setBeginDate(java.time.LocalDate.of(2026, 1, 1));
    affiliation.save();
    group.getAffiliations().add(affiliation);
    person.getAffiliations().add(affiliation);
  }

  private void enableFlows(Office office) {
    configurationManager.updateBoolean(EpasParam.ENABLE_FLOWS, office, true,
        Optional.of(BEGIN_2026), Optional.absent(), true);
    office.refresh();
  }

  private static String tab(String body, String id) {
    Matcher matcher = Pattern.compile("<div role=\"tabpanel\" class=\"tab-pane[^\"]*\" id=\""
        + id + "\">(.*?)<div role=\"tabpanel\"|<div role=\"tabpanel\" class=\"tab-pane[^\"]*\" id=\""
        + id + "\">(.*)", Pattern.DOTALL).matcher(body);
    assertTrue("scheda " + id, matcher.find());
    return matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
  }

  private static int occurrences(String text, String value) {
    int count = 0;
    int index = text.indexOf(value);
    while (index >= 0) {
      count++;
      index = text.indexOf(value, index + value.length());
    }
    return count;
  }

  private void commit() {
    JPA.em().getTransaction().commit();
    JPA.em().getTransaction().begin();
  }

  private void login(String username) {
    POST("/login?username=" + username + "&password=" + H2Examples.DEFAULT_PASSWORD);
  }
}
