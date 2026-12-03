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
import dao.NotificationDao.NotificationFilter;
import db.h2support.H2Examples;
import models.Notification;
import models.User;
import models.enumerate.NotificationSubject;
import org.joda.time.LocalDate;
import org.junit.Test;
import play.db.jpa.JPA;
import play.test.UnitTest;

/**
 * Archiviazione massiva delle notifiche (issue #793): un solo UPDATE che rispetta gli stessi
 * filtri della lista.
 */
@StaticInject
public class NotificationDaoTest extends UnitTest {

  private static final LocalDate BEGIN_2026 = new LocalDate(2026, 1, 1);

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static NotificationDao notificationDao;

  /**
   * Con il filtro sul testo segna come lette solo le notifiche non lette dell'operatore che lo
   * contengono (senza distinguere maiuscole e minuscole), aggiornando versione e updatedAt.
   */
  @Test
  public void markAllReadHonoursRecipientAndMessageFilter() {
    User user = h2Examples.activeNormalEmployee(BEGIN_2026).getUser();
    User other = h2Examples.activeNormalEmployee(BEGIN_2026).getUser();

    Notification matching = notification(user, "Richiesta di FERIE approvata");
    Notification notMatching = notification(user, "Timbratura modificata");
    Notification alreadyRead = notification(user, "Altra richiesta di ferie");
    alreadyRead.setRead(true);
    alreadyRead.save();
    Notification otherUser = notification(other, "Richiesta di ferie approvata");
    final int matchingVersion = matching.version;
    final int alreadyReadVersion = alreadyRead.version;

    long updated = notificationDao.markAllRead(user, Optional.of("ferie"),
        Optional.of(NotificationFilter.TO_READ));

    assertEquals(1L, updated);
    JPA.em().clear();
    Notification reloaded = Notification.findById(matching.id);
    assertTrue(reloaded.isRead());
    assertEquals(matchingVersion + 1, reloaded.version.intValue());
    assertNotNull(reloaded.updatedAt);
    assertFalse(((Notification) Notification.findById(notMatching.id)).isRead());
    assertFalse(((Notification) Notification.findById(otherUser.id)).isRead());
    assertEquals(alreadyReadVersion,
        ((Notification) Notification.findById(alreadyRead.id)).version.intValue());
  }

  /**
   * Senza filtri segna come lette tutte le notifiche non lette dell'operatore; con il filtro
   * ARCHIVED non c'è nulla da segnare.
   */
  @Test
  public void markAllReadWithoutMessageFilter() {
    User user = h2Examples.activeNormalEmployee(BEGIN_2026).getUser();
    notification(user, "Prima");
    notification(user, "Seconda");

    assertEquals(0L, notificationDao.markAllRead(user, Optional.absent(),
        Optional.of(NotificationFilter.ARCHIVED)));
    assertEquals(2L, notificationDao.markAllRead(user, Optional.absent(), Optional.absent()));
    assertEquals(0L, notificationDao.listFor(user, Optional.absent(),
        Optional.of(NotificationFilter.TO_READ), Optional.absent()).list().size());
  }

  private Notification notification(User recipient, String message) {
    return Notification.builder().destination(recipient).message(message)
        .subject(NotificationSubject.SYSTEM).create();
  }
}
