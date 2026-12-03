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

package controllers;

import com.google.common.base.Optional;
import com.google.common.base.Strings;
import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Sets;
import com.querydsl.core.QueryResults;
import common.security.PasswordPolicy;
import common.security.PostOnly;
import common.security.SecurityRules;
import dao.OfficeDao;
import dao.UserDao;
import dao.UsersRolesOfficesDao;
import helpers.Web;
import it.cnr.iit.epas.NullStringBinder;
import java.util.List;
import java.util.Set;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import manager.SecureManager;
import models.Office;
import models.User;
import models.UsersRolesOffices;
import models.enumerate.AccountRole;
import play.data.binding.As;
import play.data.validation.Equals;
import play.data.validation.Required;
import play.data.validation.Valid;
import play.data.validation.Validation;
import play.mvc.Controller;
import play.mvc.With;

/**
 * Controller per la gestione dei dati degli utenti.
 */
@Slf4j
@With({Resecure.class})
public class Users extends Controller {

  @Inject
  static SecurityRules rules;
  @Inject
  static UserDao userDao;
  @Inject
  static OfficeDao officeDao;
  @Inject
  static UsersRolesOfficesDao uroDao;
  @Inject
  static SecureManager secureManager;

  public static void index() {
    flash.keep();
    list(null, false, null);
  }

  /**
   * metodo che renderizza la lista di utenti fisici.
   *
   * @param name il nome utente su cui filtrare.
   */
  public static void list(@As(binder = NullStringBinder.class) String name,
      boolean onlyEnabled, Office office) {

    User user = Security.getUser().get();
    if (office.isPersistent()) {
      rules.checkIfPermitted(office);
    }

    Set<Office> offices = office.isPersistent() ? ImmutableSet.of(office) :
        secureManager.officesTechnicalAdminAllowed(user);

    QueryResults<?> results = userDao.listUsersByOffice(Optional.fromNullable(name),
        offices, onlyEnabled).listResults();

    render(results, name);
  }

  /**
   * Lista degli utenti "orfani".
   *
   * @param name il nome che può servire come restrizione nella ricerca degli utenti
   */
  public static void noOwnerUsers(
      @As(binder = NullStringBinder.class) String name) {

    QueryResults<?> results = userDao
        .noOwnerUsers(Optional.fromNullable(name)).listResults();

    render(results, name);
  }

  /**
   * Permette di editare gli accountRoles (ruoli di sistema).
   *
   * @param userId l'id dell'user da editare
   */
  public static void editAccountRoles(Long userId) {
    final User user = userDao.byId(userId);
    notFoundIfNull(user);
    rules.checkIfPermitted(user);
    render(user);
  }

  /**
   * Permette di salvare gli accountRoles (ruoli di sistema) ad un utente.
   *
   * @param userId l'utente cui associare i nuovi ruoli
   * @param roles i ruoli da associare
   */
  @PostOnly
  public static void saveAccountRoles(Long userId, List<AccountRole> roles) {

    final User user = userDao.byId(userId);
    notFoundIfNull(user);

    if (roles == null) {
      user.getRoles().clear();
    } else {
      user.assignRoles(Sets.newHashSet(roles));
    }

    user.save();
    flash.success(Web.msgModified(AccountRole.class));
    edit(user.id);
  }

  /**
   * Aggiunge il ruolo all'utente.
   *
   * @param userId l'utente a cui aggiungere il ruolo
   */
  public static void addRole(Long userId) {
    final User user = userDao.byId(userId);
    notFoundIfNull(user);
    rules.checkIfPermitted(user);
    render(user);
  }

  /**
   * Salva il ruolo per l'utente sulla sede.
   *
   * @param userRoleOffice l'oggetto userRoleOffice da salvare
   */
  @PostOnly
  public static void saveRole(@Valid UsersRolesOffices userRoleOffice) {

    if (Validation.hasErrors()) {
      response.status = 400;
      log.warn("validation errors for {}: {}", userRoleOffice, validation.errorsMap());
      flash.error(Web.msgHasErrors());
      final User user = userRoleOffice.getUser();
      render("@addRole", user, userRoleOffice);
    }

    rules.checkIfPermitted(userRoleOffice);

    userRoleOffice.save();
    final User user = userRoleOffice.getUser();
    flash.success(Web.msgCreated(UsersRolesOffices.class));
    edit(user.id);
  }

  /**
   * Rimuove il ruolo.
   *
   * @param uroId l'identificativo dell'userRoleOffice da eliminare
   */
  @PostOnly
  public static void removeRole(Long uroId) {

    final UsersRolesOffices uro = uroDao.getById(uroId);

    notFoundIfNull(uro);

    rules.checkIfPermitted(uro);

    if (uro.isPersistent()) {
      uro.delete();
      flash.success(Web.msgDeleted(UsersRolesOffices.class));
    }

    edit(uro.getUser().id);
  }

  /**
   * Mostra le caratteristiche dell'utente.
   *
   * @param userId l'identificativo dell'utente da mostrare
   */
  public static void show(Long userId) {
    final User user = userDao.byId(userId);
    notFoundIfNull(user);
    rules.checkIfPermitted(user);
    render(user);
  }

  /**
   * Permette l'edit dell'utente.
   *
   * @param userId l'identificativo dell'utente da editare
   */
  public static void edit(Long userId) {
    final User user = userDao.byId(userId);
    notFoundIfNull(user);

    rules.checkIfPermitted(user);
    render(user);
  }

  public static void blank() {
    render("@edit");
  }

  /**
   * Salva l'utente con la nuova password.
   *
   * @param user l'utente da salvare
   * @param password la password da salvare
   * @param confirmPassword la password da confermare
   */
  @PostOnly
  public static void save(@Required @Valid User user, String password,
      @Equals("password") String confirmPassword) {

    notFoundIfNull(user);
    if (user.isPersistent()) {
      // permessi sull'utente com'è salvato: la sede proprietaria indicata nella form non conta
      final Office newOwner = user.getOwner();
      final Office persistedOwner = userDao.persistedOwner(user).orNull();
      user.setOwner(persistedOwner);
      rules.checkIfPermitted(user);
      user.setOwner(newOwner);
      if (newOwner != null && newOwner != persistedOwner) {
        rules.checkIfPermitted(newOwner);
      }
      // togliere la sede proprietaria: amministratori di sistema, oppure chi ha il permesso sulla
      // sede della persona collegata (il controllo finale sull'utente riuserebbe l'esito
      // calcolato con la sede salvata)
      if (newOwner == null && persistedOwner != null
          && !isSystemAdministrator(Security.getUser().get())
          && !(user.getPerson() != null && user.getPerson().getOffice() != null
              && rules.check(user.getPerson().getOffice()))) {
        forbidden();
      }
    } else if (user.getOwner() != null) {
      rules.checkIfPermitted(user.getOwner());
    }
    // Nuovo utente, nessun ruolo di sistema e nessun owner specificato
    if (!user.isPersistent() && !Security.getUser().get().isSystemUser()
        && user.getRoles().isEmpty() && user.getOwner() == null) {
      Validation.addError("user.owner", "Specificare una sede proprietaria");
    }
    if (!Strings.isNullOrEmpty(password)) {
      PasswordPolicy.validate("password", password, user);
    }
    if (Validation.hasErrors()) {
      log.warn("validation errors for {}: {}", user, validation.errorsMap());
      flash.error(Web.msgHasErrors());
      render("@edit", user);
    }

    if (!Strings.isNullOrEmpty(password)) {
      user.updatePassword(password);
    }

    rules.checkIfPermitted(user);

    user.save();

    flash.success(Web.msgModified(User.class));
    edit(user.id);
  }


  /**
   * Amministratore di sistema: ruolo ADMIN o DEVELOPER.
   *
   * @param user l'utente
   * @return true se l'utente ha il ruolo di sistema ADMIN o DEVELOPER
   */
  static boolean isSystemAdministrator(User user) {
    return user.getRoles().contains(AccountRole.ADMIN)
        || user.getRoles().contains(AccountRole.DEVELOPER);
  }
}
