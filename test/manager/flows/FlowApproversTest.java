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

package manager.flows;

import com.google.common.base.Optional;
import java.time.LocalDate;
import models.Office;
import models.Person;
import models.PersonReperibility;
import models.PersonReperibilityType;
import models.Role;
import models.User;
import models.UsersRolesOffices;
import models.flows.AbsenceRequest;
import models.flows.Affiliation;
import models.flows.CompetenceRequest;
import models.flows.Group;
import models.flows.enumerate.CompetenceRequestType;
import models.flows.enumerate.InformationRequestEventType;
import models.informationrequests.IllnessRequest;
import models.informationrequests.ServiceRequest;
import org.junit.Before;
import org.junit.Test;
import play.test.UnitTest;

/**
 * Verifica che chi approva o respinge una richiesta abbia il ruolo sulla sede o sul gruppo
 * della persona che l'ha effettuata.
 */
public class FlowApproversTest extends UnitTest {

  private AbsenceRequestManager absenceRequestManager;
  private CompetenceRequestManager competenceRequestManager;
  private InformationRequestManager informationRequestManager;

  private Office officeA;
  private Office officeB;
  private Person requester;

  /**
   * Crea i manager senza dipendenze e una persona della sede A.
   */
  @Before
  public void setUp() {
    absenceRequestManager = new AbsenceRequestManager(null, null, null, null, null, null, null,
        null, null, null, null, null, null, null);
    competenceRequestManager = new CompetenceRequestManager(null, null, null, null, null, null,
        null, null, null, null, null, null, null, null);
    informationRequestManager = new InformationRequestManager(null, null, null, null, null);
    officeA = new Office();
    officeB = new Office();
    requester = new Person();
    assignOffice(requester, officeA);
  }

  /**
   * Afferenza della persona alla sede, in corso alla data odierna.
   */
  private void assignOffice(Person person, Office office) {
    person.changeOffice(office, org.joda.time.LocalDate.now().minusYears(1));
  }

  private User userWithRole(Office office, String roleName) {
    User user = new User();
    Person person = new Person();
    assignOffice(person, office);
    user.assignPerson(person);
    addRole(user, office, roleName);
    return user;
  }

  private void addRole(User user, Office office, String roleName) {
    Role role = new Role();
    role.setName(roleName);
    UsersRolesOffices uro = new UsersRolesOffices();
    uro.setUser(user);
    uro.setOffice(office);
    uro.setRole(role);
    user.getUsersRolesOffices().add(uro);
  }

  private void addToGroupOf(User manager, Person person, LocalDate endDate) {
    Group group = new Group();
    group.setManager(manager.getPerson());
    Affiliation affiliation = new Affiliation();
    affiliation.setGroup(group);
    affiliation.setPerson(person);
    affiliation.setBeginDate(LocalDate.now().minusYears(1));
    affiliation.setEndDate(endDate);
    group.getAffiliations().add(affiliation);
    manager.getPerson().getGroupsPeople().add(group);
  }

  private AbsenceRequest absenceRequest() {
    AbsenceRequest request = new AbsenceRequest();
    request.setPerson(requester);
    return request;
  }

  @Test
  public void rolesAreCheckedOnTheRequesterOffice() {
    User sameOffice = userWithRole(officeA, Role.SEAT_SUPERVISOR);
    User otherOffice = userWithRole(officeB, Role.SEAT_SUPERVISOR);

    assertTrue(sameOffice.hasRolesOnOffice(officeA, Role.SEAT_SUPERVISOR));
    assertFalse(otherOffice.hasRolesOnOffice(officeA, Role.SEAT_SUPERVISOR));
    assertFalse(sameOffice.hasRolesOnOffice(officeA, Role.PERSONNEL_ADMIN));
    assertFalse(sameOffice.hasRolesOnOffice(null, Role.SEAT_SUPERVISOR));
  }

  @Test
  public void groupManagerOnlyForCurrentMembersOfOwnGroups() {
    User manager = userWithRole(officeA, Role.GROUP_MANAGER);
    Person member = new Person();
    Person formerMember = new Person();
    addToGroupOf(manager, member, null);
    addToGroupOf(manager, formerMember, LocalDate.now().minusDays(1));

    assertTrue(manager.isGroupManagerOf(member));
    assertFalse(manager.isGroupManagerOf(formerMember));
    assertFalse(manager.isGroupManagerOf(requester));
    assertFalse(manager.isGroupManagerOf(null));

    User employee = userWithRole(officeA, Role.EMPLOYEE);
    addToGroupOf(employee, member, null);
    assertFalse("serve anche il ruolo di responsabile di gruppo",
        employee.isGroupManagerOf(member));
  }

  @Test
  public void absenceRequestApprovers() {
    AbsenceRequest request = absenceRequest();

    assertTrue(absenceRequestManager.isApprover(request,
        userWithRole(officeA, Role.SEAT_SUPERVISOR)));
    assertTrue(absenceRequestManager.isApprover(request,
        userWithRole(officeA, Role.PERSONNEL_ADMIN)));
    assertFalse(absenceRequestManager.isApprover(request,
        userWithRole(officeB, Role.SEAT_SUPERVISOR)));
    assertFalse(absenceRequestManager.isApprover(request,
        userWithRole(officeB, Role.PERSONNEL_ADMIN)));
    assertFalse(absenceRequestManager.isApprover(request,
        userWithRole(officeA, Role.GROUP_MANAGER)));
    assertFalse(absenceRequestManager.isApprover(request,
        userWithRole(officeA, Role.EMPLOYEE)));

    User manager = userWithRole(officeB, Role.GROUP_MANAGER);
    addToGroupOf(manager, requester, null);
    assertTrue(absenceRequestManager.isApprover(request, manager));
  }

  @Test
  public void seatSupervisorOfAnotherOfficeCannotApproveAbsences() {
    AbsenceRequest request = absenceRequest();
    request.setOfficeHeadApprovalRequired(true);

    assertFalse(absenceRequestManager.approval(request,
        userWithRole(officeB, Role.SEAT_SUPERVISOR)));
    assertFalse(absenceRequestManager.approval(request,
        userWithRole(officeB, Role.PERSONNEL_ADMIN)));
    assertNull(request.getOfficeHeadApproved());
  }

  @Test
  public void informationRequestApprovers() {
    IllnessRequest request = new IllnessRequest();
    request.setPerson(requester);
    request.setOfficeHeadApprovalRequired(true);
    request.setAdministrativeApprovalRequired(true);

    assertTrue(informationRequestManager.isApprover(request,
        userWithRole(officeA, Role.SEAT_SUPERVISOR)));
    assertTrue(informationRequestManager.isApprover(request,
        userWithRole(officeA, Role.PERSONNEL_ADMIN)));
    assertFalse(informationRequestManager.isApprover(request,
        userWithRole(officeB, Role.SEAT_SUPERVISOR)));
    assertFalse(informationRequestManager.isApprover(request,
        userWithRole(officeB, Role.PERSONNEL_ADMIN)));

    assertFalse(informationRequestManager.approval(Optional.absent(),
        Optional.of(request), Optional.absent(),
        Optional.absent(), userWithRole(officeB, Role.SEAT_SUPERVISOR)));
    assertNull(request.getOfficeHeadApproved());
  }

  private ServiceRequest startedServiceRequest() {
    ServiceRequest request = new ServiceRequest();
    request.setPerson(requester);
    request.setOfficeHeadApprovalRequired(true);
    request.setManagerApprovalRequired(true);
    request.setFlowStarted(true);
    return request;
  }

  @Test
  public void groupManagerCanRefuseAServiceRequest() {
    ServiceRequest request = startedServiceRequest();
    User manager = userWithRole(officeB, Role.GROUP_MANAGER);
    addToGroupOf(manager, requester, null);

    assertEquals(Optional.of(InformationRequestEventType.MANAGER_REFUSAL),
        informationRequestManager.refusalFor(request, manager));
    assertEquals(Optional.of(InformationRequestEventType.OFFICE_HEAD_REFUSAL),
        informationRequestManager.refusalFor(request,
            userWithRole(officeA, Role.SEAT_SUPERVISOR)));
    assertFalse(informationRequestManager.refusalFor(request,
        userWithRole(officeB, Role.SEAT_SUPERVISOR)).isPresent());

    request.setManagerApproved(java.time.LocalDateTime.now());
    assertFalse("il responsabile di gruppo ha già approvato",
        informationRequestManager.refusalFor(request, manager).isPresent());
  }

  @Test
  public void groupManagerCannotRefuseWhenHisApprovalIsNotRequired() {
    User manager = userWithRole(officeB, Role.GROUP_MANAGER);
    addToGroupOf(manager, requester, null);

    IllnessRequest illness = new IllnessRequest();
    illness.setPerson(requester);
    illness.setFlowStarted(true);
    assertFalse("la malattia non prevede l'approvazione del responsabile di gruppo",
        informationRequestManager.refusalFor(illness, manager).isPresent());

    ServiceRequest service = startedServiceRequest();
    service.setManagerApprovalRequired(false);
    assertFalse(informationRequestManager.refusalFor(service, manager).isPresent());
    assertEquals(Optional.of(InformationRequestEventType.OFFICE_HEAD_REFUSAL),
        informationRequestManager.refusalFor(service,
            userWithRole(officeA, Role.SEAT_SUPERVISOR)));
  }

  @Test
  public void onlyStartedAndOpenFlowsCanBeRefused() {
    User manager = userWithRole(officeB, Role.GROUP_MANAGER);
    addToGroupOf(manager, requester, null);
    User seatSupervisor = userWithRole(officeA, Role.SEAT_SUPERVISOR);

    ServiceRequest notStarted = startedServiceRequest();
    notStarted.setFlowStarted(false);
    assertFalse(informationRequestManager.refusalFor(notStarted, manager).isPresent());
    assertFalse(informationRequestManager.refusalFor(notStarted, seatSupervisor).isPresent());

    // stato lasciato da un rifiuto: approvazioni azzerate, flusso non avviato e concluso
    ServiceRequest refused = startedServiceRequest();
    refused.setFlowStarted(false);
    refused.setFlowEnded(true);
    assertFalse(informationRequestManager.refusalFor(refused, manager).isPresent());
    assertFalse(informationRequestManager.refusalFor(refused, seatSupervisor).isPresent());

    ServiceRequest ended = startedServiceRequest();
    ended.setFlowEnded(true);
    assertFalse(informationRequestManager.refusalFor(ended, manager).isPresent());
  }

  @Test
  public void onlyTheTeamMateApprovesAReperibilityChange() {
    CompetenceRequest request = new CompetenceRequest();
    request.setType(CompetenceRequestType.CHANGE_REPERIBILITY_REQUEST);
    request.setPerson(requester);
    request.setTeamMate(new Person());
    request.setEmployeeApprovalRequired(true);
    request.setManagerApprovalRequired(false);
    request.setOfficeHeadApprovalRequired(false);

    assertFalse(competenceRequestManager.approval(request,
        userWithRole(officeA, Role.EMPLOYEE)));
    assertNull(request.getEmployeeApproved());
  }

  @Test
  public void seatSupervisorOfAnotherOfficeCannotApproveCompetences() {
    CompetenceRequest request = new CompetenceRequest();
    request.setType(CompetenceRequestType.OVERTIME_REQUEST);
    request.setPerson(requester);
    request.setEmployeeApprovalRequired(false);
    request.setManagerApprovalRequired(false);
    request.setOfficeHeadApprovalRequired(true);

    assertFalse(competenceRequestManager.approval(request,
        userWithRole(officeB, Role.SEAT_SUPERVISOR)));
    assertFalse("il ramo del responsabile di sede richiede il ruolo",
        competenceRequestManager.approval(request, userWithRole(officeA, Role.EMPLOYEE)));
    assertNull(request.getOfficeHeadApproved());
  }

  private CompetenceRequest overtimeRequestToApproveByManager() {
    CompetenceRequest request = new CompetenceRequest();
    request.setType(CompetenceRequestType.OVERTIME_REQUEST);
    request.setPerson(requester);
    request.setEmployeeApprovalRequired(false);
    request.setManagerApprovalRequired(true);
    request.setOfficeHeadApprovalRequired(true);
    return request;
  }

  private User reperibilitySupervisorOf(Person person) {
    User supervisor = userWithRole(officeA, Role.EMPLOYEE);
    PersonReperibilityType reperibilityType = new PersonReperibilityType();
    reperibilityType.setSupervisor(supervisor.getPerson());
    PersonReperibility reperibility = new PersonReperibility();
    reperibility.setPerson(person);
    reperibility.setPersonReperibilityType(reperibilityType);
    person.getReperibility().add(reperibility);
    return supervisor;
  }

  @Test
  public void overtimeApprovers() {
    CompetenceRequest request = overtimeRequestToApproveByManager();
    User manager = userWithRole(officeA, Role.GROUP_MANAGER);
    addToGroupOf(manager, requester, null);

    assertTrue(competenceRequestManager.isApprover(request, manager));
    assertTrue(competenceRequestManager.isApprover(request,
        userWithRole(officeA, Role.SEAT_SUPERVISOR)));
    assertFalse(competenceRequestManager.isApprover(request,
        userWithRole(officeB, Role.SEAT_SUPERVISOR)));
    assertFalse(competenceRequestManager.isApprover(request,
        userWithRole(officeA, Role.GROUP_MANAGER)));
  }

  @Test
  public void reperibilitySupervisorDoesNotApproveOvertime() {
    CompetenceRequest overtime = overtimeRequestToApproveByManager();
    User supervisor = reperibilitySupervisorOf(requester);

    assertFalse(competenceRequestManager.isApprover(overtime, supervisor));
    assertFalse(competenceRequestManager.approval(overtime, supervisor));
    assertNull(overtime.getManagerApproved());

    CompetenceRequest change = new CompetenceRequest();
    change.setType(CompetenceRequestType.CHANGE_REPERIBILITY_REQUEST);
    change.setPerson(requester);
    change.setEmployeeApprovalRequired(false);
    change.setManagerApprovalRequired(true);
    change.setOfficeHeadApprovalRequired(false);
    assertTrue(competenceRequestManager.isApprover(change, supervisor));
  }

  @Test
  public void onlyApproversDisapproveCompetences() {
    CompetenceRequest overtime = overtimeRequestToApproveByManager();

    assertFalse(competenceRequestManager.disapproval(overtime,
        reperibilitySupervisorOf(requester), "motivo"));
    assertFalse(competenceRequestManager.disapproval(overtime,
        userWithRole(officeB, Role.SEAT_SUPERVISOR), "motivo"));
    assertFalse(competenceRequestManager.disapproval(overtime,
        userWithRole(officeA, Role.GROUP_MANAGER), "motivo"));
    assertFalse(overtime.isFlowEnded());
  }
}
