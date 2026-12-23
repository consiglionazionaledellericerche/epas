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
import dao.GeneralSettingDao;
import dao.absences.AbsenceComponentDao;
import db.h2support.H2Examples;
import java.util.HashMap;
import java.util.Map;
import javax.inject.Inject;
import manager.PersonDayManager;
import manager.configurations.ConfigurationManager;
import manager.configurations.EpasParam;
import manager.services.absences.AbsenceService;
import models.GeneralSetting;
import models.Person;
import models.PersonDay;
import models.Role;
import models.UsersRolesOffices;
import models.absences.Absence;
import models.absences.AbsenceType;
import models.absences.JustifiedType.JustifiedTypeName;
import models.absences.definitions.DefaultGroup;
import org.joda.time.LocalDate;
import org.junit.Test;
import play.db.jpa.JPA;
import play.mvc.Http.Response;
import play.mvc.Router;
import play.test.FunctionalTest;

/**
 * Test funzionali sui controlli dei permessi di AbsenceGroups.save: si possono inserire
 * assenze solo per persone su cui si hanno i diritti e solo con i gruppi proposti dalla
 * form di inserimento.
 */
@StaticInject
public class AbsenceGroupsSaveTest extends FunctionalTest {

  private static final LocalDate BEGIN_2026 = new LocalDate(2026, 1, 1);

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static AbsenceService absenceService;
  @Inject
  private static AbsenceComponentDao absenceComponentDao;
  @Inject
  private static ConfigurationManager configurationManager;
  @Inject
  private static PersonDayManager personDayManager;
  @Inject
  private static GeneralSettingDao generalSettingDao;

  /**
   * Un dipendente abilitato al telelavoro non può inserire assenze per un'altra persona.
   */
  @Test
  public void employeeCannotSaveAbsenceForAnotherPerson() {
    absenceService.enumInitializator();
    Person attacker = teleworkEmployee();
    Person victim = h2Examples.activeNormalEmployee(BEGIN_2026);
    commit();

    login(attacker);
    assertStatus(403, POST(saveUrl(), saveParams(victim, DefaultGroup.TELELAVORO,
        "103", JustifiedTypeName.complete_day_and_add_overtime)));
    assertEquals(0, absences(victim));
  }

  /**
   * Un dipendente non può inserirsi codici di gruppi non proposti dalla form di inserimento
   * (es. ferie, che passano dal flusso di approvazione).
   */
  @Test
  public void employeeCannotSaveAbsenceOfNotPermittedGroup() {
    absenceService.enumInitializator();
    Person employee = teleworkEmployee();
    commit();

    login(employee);
    assertStatus(403, POST(saveUrl(), saveParams(employee, DefaultGroup.FERIE_CNR,
        "32", JustifiedTypeName.all_day)));
    assertEquals(0, absences(employee));
  }

  /**
   * Un amministratore del personale non può inserire assenze per persone di altre sedi.
   */
  @Test
  public void personnelAdminCannotSaveAbsenceInAnotherOffice() {
    absenceService.enumInitializator();
    Person otherOfficeAdmin = h2Examples.activeNormalEmployee(BEGIN_2026);
    String username = h2Examples
        .userWithOfficeRole(otherOfficeAdmin.getOffice(), Role.PERSONNEL_ADMIN).getUsername();
    Person victim = h2Examples.activeNormalEmployee(BEGIN_2026);
    commit();

    login(username);
    assertStatus(403, POST(saveUrl(), saveParams(victim,
        DefaultGroup.MISSIONE_GIORNALIERA, "92", JustifiedTypeName.complete_day_and_add_overtime)));
    assertEquals(0, absences(victim));
  }

  /**
   * Un dipendente abilitato al telelavoro può inserirsi il codice di telelavoro.
   */
  @Test
  public void employeeCanSaveTeleworkForHimself() {
    absenceService.enumInitializator();
    Person employee = teleworkEmployee();
    commit();

    login(employee);
    Response response = POST(saveUrl(), saveParams(employee, DefaultGroup.TELELAVORO,
        "103", JustifiedTypeName.complete_day_and_add_overtime));
    assertStatus(302, response);
    assertEquals(1, absences(employee));
  }

  /**
   * Un dipendente abilitato al telelavoro può inserirsi il codice di telelavoro con buono
   * pasto, che gli fa maturare il buono pasto nella giornata.
   */
  @Test
  public void employeeCanSaveTeleworkWithMealTicketForHimself() {
    absenceService.enumInitializator();
    Person employee = teleworkEmployee();
    commit();

    login(employee);
    Response response = POST(saveUrl(), saveParams(employee, DefaultGroup.TELELAVORO,
        "103BP", JustifiedTypeName.complete_day_and_add_overtime));
    assertStatus(302, response);
    assertEquals(1, absences(employee));
    PersonDay personDay = PersonDay.find("person.id = ?1 and date = ?2",
        employee.id, lastWorkingDay(employee)).first();
    assertTrue(personDay.isTicketAvailable());
  }

  /**
   * Un amministratore del personale può inserire il codice di telelavoro con buono pasto
   * sul cartellino di un dipendente della propria sede.
   */
  @Test
  public void personnelAdminCanSaveTeleworkWithMealTicket() {
    absenceService.enumInitializator();
    Person employee = teleworkEmployee();
    String username = h2Examples
        .userWithOfficeRole(employee.getOffice(), Role.PERSONNEL_ADMIN).getUsername();
    commit();

    login(username);
    assertStatus(302, POST(saveUrl(), saveParams(employee, DefaultGroup.TELELAVORO,
        "103BP", JustifiedTypeName.complete_day_and_add_overtime)));
    assertEquals(1, absences(employee));
  }

  /**
   * Il codice di telelavoro con buono pasto vale dal 1° luglio 2026.
   */
  @Test
  public void teleworkWithMealTicketIsValidFromJuly2026() {
    absenceService.enumInitializator();
    AbsenceType absenceType = absenceComponentDao.absenceTypeByCode("103BP").get();
    assertTrue(absenceType.isExpired(new LocalDate(2026, 6, 30)));
    assertFalse(absenceType.isExpired(new LocalDate(2026, 7, 1)));
    assertEquals("103", absenceType.getCertificateCode());
  }

  /**
   * Un dipendente senza alcun parametro di auto inserimento attivo non può inserirsi assenze:
   * prima bastava che esistessero le configurazioni della persona, anche disattivate (#742).
   */
  @Test
  public void employeeWithoutSelfInsertParamsCannotSaveAbsences() {
    absenceService.enumInitializator();
    Person employee = h2Examples.activeNormalEmployee(BEGIN_2026);
    addRole(employee, Role.EMPLOYEE);
    commit();

    login(employee);
    assertStatus(403, POST(saveUrl(), saveParams(employee, DefaultGroup.G_LAGILE,
        "LAGILE", JustifiedTypeName.assign_all_day)));
    assertEquals(0, absences(employee));
  }

  /**
   * Un dipendente abilitato al solo lavoro agile può inserirsi il codice di lavoro agile (#742).
   */
  @Test
  public void employeeWithAgileWorkCanSaveAgileWorkForHimself() {
    absenceService.enumInitializator();
    Person employee = h2Examples.activeNormalEmployee(BEGIN_2026);
    configurationManager.updateBoolean(EpasParam.AGILE_WORK, employee, true,
        Optional.of(BEGIN_2026), Optional.absent(), true);
    addRole(employee, Role.EMPLOYEE);
    commit();

    login(employee);
    assertStatus(302, POST(saveUrl(), saveParams(employee, DefaultGroup.G_LAGILE,
        "LAGILE", JustifiedTypeName.assign_all_day)));
    assertEquals(1, absences(employee));
  }

  /**
   * Un dipendente abilitato al solo smartworking può aprire la form di inserimento e inserirsi
   * il codice SMART, dove lo smartworking è abilitato e il codice non è scaduto come in INAF:
   * il ripristino del parametro (#742) non aveva rimesso SMARTWORKING tra i parametri della
   * regola Absences_person.
   */
  @Test
  public void employeeWithSmartworkingCanSaveSmartForHimself() {
    final SmartworkingState previous = enableSmartworking();
    try {
      Person employee = smartworkingEmployee();

      login(employee);
      Map<String, Object> insertArgs = new HashMap<>();
      insertArgs.put("personId", employee.id);
      insertArgs.put("from", lastWorkingDay(employee).toString("dd/MM/yyyy"));
      assertIsOk(GET(Router.reverse("AbsenceGroups.insert", insertArgs).url));
      assertStatus(302, POST(saveUrl(), saveParams(employee, DefaultGroup.G_SMART,
          "SMART", JustifiedTypeName.complete_day_and_add_overtime)));
      assertEquals(1, absences(employee));
    } finally {
      restoreSmartworking(previous);
    }
  }

  /**
   * Con lo smartworking disabilitato nella configurazione generale il dipendente non può
   * inserirsi il codice SMART, anche con il parametro della persona ancora attivo: come per gli
   * amministratori (#742).
   */
  @Test
  public void employeeCannotSaveSmartWhenSmartworkingIsDisabled() {
    final SmartworkingState previous = enableSmartworking();
    try {
      Person employee = smartworkingEmployee();
      setSmartworkingEnabled(false);

      login(employee);
      assertStatus(403, POST(saveUrl(), saveParams(employee, DefaultGroup.G_SMART,
          "SMART", JustifiedTypeName.complete_day_and_add_overtime)));
      assertEquals(0, absences(employee));
    } finally {
      restoreSmartworking(previous);
    }
  }

  private Person smartworkingEmployee() {
    Person employee = h2Examples.activeNormalEmployee(BEGIN_2026);
    configurationManager.updateBoolean(EpasParam.SMARTWORKING, employee, true,
        Optional.of(BEGIN_2026), Optional.absent(), true);
    addRole(employee, Role.EMPLOYEE);
    commit();
    return employee;
  }

  /**
   * Scadenza del codice SMART e opzione generale dello smartworking prima del test.
   */
  private static final class SmartworkingState {
    private final LocalDate smartValidTo;
    private final boolean enabled;

    private SmartworkingState(LocalDate smartValidTo, boolean enabled) {
      this.smartValidTo = smartValidTo;
      this.enabled = enabled;
    }
  }

  /**
   * Smartworking come in INAF: codice SMART non scaduto e opzione della configurazione generale
   * attiva.
   *
   * @return lo stato precedente, da ripristinare con {@link #restoreSmartworking}
   */
  private SmartworkingState enableSmartworking() {
    absenceService.enumInitializator();
    AbsenceType smart = absenceComponentDao.absenceTypeByCode("SMART").get();
    final SmartworkingState previous = new SmartworkingState(smart.getValidTo(),
        generalSettingDao.generalSetting().isEnableAutoconfigSmartworking());
    smart.setValidTo(null);
    smart.save();
    setSmartworkingEnabled(true);
    return previous;
  }

  /**
   * Ripristina la scadenza del codice SMART e l'opzione generale, per non cambiare lo stato del
   * database condiviso con gli altri test.
   */
  private void restoreSmartworking(SmartworkingState previous) {
    JPA.em().clear();
    AbsenceType smart = absenceComponentDao.absenceTypeByCode("SMART").get();
    smart.setValidTo(previous.smartValidTo);
    smart.save();
    setSmartworkingEnabled(previous.enabled);
  }

  /**
   * Abilita o disabilita lo smartworking nella configurazione generale, rendendo la modifica
   * visibile alle richieste HTTP.
   */
  private void setSmartworkingEnabled(boolean enabled) {
    GeneralSetting generalSetting = GeneralSetting.all().first();
    if (generalSetting == null) {
      generalSetting = new GeneralSetting();
    }
    generalSetting.setEnableAutoconfigSmartworking(enabled);
    generalSetting.save();
    commit();
    generalSettingDao.generalSettingInvalidate();
  }

  private Person teleworkEmployee() {
    Person person = h2Examples.activeNormalEmployee(BEGIN_2026);
    configurationManager.updateBoolean(EpasParam.TELEWORK, person, true,
        Optional.of(BEGIN_2026), Optional.absent(), true);
    addRole(person, Role.EMPLOYEE);
    return person;
  }

  private void addRole(Person person, String roleName) {
    Role role = Role.find("byName", roleName).first();
    if (role == null) {
      role = new Role();
      role.setName(roleName);
      role.save();
    }
    UsersRolesOffices uro = new UsersRolesOffices();
    uro.setUser(person.getUser());
    uro.setOffice(person.getOffice());
    uro.setRole(role);
    uro.save();
  }

  private Map<String, String> saveParams(Person person, DefaultGroup group, String code,
      JustifiedTypeName justifiedTypeName) {
    String date = lastWorkingDay(person).toString("dd/MM/yyyy");
    Map<String, String> params = new HashMap<>();
    params.put("personId", person.id.toString());
    params.put("from", date);
    params.put("to", date);
    params.put("groupAbsenceType.id",
        absenceComponentDao.groupAbsenceTypeByName(group.name()).get().id.toString());
    params.put("absenceType.id", absenceComponentDao.absenceTypeByCode(code).get().id.toString());
    params.put("justifiedType.id",
        absenceComponentDao.getOrBuildJustifiedType(justifiedTypeName).id.toString());
    return params;
  }

  private String saveUrl() {
    return Router.reverse("AbsenceGroups.save").url;
  }

  /**
   * L'ultimo giorno lavorativo della persona prima di oggi: sul giorno festivo (fine
   * settimana, festività nazionali, patrono della sede) il telelavoro non si inserisce.
   */
  private LocalDate lastWorkingDay(Person person) {
    LocalDate date = LocalDate.now().minusDays(1);
    while (personDayManager.isHoliday(person, date)) {
      date = date.minusDays(1);
    }
    return date;
  }

  private long absences(Person person) {
    JPA.em().clear();
    return Absence.count("personDay.person.id = ?1", person.id);
  }

  private void commit() {
    JPA.em().getTransaction().commit();
    JPA.em().getTransaction().begin();
  }

  private void login(Person person) {
    login(person.getUser().getUsername());
  }

  private void login(String username) {
    POST("/login?username=" + username + "&password=" + H2Examples.DEFAULT_PASSWORD);
  }
}
