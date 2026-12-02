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
import models.Office;
import models.Person;
import models.Role;
import models.User;
import models.UsersRolesOffices;
import models.base.InformationRequest;
import models.enumerate.InformationType;
import models.informationrequests.IllnessRequest;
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
