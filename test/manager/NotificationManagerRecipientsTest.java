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
import java.util.UUID;
import javax.inject.Inject;
import models.Office;
import models.Person;
import models.Role;
import models.User;
import models.UsersRolesOffices;
import models.flows.AbsenceRequest;
import models.flows.enumerate.AbsenceRequestType;
import org.joda.time.LocalDate;
import org.joda.time.LocalDateTime;
import org.junit.Before;
import org.junit.Test;
import play.db.jpa.JPA;
import play.libs.Mail;
import play.test.UnitTest;

/**
 * Le email di approvazione dei flussi non vanno inviate agli utenti della sede senza persona
 * associata (es. utenti di servizio) o senza indirizzo email, e la loro presenza non deve far
 * fallire il salvataggio della richiesta (issue #795).
 */
@StaticInject
public class NotificationManagerRecipientsTest extends UnitTest {

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static NotificationManager notificationManager;

  private Person requester;
  private Office office;

  /**
   * Un dipendente della sede.
   */
  @Before
  public void employee() {
    requester = h2Examples.activeNormalEmployee(new LocalDate(2026, 1, 1));
    office = requester.getOffice();
  }

  private void addRole(User user, String roleName) {
    UsersRolesOffices uro = new UsersRolesOffices();
    uro.setUser(user);
    uro.setOffice(office);
    uro.setRole(Role.find("byName", roleName).first());
    uro.save();
  }

  private User userWithoutPerson(String roleName) {
    User user = new User();
    user.setUsername("servizio" + UUID.randomUUID());
    user.save();
    addRole(user, roleName);
    return user;
  }

  private User supervisor() {
    User user = h2Examples.userWithOfficeRole(office, Role.SEAT_SUPERVISOR);
    // la persona è assegnata dal lato Person: va ricaricata sull'utente
    JPA.em().flush();
    user.refresh();
    return user;
  }

  private User supervisorWithEmail(String email) {
    User user = supervisor();
    user.getPerson().setEmail(email);
    user.getPerson().save();
    return user;
  }

  private AbsenceRequest requestToOfficeHead() {
    // i ruoli appena creati devono comparire tra quelli della sede
    JPA.em().flush();
    office.refresh();
    AbsenceRequest request = new AbsenceRequest();
    request.setPerson(requester);
    request.setType(AbsenceRequestType.VACATION_REQUEST);
    request.setStartAt(new LocalDateTime(2026, 12, 21, 0, 0));
    request.setEndTo(new LocalDateTime(2026, 12, 21, 0, 0));
    request.setManagerApprovalRequired(false);
    request.setAdministrativeApprovalRequired(false);
    request.setOfficeHeadApprovalRequired(true);
    return request;
  }

  @Test
  public void usersWithoutPersonAreSkipped() {
    // il ruolo di responsabile di sede non è tra i dati iniziali: lo crea userWithOfficeRole
    final String email = "responsabile" + UUID.randomUUID() + "@example.org";
    supervisorWithEmail(email);
    userWithoutPerson(Role.SEAT_SUPERVISOR);

    notificationManager.sendEmailAbsenceRequest(requestToOfficeHead());

    assertNotNull("il responsabile con email riceve comunque la richiesta",
        Mail.Mock.getLastMessageReceivedBy(email));
  }

  @Test
  public void personsWithoutEmailAreSkipped() {
    User supervisor = supervisor();
    supervisor.getPerson().setEmail(null);
    supervisor.getPerson().save();
    final String email = "responsabile" + UUID.randomUUID() + "@example.org";
    supervisorWithEmail(email);

    notificationManager.sendEmailAbsenceRequest(requestToOfficeHead());

    assertNotNull(Mail.Mock.getLastMessageReceivedBy(email));
  }
}
