/*
 * Copyright (C) 2021  Consiglio Nazionale delle Ricerche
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
import com.google.common.base.Preconditions;
import com.google.common.base.Splitter;
import com.google.common.base.Strings;
import com.google.common.collect.Lists;
import com.google.inject.Provider;
import common.security.PasswordHasher;
import com.querydsl.core.BooleanBuilder;
import com.querydsl.jpa.JPQLQueryFactory;
import dao.filter.PersonOfficeFilter;
import helpers.jpa.ModelQuery;
import helpers.jpa.ModelQuery.SimpleResults;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import javax.inject.Inject;
import javax.persistence.EntityManager;
import javax.persistence.FlushModeType;
import lombok.val;
import manager.configurations.EpasParam;
import models.Office;
import models.Role;
import models.User;
import models.enumerate.AccountRole;
import models.enumerate.StampTypes;
import models.enumerate.TeleworkStampTypes;
import models.query.QBadgeReader;
import models.query.QPerson;
import models.query.QUser;
import org.joda.time.LocalDate;

/**
 * DAO per gli User.
 *
 * @author Cristian Lucchesi
 */
public class UserDao extends DaoBase {

  @Inject
  UserDao(JPQLQueryFactory queryFactory, Provider<EntityManager> emp) {
    super(queryFactory, emp);
  }

  public static final Splitter TOKEN_SPLITTER = Splitter.on(' ').trimResults().omitEmptyStrings();

  /**
   * L'user identificato dall'id passato come parametro.
   */
  public User byId(Long id) {
    final QUser user = QUser.user;
    return getQueryFactory().selectFrom(user).where(user.id.eq(id)).fetchOne();
  }

  /**
   * La sede proprietaria dell'utente com'è salvata nel database, anche se l'entità è stata
   * modificata dal binding dei parametri della richiesta.
   *
   * @param user l'utente (già salvato)
   * @return la sede proprietaria salvata, se presente
   */
  public Optional<Office> persistedOwner(User user) {
    // getId() funziona anche sui proxy Hibernate (es. badgeReader.getUser())
    final Long userId = user.getId();
    Preconditions.checkState(userId != null);
    List<Long> ids = getEntityManager()
        .createQuery("select o.id from User u join u.owner o where u.id = :id", Long.class)
        .setParameter("id", userId)
        .setFlushMode(FlushModeType.COMMIT)
        .getResultList();
    return ids.isEmpty() ? Optional.absent()
        : Optional.of(getEntityManager().find(Office.class, ids.get(0)));
  }

  /**
   * Salva la password dell'utente con l'hash attuale ({@link User#updatePassword(String)})
   * tramite un update mirato, che non incrementa la versione dell'utente: più login
   * contemporanei dello stesso utente (es. client in Basic Auth) non vanno in conflitto.
   *
   * @param user l'utente, che viene ricaricato dopo l'aggiornamento
   * @param plainPassword la password in chiaro appena verificata
   */
  public void rehashPassword(User user, String plainPassword) {
    final QUser qUser = QUser.user;
    final String md5 = User.keepMd5Password() ? User.cryptPasswordMd5(plainPassword) : null;
    getQueryFactory().update(qUser)
        .set(qUser.passwordHash, PasswordHasher.hash(plainPassword))
        .set(qUser.password, md5)
        .setNull(qUser.passwordSha512)
        .where(qUser.id.eq(user.id))
        .execute();
    getEntityManager().refresh(user);
  }

  /**
   * L'utente cui il token appartiene.
   *
   * @param recoveryToken la stringa con il token per ricreare la password
   * @return l'user corrispondente al recoveryToken inviato per il recovery della password.
   */
  public User getUserByRecoveryToken(String recoveryToken) {
    final QUser user = QUser.user;
    return getQueryFactory().selectFrom(user)
        .where(user.recoveryToken.eq(recoveryToken)).fetchOne();
  }

  /**
   * L'user corrispondente all'username e alla password (opzionale) passati.
   *
   * @param username l'username dell'utente
   * @param password la password dell'utente
   * @return l'user corrispondente a username e password passati come parametro.
   */
  public User getUserByUsernameAndPassword(String username, String password) {

    final QUser user = QUser.user;

    final BooleanBuilder condition = new BooleanBuilder()
        // Solo gli utenti attivi
        .and(user.disabled.isFalse())
        // Username obbligatorio
        .and(user.username.eq(username));

    // La password è obbligatoria per questo metodo.
    if (Strings.isNullOrEmpty(password)) {
      return null;
    }

    final User found = getQueryFactory().selectFrom(user).where(condition).fetchOne();
    if (found == null) {
      // stesso costo della verifica di una password, per non rivelare se l'utente esiste
      PasswordHasher.dummyCheck(password);
      return null;
    }
    return found.checkPassword(password) ? found : null;
  }

  public User byUsername(String username) {

    final QUser user = QUser.user;

    return getQueryFactory().selectFrom(user)
        .where(
            user.disabled.isFalse()
                .and(user.username.eq(username))
        )
        .fetchOne();
}

  /**
   * Tutti gli username già presenti che contengono il pattern all'interno del proprio username.
   *
   * @param pattern pattern
   * @return list
   */
  public List<String> containsUsername(String pattern) {
    Preconditions.checkState(!Strings.isNullOrEmpty(pattern));
    final QUser user = QUser.user;

    return getQueryFactory().select(user.username).from(user)
        .where(user.username.contains(pattern)).fetch();
  }

  /**
   * La lista degli utenti per sede.
   *
   * @param name Filtro sul nome
   * @param offices Gli uffici che hanno qualche tipo di relazione con gli user restituiti
   * @param onlyEnable filtra solo sugli utenti abilitati
   * @return una lista di utenti.
   */
  public SimpleResults<User> listUsersByOffice(Optional<String> name, Set<Office> offices,
      boolean onlyEnable) {

    final QUser user = QUser.user;
    final QPerson person = QPerson.person;
    final QBadgeReader badgeReader = QBadgeReader.badgeReader;

    BooleanBuilder condition = new BooleanBuilder()
        // La persona associata all'utente fa parte di uno degli uffici specificati
        .andAnyOf(person.id.in(
            PersonOfficeFilter.personIdsInOffices(offices)),
            // oppure il proprietario dell'utente è tra gli uffici specificati
            user.owner.in(offices));
    // Filtro nome
    if (name.isPresent()) {
      condition.and(matchUserName(user, name.get()));
    }

    // Abilitato / Disabilitato
    if (onlyEnable) {
      condition.and(user.disabled.isFalse());
    }

    return ModelQuery.wrap(getQueryFactory().selectFrom(user).leftJoin(user.person, person)
        .leftJoin(user.badgeReaders, badgeReader)
        .where(condition).orderBy(user.username.asc()), user);
  }

  /**
   * la lista degli utenti "orfani".
   *
   * @param name (opzionale) l'eventuale nome su cui fare la restrizione di ricerca
   * @return La lista degli utenti senza legami con una sede.
   */
  public SimpleResults<User> noOwnerUsers(Optional<String> name) {

    final QUser user = QUser.user;
    final QPerson person = QPerson.person;
    final QBadgeReader badgeReader = QBadgeReader.badgeReader;

    final BooleanBuilder condition = new BooleanBuilder()
        .and(person.isNull().and(badgeReader.isNull()).and(user.owner.isNull()))
        .or(user.roles.any().isNotNull());

    // Filtro nome
    if (name.isPresent()) {
      condition.and(matchUserName(user, name.get()));
    }

    return ModelQuery.wrap(getQueryFactory().selectFrom(user)
        .leftJoin(user.person, person)
        .leftJoin(user.badgeReaders, badgeReader)
        .where(condition)
        .orderBy(user.username.asc()), user);
  }


  private BooleanBuilder matchUserName(QUser user, String name) {
    final BooleanBuilder nameCondition = new BooleanBuilder();
    for (String token : TOKEN_SPLITTER.split(name)) {
      nameCondition.and(user.username.containsIgnoreCase(token));
    }
    return nameCondition.or(user.username.startsWithIgnoreCase(name));
  }

  /**
   * Ritorna true se l'user è di sistema oppure è amministatore: responsabile, personale, tecnico.
   *
   * @param user user
   * @return esito
   */
  public boolean hasAdminRoles(User user) {
    Preconditions.checkNotNull(user);

    return user.isSystemUser()
        || user.hasRoles(Role.SEAT_SUPERVISOR, Role.PERSONNEL_ADMIN,
            Role.PERSONNEL_ADMIN_MINI, Role.TECHNICAL_ADMIN);
  }

  /**
   * Gli stamp types utilizzabili dall'user. In particolare gli utenti senza diritti di
   * amministrazione potranno usufruire della sola causale lavoro fuori sede.
   *
   * @param user user
   * @return list
   */
  public static List<StampTypes> getAllowedStampTypes(final User user) {

    if (user.isSystemUser()) {
      return StampTypes.onlyActive();
    }
    val stampTypes = Lists.<StampTypes>newArrayList();
    if (user.hasRoles(Role.PERSONNEL_ADMIN, Role.PERSONNEL_ADMIN_MINI,
        Role.TECHNICAL_ADMIN)) {
      stampTypes.addAll(StampTypes.onlyActiveWithoutOffSiteWork());
    }
    if (user.getPerson().isTopQualification()
        && user.getPerson().getOffice().checkConf(EpasParam.TR_AUTOCERTIFICATION, "true")) {

      stampTypes.addAll(StampTypes.onlyActiveWithoutOffSiteWork());
    }
    if (user.getPerson().getOffice().checkConf(EpasParam.WORKING_OFF_SITE, "true")
        && user.getPerson().checkConf(EpasParam.OFF_SITE_STAMPING, "true")) {
      stampTypes.add(StampTypes.LAVORO_FUORI_SEDE);
    }
    return stampTypes;
  }

  /**
   * Gli stamp types utilizzabili dall'user. In particolare gli utenti senza diritti di
   * amministrazione potranno usufruire della sola causale lavoro fuori sede.
   *
   * @param user user
   * @return list
   */
  public static List<TeleworkStampTypes> getAllowedTeleworkStampTypes(final User user) {

    if (user.isSystemUser()) {
      return TeleworkStampTypes.onlyActive();
    }
    val stampTypes = Lists.<TeleworkStampTypes>newArrayList();
    if (user.getPerson().checkConf(EpasParam.TELEWORK_STAMPINGS, "true")) {
      stampTypes.addAll(TeleworkStampTypes.onlyActiveInTelework());
    }
    return stampTypes;
  }

  /**
   * Gli utenti con almeno uno dei ruoli passati nella lista all'interno dell'office.
   *
   * @param office ufficio del quale restituire gli utenti
   * @param roles ruoli da considerare
   * @return La lista degli utenti con i ruoli specificati nell'ufficio passato come parametro
   */
  public List<User> getUsersWithRoles(final Office office, String... roles) {

    return office.getUsersRolesOffices().stream()
        .filter(uro -> Arrays.asList(roles).contains(uro.getRole().getName()))
        .map(uro -> uro.getUser()).distinct().collect(Collectors.toList());
  }

  /**
   * Gli utenti che hanno il ruolo Developer.
   */
  public List<User> getUsersWithRoleDeveloper() {
    QUser user = QUser.user;
    return getQueryFactory().selectFrom(user)
        .where(user.roles.contains(AccountRole.DEVELOPER)).fetch();
  }
}