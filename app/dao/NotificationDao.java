/*
 * Copyright (C) 2024  Consiglio Nazionale delle Ricerche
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


import javax.inject.Inject;

import org.joda.time.LocalDateTime;

import com.google.common.base.Optional;
import com.querydsl.core.BooleanBuilder;
import com.querydsl.jpa.JPQLQuery;
import com.querydsl.jpa.JPQLQueryFactory;

import helpers.jpa.ModelQuery;
import models.Notification;
import models.User;
import models.enumerate.NotificationSubject;
import models.query.QNotification;

/**
 * Notification DAO.
 *
 * @author Marco Andreini
 */
public class NotificationDao {

  /**
   * Possibili fitri sulle Notifiche.
   */
  public enum NotificationFilter {
    ALL, TO_READ, ARCHIVED
  }

  private final JPQLQueryFactory queryFactory;

  @Inject
  NotificationDao(JPQLQueryFactory queryFactory) {
    this.queryFactory = queryFactory;
  }

  private JPQLQuery<Notification> notifications(User operator, Optional<String> message,
      Optional<NotificationFilter> filter, Optional<NotificationSubject> subject) {

    final QNotification qn = QNotification.notification;
    return queryFactory.selectFrom(qn)
        .where(condition(operator, message, filter, subject))
        .orderBy(qn.createdAt.desc());
  }

  /**
   * Condizioni comuni alla lista delle notifiche e alla loro archiviazione massiva.
   */
  private BooleanBuilder condition(User operator, Optional<String> message,
      Optional<NotificationFilter> filter, Optional<NotificationSubject> subject) {

    final QNotification qn = QNotification.notification;
    final BooleanBuilder condition = new BooleanBuilder().and(qn.recipient.eq(operator));
    if (filter.isPresent()) {
      if (filter.get() == NotificationFilter.ARCHIVED) {
        condition.and(qn.read.eq(true));
      } 
      if (filter.get() == NotificationFilter.TO_READ) {
        condition.and(qn.read.eq(false));
      } 
    }
    if (message.isPresent()) {
      condition.and(qn.message.toLowerCase().contains(message.get().toLowerCase()));
    }
    if (subject.isPresent()) {
      if (subject.get() == NotificationSubject.ABSENCE_REQUEST) {
        condition.and(qn.subject.eq(NotificationSubject.ABSENCE_REQUEST));
      }
    }
    return condition;
  }

  /**
   * Extract SimpleResults containing the Notification list whose recipient is the given operator,
   * filtered by archived or not.
   *
   * @param operator operator which is the the notification recipient
   * @param message text filter
   * @param filter specify if it returns ALL, TO_READ, ARCHIVED Notification
   * @return SimpleResults object containing the Notification list
   */
  public ModelQuery.SimpleResults<Notification> listFor(User operator, Optional<String> message, 
      Optional<NotificationFilter> filter, Optional<NotificationSubject> subject) {
    final QNotification qn = QNotification.notification;
    return ModelQuery.wrap(notifications(operator, message, filter, subject), qn);
  }

  /**
   * Segna come lette, con un solo UPDATE, le notifiche non lette dell'operatore che
   * corrispondono agli stessi filtri della lista (issue #793). Aggiorna anche updatedAt e la
   * versione, come farebbe il salvataggio delle singole entità.
   * Le notifiche già caricate nella sessione non vengono aggiornate: chi le usa dopo la chiamata
   * nella stessa transazione deve ricaricarle.
   *
   * @param operator destinatario delle notifiche
   * @param message filtro sul testo
   * @param filter filtro ALL, TO_READ, ARCHIVED (con ARCHIVED non aggiorna nulla)
   * @return il numero di notifiche segnate come lette
   */
  public long markAllRead(User operator, Optional<String> message,
      Optional<NotificationFilter> filter) {
    final QNotification qn = QNotification.notification;
    return queryFactory.update(qn)
        .set(qn.read, true)
        .set(qn.updatedAt, LocalDateTime.now())
        .set(qn.version, qn.version.add(1))
        .where(condition(operator, message, filter, Optional.absent()), qn.read.eq(false))
        .execute();
  }

}