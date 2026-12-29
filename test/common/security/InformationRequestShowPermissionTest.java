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

package common.security;

import com.google.common.base.Optional;
import java.time.LocalDateTime;
import java.util.HashMap;
import models.Office;
import models.Person;
import models.Role;
import models.User;
import models.UsersRolesOffices;
import models.base.InformationRequest;
import models.enumerate.InformationType;
import models.flows.enumerate.InformationRequestEventType;
import models.informationrequests.InformationRequestEvent;
import models.informationrequests.ServiceRequest;
import org.junit.Test;
import play.test.UnitTest;

/**
 * Il responsabile di gruppo può aprire il dettaglio dei flussi informativi terminati che ha
 * approvato o respinto, e solo di quelli.
 */
public class InformationRequestShowPermissionTest extends UnitTest {

  private static final String SHOW = "InformationRequests.show";

  private long id = 910000L;

  private User user(String roleName) {
    User user = new User();
    user.id = id++;
    user.setUsername("show-" + user.id);
    Person person = new Person();
    person.id = id++;
    person.assignUser(user);
    user.assignPerson(person);
    Office office = new Office();
    office.id = id++;
    person.changeOffice(office, org.joda.time.LocalDate.now().minusYears(1));
    Role role = new Role();
    role.id = id++;
    role.setName(roleName);
    UsersRolesOffices uro = new UsersRolesOffices();
    uro.id = id++;
    uro.setUser(user);
    uro.setRole(role);
    uro.setOffice(office);
    user.getUsersRolesOffices().add(uro);
    return user;
  }

  /** Richiesta di uscita di servizio di un'altra sede, con flusso terminato. */
  private ServiceRequest closedRequest() {
    ServiceRequest request = new ServiceRequest();
    request.id = id++;
    Person requester = new Person();
    requester.id = id++;
    Office office = new Office();
    office.id = id++;
    requester.changeOffice(office, org.joda.time.LocalDate.now().minusYears(1));
    request.setPerson(requester);
    request.setInformationType(InformationType.SERVICE_INFORMATION);
    request.setManagerApprovalRequired(true);
    request.setManagerApproved(LocalDateTime.now());
    request.setFlowStarted(true);
    request.setFlowEnded(true);
    return request;
  }

  private void event(InformationRequest request, User owner,
      InformationRequestEventType eventType) {
    request.getEvents().add(InformationRequestEvent.builder().informationRequest(request)
        .owner(owner).eventType(eventType).build());
  }

  private static boolean canShow(User user, InformationRequest request) {
    SecurityRules rules = new SecurityRules(() -> Optional.of(user), () -> SHOW,
        () -> SecureRulesPlugin.knowledgeBase, HashMap::new);
    return rules.check(SHOW, request);
  }

  @Test
  public void groupManagerShowsRequestsHeApprovedOrRefused() {
    User manager = user(Role.GROUP_MANAGER);
    ServiceRequest approved = closedRequest();
    event(approved, manager, InformationRequestEventType.MANAGER_ACKNOWLEDGMENT);
    ServiceRequest refused = closedRequest();
    refused.setManagerApproved(null);
    event(refused, manager, InformationRequestEventType.MANAGER_REFUSAL);

    assertTrue(canShow(manager, approved));
    assertTrue(canShow(manager, refused));
  }

  @Test
  public void groupManagerDoesNotShowOpenRequestsHeApproved() {
    User manager = user(Role.GROUP_MANAGER);
    ServiceRequest request = closedRequest();
    // approvato dal responsabile di gruppo, in attesa del responsabile di sede
    request.setFlowEnded(false);
    request.setOfficeHeadApprovalRequired(true);
    event(request, manager, InformationRequestEventType.MANAGER_ACKNOWLEDGMENT);

    assertFalse(canShow(manager, request));
  }

  @Test
  public void groupManagerDoesNotShowRequestsHandledByOthers() {
    User manager = user(Role.GROUP_MANAGER);
    User other = user(Role.GROUP_MANAGER);
    ServiceRequest request = closedRequest();
    event(request, other, InformationRequestEventType.MANAGER_ACKNOWLEDGMENT);
    // un evento diverso dall'approvazione o dal rifiuto non basta
    event(request, manager, InformationRequestEventType.STARTING_APPROVAL_FLOW);

    assertFalse(canShow(manager, request));
  }

  @Test
  public void groupManagerRoleIsRequired() {
    User employee = user(Role.EMPLOYEE);
    ServiceRequest request = closedRequest();
    event(request, employee, InformationRequestEventType.MANAGER_ACKNOWLEDGMENT);

    assertFalse(canShow(employee, request));
  }

  @Test
  public void otherActionsAreNotGranted() {
    User manager = user(Role.GROUP_MANAGER);
    ServiceRequest request = closedRequest();
    event(request, manager, InformationRequestEventType.MANAGER_ACKNOWLEDGMENT);
    SecurityRules rules = new SecurityRules(() -> Optional.of(manager),
        () -> "InformationRequests.approval", () -> SecureRulesPlugin.knowledgeBase,
        HashMap::new);

    assertFalse(rules.check("InformationRequests.approval", request));
    assertFalse(rules.check("InformationRequests.disapproval", request));
  }
}
