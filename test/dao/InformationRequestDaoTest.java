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

package dao;

import com.google.common.base.Optional;
import com.google.inject.Inject;
import common.injection.StaticInject;
import db.h2support.H2Examples;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import models.Office;
import models.Person;
import models.Role;
import models.User;
import models.UsersRolesOffices;
import models.base.InformationRequest;
import models.enumerate.InformationType;
import models.flows.Affiliation;
import models.flows.Group;
import models.flows.enumerate.InformationRequestEventType;
import models.informationrequests.IllnessRequest;
import models.informationrequests.InformationRequestEvent;
import models.informationrequests.ServiceRequest;
import org.joda.time.LocalDate;
import org.junit.Test;
import play.test.UnitTest;

/**
 * Richieste informative da approvare (issue #724): ogni ruolo vede solo le richieste delle sedi
 * su cui lo ha, e le condizioni di un ruolo non si aggiungono a quelle dell'altro.
 */
@StaticInject
public class InformationRequestDaoTest extends UnitTest {

  private static final LocalDate BEGIN_2026 = new LocalDate(2026, 1, 1);

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static InformationRequestDao informationRequestDao;
  @Inject
  private static UsersRolesOfficesDao uroDao;

  /**
   * Chi è responsabile di sede e amministratore del personale della stessa sede vede sia le
   * richieste di malattia che attendono l'amministratore sia quelle che attendono solo il
   * responsabile di sede.
   */
  @Test
  public void seatSupervisorAndPersonnelAdminConditionsAreIndependent() {
    Person employee = h2Examples.activeNormalEmployee(BEGIN_2026);
    Office office = employee.getOffice();
    User user = h2Examples.userWithOfficeRole(office, Role.SEAT_SUPERVISOR);
    addRole(user, office, Role.PERSONNEL_ADMIN);

    IllnessRequest toAdmin = illness(employee);
    toAdmin.setAdministrativeApprovalRequired(true);
    toAdmin.setOfficeHeadApprovalRequired(false);
    toAdmin.save();
    IllnessRequest toSeatSupervisor = illness(employee);
    toSeatSupervisor.setAdministrativeApprovalRequired(false);
    toSeatSupervisor.setOfficeHeadApprovalRequired(true);
    toSeatSupervisor.save();

    List<InformationRequest> results =
        toApprove(user, InformationType.ILLNESS_INFORMATION);
    assertTrue("attende l'amministratore del personale", results.contains(toAdmin));
    assertTrue("attende solo il responsabile di sede", results.contains(toSeatSupervisor));
    assertEquals(2, results.size());
  }

  /**
   * Il responsabile di sede non vede le richieste delle sedi su cui ha solo un altro ruolo.
   */
  @Test
  public void seatSupervisorOnlyOnOwnOffices() {
    Person employee = h2Examples.activeNormalEmployee(BEGIN_2026);
    Person otherEmployee = h2Examples.activeNormalEmployee(BEGIN_2026);
    User user = h2Examples.userWithOfficeRole(employee.getOffice(), Role.SEAT_SUPERVISOR);
    addRole(user, otherEmployee.getOffice(), Role.PERSONNEL_ADMIN);

    ServiceRequest own = service(employee);
    ServiceRequest other = service(otherEmployee);

    List<InformationRequest> results =
        toApprove(user, InformationType.SERVICE_INFORMATION);
    assertTrue(results.contains(own));
    assertFalse("sede su cui è solo amministratore del personale", results.contains(other));
  }

  /**
   * Il responsabile di un'altra sede non vede le proprie richieste, che non potrebbe approvare.
   */
  @Test
  public void seatSupervisorOfAnotherOfficeDoesNotSeeOwnRequests() {
    Person supervisor = h2Examples.activeNormalEmployee(BEGIN_2026);
    Person otherEmployee = h2Examples.activeNormalEmployee(BEGIN_2026);
    addRole(supervisor.getUser(), otherEmployee.getOffice(), Role.SEAT_SUPERVISOR);

    ServiceRequest own = service(supervisor);
    ServiceRequest other = service(otherEmployee);

    List<InformationRequest> results =
        toApprove(supervisor.getUser(), InformationType.SERVICE_INFORMATION);
    assertTrue(results.contains(other));
    assertFalse("propria richiesta di una sede su cui non è responsabile",
        results.contains(own));
  }

  /**
   * L'amministratore del personale non vede le richieste delle sedi su cui ha solo un altro
   * ruolo.
   */
  @Test
  public void personnelAdminOnlyOnOwnOffices() {
    Person employee = h2Examples.activeNormalEmployee(BEGIN_2026);
    Person otherEmployee = h2Examples.activeNormalEmployee(BEGIN_2026);
    User user = h2Examples.userWithOfficeRole(employee.getOffice(), Role.PERSONNEL_ADMIN);
    addRole(user, otherEmployee.getOffice(), Role.SEAT_SUPERVISOR);

    IllnessRequest own = illness(employee);
    own.setAdministrativeApprovalRequired(true);
    own.setOfficeHeadApprovalRequired(false);
    own.save();
    IllnessRequest other = illness(otherEmployee);
    other.setAdministrativeApprovalRequired(true);
    other.setOfficeHeadApprovalRequired(false);
    other.save();

    List<InformationRequest> results =
        toApprove(user, InformationType.ILLNESS_INFORMATION);
    assertTrue(results.contains(own));
    assertFalse("sede su cui è solo responsabile di sede", results.contains(other));
  }

  /**
   * Senza un ruolo da approvatore non ci sono richieste da approvare, anche se sulla sede ce
   * ne sono.
   */
  @Test
  public void noApproverRoleNoRequests() {
    Person employee = h2Examples.activeNormalEmployee(BEGIN_2026);
    User user = h2Examples.userWithOfficeRole(employee.getOffice(), Role.TECHNICAL_ADMIN);
    service(employee);

    assertTrue(toApprove(user, InformationType.SERVICE_INFORMATION).isEmpty());
  }

  /**
   * Il responsabile di gruppo vede tra i flussi terminati solo quelli che ha approvato o
   * respinto: non le malattie dei colleghi della sua sede, né i flussi delle persone del suo
   * gruppo conclusi da un altro responsabile.
   */
  @Test
  public void groupManagerSeesOnlyRequestsHeHandled() {
    Person member = h2Examples.activeNormalEmployee(BEGIN_2026);
    Office office = member.getOffice();
    Person colleague = h2Examples.activeNormalEmployee(office, BEGIN_2026);
    User user = h2Examples.userWithOfficeRole(office, Role.GROUP_MANAGER);
    addRole(user, office, Role.EMPLOYEE);
    User previousManager = h2Examples.userWithOfficeRole(office, Role.GROUP_MANAGER);
    Person manager = Person.<Person>find("byUser", user).first();
    affiliation(member, group(manager));

    ServiceRequest approved = approvedBy(closed(service(member)), user,
        InformationRequestEventType.MANAGER_ACKNOWLEDGMENT);
    ServiceRequest refused = approvedBy(closed(service(member)), user,
        InformationRequestEventType.MANAGER_REFUSAL);
    ServiceRequest byPrevious = approvedBy(closed(service(member)), previousManager,
        InformationRequestEventType.MANAGER_ACKNOWLEDGMENT);
    ServiceRequest colleagueService = closed(service(colleague));
    IllnessRequest memberIllness = closed(illness(member));
    IllnessRequest colleagueIllness = closed(illness(colleague));

    List<InformationRequest> services =
        approved(user, InformationType.SERVICE_INFORMATION);
    assertTrue(services.contains(approved));
    assertTrue(services.contains(refused));
    assertFalse("concluso da un altro responsabile", services.contains(byPrevious));
    assertFalse("collega non nel gruppo", services.contains(colleagueService));
    List<InformationRequest> illnesses =
        approved(user, InformationType.ILLNESS_INFORMATION);
    assertFalse("malattia di un collega", illnesses.contains(colleagueIllness));
    assertFalse("malattia di una persona del gruppo, flusso senza il responsabile di gruppo",
        illnesses.contains(memberIllness));
  }

  /**
   * Come in {@link models.flows.Group#getPeople()}, una persona fa parte del gruppo dal primo
   * giorno di affiliazione: le sue richieste sono subito tra quelle da approvare.
   */
  @Test
  public void groupManagerSeesMembersFromTheirFirstDay() {
    Person member = h2Examples.activeNormalEmployee(BEGIN_2026);
    User user = h2Examples.userWithOfficeRole(member.getOffice(), Role.GROUP_MANAGER);
    Person manager = Person.<Person>find("byUser", user).first();
    affiliation(member, group(manager), java.time.LocalDate.now());

    ServiceRequest pending = service(member);
    pending.setManagerApprovalRequired(true);
    pending.save();

    assertTrue(toApprove(user, InformationType.SERVICE_INFORMATION).contains(pending));
  }

  /**
   * Il responsabile di sede e l'amministratore del personale vedono tutti i flussi terminati
   * delle proprie sedi, malattie comprese, e non quelli delle sedi su cui hanno altri ruoli.
   */
  @Test
  public void seatSupervisorAndPersonnelAdminSeeClosedRequestsOfOwnOffices() {
    Person employee = h2Examples.activeNormalEmployee(BEGIN_2026);
    Person adminEmployee = h2Examples.activeNormalEmployee(BEGIN_2026);
    Person otherEmployee = h2Examples.activeNormalEmployee(BEGIN_2026);
    User user = h2Examples.userWithOfficeRole(employee.getOffice(), Role.SEAT_SUPERVISOR);
    addRole(user, adminEmployee.getOffice(), Role.PERSONNEL_ADMIN);
    addRole(user, otherEmployee.getOffice(), Role.TECHNICAL_ADMIN);

    IllnessRequest own = closed(illness(employee));
    IllnessRequest asAdmin = closed(illness(adminEmployee));
    IllnessRequest other = closed(illness(otherEmployee));
    IllnessRequest pending = illness(employee);
    pending.save();

    List<InformationRequest> results =
        approved(user, InformationType.ILLNESS_INFORMATION);
    assertTrue("sede del responsabile di sede", results.contains(own));
    assertTrue("sede dell'amministratore del personale", results.contains(asAdmin));
    assertFalse("sede su cui è solo amministratore tecnico", results.contains(other));
    assertFalse("flusso non terminato", results.contains(pending));
    assertEquals("nessun duplicato", 2, results.size());
  }

  private List<InformationRequest> approved(User user, InformationType type) {
    List<UsersRolesOffices> uros = uroDao.getUsersRolesOfficesByUser(user);
    return informationRequestDao.totallyApproved(uros, LocalDateTime.now().minusMonths(1),
        Optional.absent(), type, Person.<Person>find("byUser", user).first());
  }

  private <T extends InformationRequest> T approvedBy(T request, User owner,
      InformationRequestEventType eventType) {
    request.setManagerApprovalRequired(true);
    // il rifiuto azzera le approvazioni (InformationRequestManager.resetFlow)
    if (eventType == InformationRequestEventType.MANAGER_ACKNOWLEDGMENT) {
      request.setManagerApproved(LocalDateTime.now());
    }
    request.save();
    InformationRequestEvent.builder().informationRequest(request).owner(owner)
        .eventType(eventType).build().save();
    return request;
  }

  private <T extends InformationRequest> T closed(T request) {
    request.setStartAt(LocalDateTime.now().minusDays(1));
    request.setFlowEnded(true);
    request.save();
    return request;
  }

  private Group group(Person manager) {
    Group group = new Group();
    group.setName("gruppo-" + UUID.randomUUID());
    group.setOffice(manager.getOffice());
    group.setManager(manager);
    group.save();
    return group;
  }

  private void affiliation(Person person, Group group) {
    affiliation(person, group, java.time.LocalDate.of(2026, 1, 1));
  }

  private void affiliation(Person person, Group group, java.time.LocalDate beginDate) {
    Affiliation affiliation = new Affiliation();
    affiliation.setGroup(group);
    affiliation.setPerson(person);
    affiliation.setBeginDate(beginDate);
    affiliation.save();
  }

  private List<InformationRequest> toApprove(User user, InformationType type) {
    List<UsersRolesOffices> uros = uroDao.getUsersRolesOfficesByUser(user);
    return informationRequestDao.toApproveResults(uros, Optional.absent(), Optional.absent(),
        type, Person.<Person>find("byUser", user).first());
  }

  private void addRole(User user, Office office, String roleName) {
    Role role = Role.find("byName", roleName).first();
    if (role == null) {
      role = new Role();
      role.setName(roleName);
      role.save();
    }
    UsersRolesOffices uro = new UsersRolesOffices();
    uro.setUser(user);
    uro.setOffice(office);
    uro.setRole(role);
    uro.save();
    user.refresh();
  }

  private IllnessRequest illness(Person person) {
    IllnessRequest request = new IllnessRequest();
    started(request, person, InformationType.ILLNESS_INFORMATION);
    request.setBeginDate(java.time.LocalDate.now());
    request.setEndDate(java.time.LocalDate.now().plusDays(2));
    request.setName("certificato");
    return request;
  }

  private ServiceRequest service(Person person) {
    ServiceRequest request = new ServiceRequest();
    started(request, person, InformationType.SERVICE_INFORMATION);
    request.setDay(java.time.LocalDate.now());
    request.setBeginAt(LocalTime.of(10, 0));
    request.setFinishTo(LocalTime.of(12, 0));
    request.setReason("riunione");
    request.setOfficeHeadApprovalRequired(true);
    request.setManagerApprovalRequired(false);
    request.save();
    return request;
  }

  private void started(InformationRequest request, Person person, InformationType type) {
    request.setPerson(person);
    request.setInformationType(type);
    request.setStartAt(LocalDateTime.now());
    request.setFlowStarted(true);
    request.setFlowEnded(false);
  }
}
