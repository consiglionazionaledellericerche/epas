/*
 * Copyright (C) 2023  Consiglio Nazionale delle Ricerche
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

import com.google.common.base.Joiner;
import com.google.common.base.Optional;
import com.google.common.base.Strings;
import com.google.common.base.Verify;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.Lists;
import common.security.PostOnly;
import common.security.SecurityRules;
import dao.AbsenceDao;
import dao.AbsenceRequestDao;
import dao.GeneralSettingDao;
import dao.GroupDao;
import dao.PersonDao;
import dao.PersonReperibilityDayDao;
import dao.PersonShiftDayDao;
import dao.UsersRolesOfficesDao;
import dao.absences.AbsenceComponentDao;
import dao.wrapper.IWrapperFactory;
import dao.wrapper.IWrapperPerson;
import helpers.TemplateExtensions;
import helpers.Web;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import lombok.val;
import manager.AbsenceManager;
import manager.NotificationManager;
import manager.NotificationManager.Crud;
import manager.PersonManager;
import manager.configurations.ConfigurationManager;
import manager.configurations.EpasParam;
import manager.flows.AbsenceRequestManager;
import manager.services.absences.AbsenceForm;
import manager.services.absences.AbsenceService;
import manager.services.absences.AbsenceService.InsertReport;
import manager.services.absences.model.PeriodChain;
import manager.services.absences.model.VacationSituation;
import models.Contract;
import models.Person;
import models.Role;
import models.User;
import models.UsersRolesOffices;
import models.absences.Absence;
import models.absences.AbsenceType;
import models.absences.GroupAbsenceType;
import models.absences.JustifiedType;
import models.absences.JustifiedType.JustifiedTypeName;
import models.absences.definitions.DefaultAbsenceType;
import models.absences.definitions.DefaultGroup;
import models.flows.AbsenceRequest;
import models.flows.CompetenceRequest;
import models.flows.Group;
import models.flows.enumerate.AbsenceRequestEventType;
import models.flows.enumerate.AbsenceRequestType;
import org.joda.time.LocalDate;
import org.joda.time.LocalDateTime;
import org.joda.time.LocalTime;
import org.joda.time.YearMonth;
import play.data.validation.Required;
import play.data.validation.Valid;
import play.data.validation.Validation;
import play.mvc.Controller;
import play.mvc.Util;
import play.mvc.With;


/**
 * Controller per la gestione delle richieste di assenza dei dipendenti.
 *
 * @author Cristian Lucchesi
 */
@Slf4j
@With(Resecure.class)
public class AbsenceRequests extends Controller {

  /**
   * Mesi selezionabili per l'elenco dei flussi terminati.
   */
  private static final List<Integer> APPROVED_MONTHS = ImmutableList.of(1, 3, 6, 12);

  /**
   * Mesi mostrati per default nell'elenco dei flussi terminati.
   */
  private static final int DEFAULT_APPROVED_MONTHS = 3;

  private static final String PERSONAL_PERMISSION_NOT_INSERTABLE = 
      "Non tutti i giorni richiesti possono essere inseriti: il residuo dei permessi personali "
      + "non è sufficiente oppure alcuni giorni contengono già un'assenza. "
      + "Modificare le date della richiesta.";

  @Inject
  static PersonDao personDao;

  @Inject
  static AbsenceRequestManager absenceRequestManager;

  @Inject
  static AbsenceRequestDao absenceRequestDao;

  @Inject
  static SecurityRules rules;

  @Inject
  static UsersRolesOfficesDao uroDao;

  @Inject
  static AbsenceService absenceService;

  @Inject
  static AbsenceManager absenceManager;

  @Inject
  static NotificationManager notificationManager;

  @Inject
  static GroupDao groupDao;

  @Inject
  static PersonManager personManager;

  @Inject
  static ConfigurationManager configurationManager;

  @Inject
  static AbsenceComponentDao absenceComponentDao;

  @Inject
  static IWrapperFactory wrapperFactory;

  @Inject
  static PersonShiftDayDao personShiftDayDao;

  @Inject
  static PersonReperibilityDayDao personReperibilityDayDao;

  @Inject
  static GeneralSettingDao generalSettingDao;
  
  @Inject
  static AbsenceDao absenceDao;

  /**
   * Lista delle richiesta di assenza di tipo ferie.
   */
  public static void vacations() {
    list(AbsenceRequestType.VACATION_REQUEST);
  }

  /**
   * Lista delle richiesta di assenza di tipo riposo compensativo.
   */
  public static void compensatoryRests() {
    list(AbsenceRequestType.COMPENSATORY_REST);
  }

  /**
   * Lista delle richiesta di assenza di tipo permesso personale.
   */
  public static void personalPermissions() {
    list(AbsenceRequestType.PERSONAL_PERMISSION);
  }
  
  public static void vacationsDelay() {
    list(AbsenceRequestType.VACATION_DELAY_REQUEST);
  }


  
  /**
   * Lista delle richiesta di assenza di tipo permesso breve.
   */
  public static void shortTermPermit() {
    list(AbsenceRequestType.SHORT_TERM_PERMIT);
  }

  /**
   * Lista delle richiesta di assenza di tipo ferie da approvare.
   */
  public static void vacationsToApprove() {
    listToApprove(AbsenceRequestType.VACATION_REQUEST);
  }

  /**
   * Lista delle richiesta di assenza di tipo riposo compensativo da approvare.
   */
  public static void compensatoryRestsToApprove() {
    listToApprove(AbsenceRequestType.COMPENSATORY_REST);
  }
  
  /**
   * Lista delle richiesta di assenza di tipo permesso personale da approvare.
   */
  public static void permissionsToApprove() {
    listToApprove(AbsenceRequestType.PERSONAL_PERMISSION);
  }
  

  /**
   * Lista delle richiesta di assenza di tipo permesso breve da approvare.
   */
  public static void shortTermPermitToApprove() {
    listToApprove(AbsenceRequestType.SHORT_TERM_PERMIT);
  }

  /**
   * Lista delle richiesta di assenza di tipo ferie da approvare.
   */
  public static void vacationsDelayToApprove() {
    listToApprove(AbsenceRequestType.VACATION_DELAY_REQUEST);
  }
  
  /**
   * Lista delle richieste di assenza dell'utente corrente.
   *
   * @param type tipo opzionale di tipo di richiesta di assenza.
   */
  public static void list(AbsenceRequestType type) {
    Verify.verifyNotNull(type);

    val currentUser = Security.getUser().get();
    if (currentUser.getPerson() == null) {
      flash.error("L'utente corrente non ha associata una persona, non può vedere le proprie "
          + "richieste di assenza");
      Application.index();
      return;
    }
    val person = currentUser.getPerson();

    val fromDate = LocalDateTime.now().dayOfYear().withMinimumValue().minusMonths(1);
    log.debug("Prelevo le richieste di assenze di tipo {} per {} a partire da {}", type, person,
        fromDate);

    val config = absenceRequestManager.getConfiguration(type, person);
    List<AbsenceRequest> myResults =
        absenceRequestDao.findByPersonAndDate(person, fromDate, Optional.absent(), type, true);
    List<AbsenceRequest> closed =
        absenceRequestDao.findByPersonAndDate(person, fromDate, Optional.absent(), type, false);
    val onlyOwn = true;
    boolean persist = false;
    // Senza codice di proroga valido non si propone la nuova richiesta di ferie prorogate (#749).
    boolean vacationDelayClosed = type == AbsenceRequestType.VACATION_DELAY_REQUEST
        && absenceRequestManager.vacationDelayRequestClosed();
    int vacationDelayYear = AbsenceRequestManager.VACATION_DELAY_YEAR;

    render(config, myResults, type, onlyOwn, persist, closed, vacationDelayClosed,
        vacationDelayYear);
  }

  /**
   * Lista delle richieste di assenza da approvare da parte dell'utente corrente.
   *
   * @param type tipo opzionale di tipo di richiesta di assenza.
   */
  public static void listToApprove(AbsenceRequestType type) {
    Verify.verifyNotNull(type);

    long start = System.currentTimeMillis();
    val person = Security.getUser().get().getPerson();
    val fromDate = LocalDateTime.now().dayOfYear().withMinimumValue().minusMonths(1);
    log.debug("Prelevo le richieste da approvare di assenze di tipo {} a partire da {}", type,
        fromDate);
    List<Group> groups = 
        groupDao.groupsByOffice(person.getOffice(), Optional.absent(), Optional.of(false));
    List<UsersRolesOffices> roleList = 
        uroDao.getAdministrativeUsersRolesOfficesByUser(person.getUser());
    List<AbsenceRequest> results =
        absenceRequestDao.allResults(roleList, fromDate, Optional.absent(), type, groups, person);
    Set<AbsenceRequest> myResults = absenceRequestDao.toApproveResults(roleList, Optional.absent(),
        Optional.absent(), type, groups, person);
    val config = absenceRequestManager.getConfiguration(type, person);
    val onlyOwn = false;
    log.debug("Preparate richieste da approvare per {} in {} ms. "
        + "Da approvare = {}. Flussi attivi = {}", 
        person.getFullname(), System.currentTimeMillis() - start, myResults.size(), results.size());
    // i flussi terminati sono caricati da listApproved all'apertura della loro scheda
    render(config, results, type, onlyOwn, myResults);
  }

  /**
   * Flussi terminati delle richieste di assenza che l'utente corrente può approvare, con inizio
   * negli ultimi mesi indicati. Frammento caricato dalla scheda dei flussi terminati di
   * {@link #listToApprove(AbsenceRequestType)}.
   *
   * @param type tipo di richiesta di assenza.
   * @param months numero di mesi da mostrare, tra quelli di {@link #APPROVED_MONTHS}.
   */
  public static void listApproved(AbsenceRequestType type, Integer months) {
    Verify.verifyNotNull(type);
    if (months == null || !APPROVED_MONTHS.contains(months)) {
      months = DEFAULT_APPROVED_MONTHS;
    }
    val person = Security.getUser().get().getPerson();
    val fromDate = LocalDate.now().minusMonths(months).toLocalDateTime(LocalTime.MIDNIGHT);
    List<Group> groups =
        groupDao.groupsByOffice(person.getOffice(), Optional.absent(), Optional.of(false));
    List<UsersRolesOffices> roleList =
        uroDao.getAdministrativeUsersRolesOfficesByUser(person.getUser());
    List<AbsenceRequest> approvedResults = absenceRequestDao.totallyApproved(roleList, fromDate,
        Optional.absent(), type, groups, person);
    val config = absenceRequestManager.getConfiguration(type, person);
    val onlyOwn = false;
    val approvedMonths = APPROVED_MONTHS;
    render(config, type, onlyOwn, approvedResults, months, approvedMonths);
  }


  /**
   * Form per la richiesta di assenza da parte del dipendente.
   *
   * @param personId persona selezionata
   * @param from data selezionata
   * @param type di richiesta di assenza
   */
  public static void blank(Optional<Long> personId, LocalDate from, AbsenceRequestType type) {
    Verify.verifyNotNull(type);
    if (type == AbsenceRequestType.VACATION_DELAY_REQUEST
        && absenceRequestManager.vacationDelayRequestClosed()) {
      flash.error("Il periodo per richiedere le ferie %s prorogate è terminato.",
          AbsenceRequestManager.VACATION_DELAY_YEAR);
      list(type);
    }

    Person person;
    if (personId.isPresent()) {
      person = personDao.getPersonById(personId.get());
      notFoundIfNull(person);
      if (!rules.check("AbsenceRequests.blank4OtherPerson", person)) {
        forbidden();
      }
    } else {
      if (Security.getUser().isPresent() && Security.getUser().get().getPerson() != null) {
        person = Security.getUser().get().getPerson();
      } else {
        flash.error("L'utente corrente non ha associato una persona.");
        list(type);
        return;
      }
    }
    notFoundIfNull(person);

    val configurationProblems = absenceRequestManager.checkconfiguration(type, person);
    if (!configurationProblems.isEmpty()) {
      flash.error(Joiner.on(" ").join(configurationProblems));
      list(type);
      return;
    }
    // extra info per richiesta riposo compensativo o ferie
    int compensatoryRestAvailable = 0;
    List<VacationSituation> vacationSituations = Lists.newArrayList();

    boolean handleCompensatoryRestSituation = false;
    boolean insertable = true;
    val absenceRequest = new AbsenceRequest();
    absenceRequest.setType(type);
    absenceRequest.setPerson(person);
    absenceRequest.setStartAt(LocalDateTime.now().plusDays(1)); 
    absenceRequest.setEndTo(LocalDateTime.now().plusDays(1));

    List<Absence> vacationDelayList = Lists.newArrayList();
    int vacationDelayResidual = 0;
    PeriodChain periodChain = null;
    GroupAbsenceType groupAbsenceType = null;
    AbsenceType absenceType = null;

    if (type.equals(AbsenceRequestType.COMPENSATORY_REST) && person.isTopQualification()) {
      groupAbsenceType = absenceComponentDao
          .groupAbsenceTypeByName(DefaultGroup.RIPOSI_CNR.name()).get();
      int maxDays = (Integer) configurationManager.configValue(person.getOffice(),
          EpasParam.MAX_RECOVERY_DAYS_13, LocalDate.now().getYear());
      compensatoryRestAvailable = maxDays - compensatoryRestsUsed(person);
      handleCompensatoryRestSituation = true;
    }
    if (type.equals(AbsenceRequestType.VACATION_REQUEST)) {
      groupAbsenceType =
          absenceComponentDao.groupAbsenceTypeByName(DefaultGroup.FERIE_CNR.name()).get();
      IWrapperPerson wperson = wrapperFactory.create(person);
      periodChain = absenceService
          .residual(person, groupAbsenceType, LocalDate.now());

      // La situazione ferie riusa la catena appena calcolata, se è alla stessa data (#712)
      for (Contract contract : wperson.orderedYearContracts(LocalDate.now().getYear())) {
        VacationSituation vacationSituation = absenceService.buildVacationSituation(contract,
            LocalDate.now().getYear(), groupAbsenceType, periodChain);
        vacationSituations.add(vacationSituation);
      }
    }
    if (type.equals(AbsenceRequestType.PERSONAL_PERMISSION)) {
      groupAbsenceType = absenceComponentDao
          .groupAbsenceTypeByName(DefaultGroup.G_661.name()).get(); 
      absenceType = absenceComponentDao.absenceTypeByCode("661G").get();
      periodChain = absenceService
          .residual(person, groupAbsenceType, LocalDate.now());
    }
    if (type.equals(AbsenceRequestType.VACATION_DELAY_REQUEST)) {
      groupAbsenceType = absenceComponentDao
          .groupAbsenceTypeByName(DefaultGroup.FERIE_CNR.name()).get();
      absenceType = absenceComponentDao
          .absenceTypeByCode(AbsenceRequestManager.VACATION_DELAY_CODE).get();
      periodChain = absenceService.residual(person, groupAbsenceType, LocalDate.now());
      VacationDelayStatus vacationDelay = vacationDelayStatus(person);
      vacationSituations = vacationDelay.vacationSituations;
      vacationDelayList = vacationDelay.vacationDelayList;
      vacationDelayResidual = vacationDelay.vacationDelayResidual;
      if (vacationDelay.available() <= 0
          || absenceRequest.getStartAt().getYear()
          != AbsenceRequestManager.VACATION_DELAY_USABLE_YEAR) {
        insertable = false;
      }
    }

    groupAbsenceType = absenceRequestManager.getGroupAbsenceType(absenceRequest);

    AbsenceForm absenceForm = absenceService.buildAbsenceForm(absenceRequest.getPerson(),
        absenceRequest.startAtAsDate(), null, absenceRequest.endToAsDate(), null, groupAbsenceType,
        false, absenceType, null, null, null, false, true);
    InsertReport insertReport =
        absenceService.insert(absenceRequest.getPerson(), 
            absenceForm.groupSelected, absenceForm.from,
            absenceForm.to, absenceForm.absenceTypeSelected, absenceForm.justifiedTypeSelected,
            null, null, false, absenceManager);
    boolean showVacationPeriods = false;
    boolean retroactiveAbsence = false;
    log.debug("blank- > insertReport.criicalErrors.size()= {}, howManyErrors={}, howManySuccess={}", 
        insertReport.criticalErrors.size(),
        insertReport.howManyError(),
        insertReport.howManySuccess());
    
    render("@edit", absenceRequest, insertable, insertReport, vacationSituations,
        compensatoryRestAvailable, handleCompensatoryRestSituation, showVacationPeriods,
        retroactiveAbsence, absenceForm, periodChain, vacationDelayList, vacationDelayResidual);

  }

  /**
   * I riposi compensativi usati dalla persona dall'inizio dell'anno alla fine del mese corrente,
   * come nel riepilogo mensile del cartellino, senza costruire il riepilogo (#712).
   */
  private static int compensatoryRestsUsed(Person person) {
    return personManager.numberOfCompensatoryRestUntilToday(person,
        LocalDate.now().getYear(), LocalDate.now().getMonthOfYear());
  }

  /**
   * Ferie prorogabili di una persona per il flusso di proroga ferie.
   */
  private static class VacationDelayStatus {
    /** Situazione ferie dell'anno VACATION_DELAY_YEAR, una per contratto. */
    private final List<VacationSituation> vacationSituations = Lists.newArrayList();
    /** Assenze già fatte con il codice VACATION_DELAY_CODE. */
    private List<Absence> vacationDelayList = Lists.newArrayList();
    /** Ferie residue dell'anno VACATION_DELAY_YEAR, senza la proroga. */
    private int vacationDelayResidual = 0;

    /** Giorni di ferie prorogate ancora richiedibili. */
    private int available() {
      return vacationDelayResidual - vacationDelayList.size();
    }
  }

  /**
   * Calcola le ferie prorogabili (anno VACATION_DELAY_YEAR) della persona e quelle già usate
   * con il codice VACATION_DELAY_CODE.
   */
  private static VacationDelayStatus vacationDelayStatus(Person person) {
    GroupAbsenceType vacationGroup = absenceComponentDao
        .groupAbsenceTypeByName(DefaultGroup.FERIE_CNR.name()).get();
    AbsenceType absenceType = absenceComponentDao
        .absenceTypeByCode(AbsenceRequestManager.VACATION_DELAY_CODE).get();
    VacationDelayStatus status = new VacationDelayStatus();
    IWrapperPerson wperson = wrapperFactory.create(person);
    for (Contract contract
        : wperson.orderedYearContracts(AbsenceRequestManager.VACATION_DELAY_YEAR)) {
      status.vacationSituations.add(absenceService.buildVacationSituation(contract,
          AbsenceRequestManager.VACATION_DELAY_YEAR, vacationGroup, Optional.absent(), false));
    }
    status.vacationDelayList = absenceDao.absenceInPeriod(person, absenceType.getValidFrom(),
        absenceType.getValidTo(), absenceType.getCode());
    if (!status.vacationSituations.isEmpty()) {
      status.vacationDelayResidual = status.vacationSituations.get(0).currentYear.usable();
    }
    return status;
  }

  /**
   * Aggiunge un errore di validazione per la data di inizio e/o di fine della richiesta se non
   * sono nel periodo di validità del codice di assenza.
   *
   * @return true se entrambe le date sono nel periodo di validità del codice.
   */
  private static boolean validateAbsenceTypeValidity(AbsenceRequest absenceRequest,
      AbsenceType absenceType) {
    final String message = "Si vuole usare un codice non valido nei giorni richiesti!";
    boolean valid = true;
    if (absenceRequest.getStartAt().toLocalDate().isBefore(absenceType.getValidFrom()) 
        || absenceRequest.getStartAt().toLocalDate().isAfter(absenceType.getValidTo())) {
      Validation.addError("absenceRequest.startAt", message);
      valid = false;
    }
    if (absenceRequest.getEndTo().toLocalDate().isBefore(absenceType.getValidFrom()) 
        || absenceRequest.getEndTo().toLocalDate().isAfter(absenceType.getValidTo())) {
      Validation.addError("absenceRequest.endTo", message);
      valid = false;
    }
    return valid;
  }

  /**
   * Giorni di ferie prorogate che la richiesta inserirebbe all'approvazione (esclusi i giorni
   * festivi e quelli già coperti da assenze giornaliere).
   */
  private static int vacationDelayRequestedDays(AbsenceRequest absenceRequest) {
    AbsenceType absenceType = absenceComponentDao
        .absenceTypeByCode(AbsenceRequestManager.VACATION_DELAY_CODE).get();
    GroupAbsenceType vacationDelayGroup = absenceComponentDao
        .groupAbsenceTypeByName(AbsenceRequestManager.VACATION_DELAY_GROUP.name()).get();
    AbsenceForm absenceForm = absenceService.buildAbsenceForm(absenceRequest.getPerson(),
        absenceRequest.startAtAsDate(), null, absenceRequest.endToAsDate(), null,
        vacationDelayGroup, false, absenceType, null, null, null, false, true);
    return absenceRequestManager.simulateInsert(absenceRequest, absenceForm).howManySuccess();
  }

  /**
   * Giorni di ferie prorogate (codice VACATION_DELAY_CODE) contenuti nelle richieste della
   * persona ancora in attesa di approvazione.
   */
  private static int vacationDelayPendingDays(Person person) {
    AbsenceType absenceType = absenceComponentDao
        .absenceTypeByCode(AbsenceRequestManager.VACATION_DELAY_CODE).get();
    List<AbsenceRequest> pending = absenceRequestDao.findByPersonAndDate(person,
        absenceType.getValidFrom().minusDays(1).toLocalDateTime(LocalTime.MIDNIGHT),
        Optional.absent(), AbsenceRequestType.VACATION_DELAY_REQUEST, true);
    int days = 0;
    for (AbsenceRequest request : pending) {
      if (request.getAbsenceCode() == null
          || request.getAbsenceCode().equals(AbsenceRequestManager.VACATION_DELAY_CODE)) {
        days += vacationDelayRequestedDays(request);
      }
    }
    return days;
  }

  /**
   * Aggiunge un errore di validazione se i giorni della richiesta, sommati a quelli delle
   * richieste di proroga ferie ancora in attesa, superano le ferie prorogate disponibili.
   *
   * @return true se i giorni richiesti sono disponibili.
   */
  private static boolean validateVacationDelayDays(AbsenceRequest absenceRequest,
      VacationDelayStatus vacationDelay) {
    int requested = vacationDelayRequestedDays(absenceRequest);
    if (requested <= 0) {
      return true;
    }
    int pending = vacationDelayPendingDays(absenceRequest.getPerson());
    int available = vacationDelay.available() - pending;
    if (requested <= available) {
      return true;
    }
    String message = String.format(
        "Si stanno chiedendo %s giorni di ferie %s prorogate, ma ne restano %s",
        requested, AbsenceRequestManager.VACATION_DELAY_YEAR, Math.max(available, 0));
    if (pending > 0) {
      message += String.format(
          " (esclusi %s giorni già in richieste in attesa di approvazione)", pending);
    }
    Validation.addError("absenceRequest.endTo", message + ".");
    return false;
  }

  /**
   * Ricontrolla all'approvazione di una richiesta di proroga ferie con il codice corrente che i
   * giorni da inserire siano ancora disponibili: nel frattempo potrebbero essere state inserite
   * altre assenze con il codice di proroga o potrebbe essere cambiato il residuo. Le altre
   * richieste in attesa non sono contate perché non hanno ancora inserito assenze.
   *
   * @return il messaggio da mostrare se la richiesta non può essere approvata.
   */
  private static Optional<String> vacationDelayApprovalProblem(AbsenceRequest absenceRequest) {
    if (!absenceRequest.getType().equals(AbsenceRequestType.VACATION_DELAY_REQUEST)
        || (absenceRequest.getAbsenceCode() != null
          && !absenceRequest.getAbsenceCode().equals(AbsenceRequestManager.VACATION_DELAY_CODE))) {
      return Optional.absent();
    }
    int requested = vacationDelayRequestedDays(absenceRequest);
    int available = vacationDelayStatus(absenceRequest.getPerson()).available();
    if (requested <= available) {
      return Optional.absent();
    }
    return Optional.of(String.format(
        "Impossibile approvare la richiesta: comprende %s giorni di ferie %s prorogate, "
        + "ma a %s ne restano %s.", requested, AbsenceRequestManager.VACATION_DELAY_YEAR,
        absenceRequest.getPerson().getFullname(), Math.max(available, 0)));
  }

  /**
   * Riepilogo testuale delle ferie prorogabili (anno VACATION_DELAY_YEAR) della persona.
   */
  public static void ferieProrogate(Long personId) {
    notFoundIfNull(personId);
    Person person = personDao.byId(personId).orNull();
    notFoundIfNull(person);
    VacationDelayStatus vacationDelay = vacationDelayStatus(person);
    List<Absence> vacationDelayList = vacationDelay.vacationDelayList;
    int vacationDelayResidual = vacationDelay.vacationDelayResidual;
    renderText(String.format("%s -> ferie residue %s (senza proroga) = %s. "
        + "Ferie %s prese con %s = %s. Ferie prorogabili = %s.", 
        person.getFullname(), AbsenceRequestManager.VACATION_DELAY_YEAR,
        vacationDelayResidual,
        AbsenceRequestManager.VACATION_DELAY_YEAR, AbsenceRequestManager.VACATION_DELAY_CODE,
        vacationDelayList.size(),
        vacationDelayResidual - vacationDelayList.size()));
  }

  /**
   * Form di modifica di una richiesta di assenza.
   *
   * @param absenceRequest richiesta di assenza da modificare.
   */
  public static void edit(final AbsenceRequest absenceRequest, boolean retroactiveAbsence,
      GroupAbsenceType groupAbsenceType, AbsenceType absenceType, 
      JustifiedType justifiedType, Integer hours, Integer minutes) {

    // Richiesta incompleta (es. parametri mancanti): 400 invece di un errore 500 nelle regole
    // dei permessi, che valutano la persona, o più avanti sul gruppo e sul tipo (#843).
    notFoundIfNull(absenceRequest);
    if (absenceRequest.getPerson() == null || !absenceRequest.getPerson().isPersistent()
        || absenceRequest.getType() == null
        || groupAbsenceType == null || !groupAbsenceType.isPersistent()) {
      badRequest("Richiesta di assenza incompleta");
    }
    rules.checkIfPermitted(absenceRequest);
    boolean insertable = true;
    GroupAbsenceType permissionGroup = groupAbsenceType;
    PeriodChain periodChain = null;
    List<VacationSituation> vacationSituations = Lists.newArrayList();
    List<Absence> vacationDelayList = Lists.newArrayList();
    int vacationDelayResidual = 0;
    
    if (!groupAbsenceType.getName().equals(DefaultGroup.RIPOSI_CNR.name())) {
      periodChain = absenceService
          .residual(absenceRequest.getPerson(), permissionGroup, LocalDate.now());
    }    

    if (absenceRequest.getStartAt() == null || absenceRequest.getEndTo() == null) {
      Validation.addError("absenceRequest.startAt",
          "Entrambi i campi data devono essere valorizzati");
      Validation.addError("absenceRequest.endTo",
          "Entrambi i campi data devono essere valorizzati");
      response.status = 400;
      insertable = false;
      render("@edit", absenceRequest, insertable, retroactiveAbsence, 
          groupAbsenceType, absenceType, justifiedType, hours, minutes, periodChain, 
          vacationSituations, vacationDelayList, vacationDelayResidual);
    }
    if (absenceRequest.getStartAt().isAfter(absenceRequest.getEndTo())) {
      absenceRequest.setEndTo(absenceRequest.getStartAt());
      flash.success("Aggiornata la data di fine della richiesta a %s", 
          TemplateExtensions.format(absenceRequest.getEndTo().toDate()));
    }
    if (absenceRequest.getEndTo().compareTo(absenceRequest.getStartAt().plusMonths(6)) > 0) {
      Validation.addError("absenceRequest.endTo",
          "Le richieste di assenza non possono essere per periodi maggiori di sei mesi. "
          + "Eventualmente effettuare più richieste di assenza.");
    }
    
    // Le nuove richieste di proroga ferie usano sempre gruppo e codice correnti, anche se dal
    // form arriva il gruppo della proroga di un anno precedente (es. form aperto da prima).
    if (groupAbsenceType.getName()
        .startsWith(AbsenceRequestManager.VACATION_DELAY_GROUP_PREFIX)) {
      groupAbsenceType = absenceComponentDao
          .groupAbsenceTypeByName(DefaultGroup.FERIE_CNR.name()).get();
      absenceType = absenceComponentDao
          .absenceTypeByCode(AbsenceRequestManager.VACATION_DELAY_CODE).get();
      periodChain = absenceService
          .residual(absenceRequest.getPerson(), groupAbsenceType, LocalDate.now());
      VacationDelayStatus vacationDelay = vacationDelayStatus(absenceRequest.getPerson());
      vacationSituations = vacationDelay.vacationSituations;
      vacationDelayList = vacationDelay.vacationDelayList;
      vacationDelayResidual = vacationDelay.vacationDelayResidual;
      if (vacationDelay.available() <= 0
          || absenceRequest.getStartAt().getYear()
          != AbsenceRequestManager.VACATION_DELAY_USABLE_YEAR) {
        insertable = false;
      } else {
        validateVacationDelayDays(absenceRequest, vacationDelay);
      }
      validateAbsenceTypeValidity(absenceRequest, absenceType);
      groupAbsenceType = absenceComponentDao
          .groupAbsenceTypeByName(AbsenceRequestManager.VACATION_DELAY_GROUP.name()).get();
    }
    
    AbsenceForm absenceForm = absenceService.buildAbsenceForm(absenceRequest.getPerson(),
        absenceRequest.startAtAsDate(), null, absenceRequest.endToAsDate(), null, groupAbsenceType,
        false, absenceType, justifiedType, hours, minutes, false, true);

    // verifico che non esista già una richiesta (non rifiutata)
    // di assenza che interessa i giorni richiesti
    AbsenceRequest existing = absenceRequestManager.checkAbsenceRequest(absenceRequest);
    if (existing != null) {
      Validation.addError("absenceRequest.startAt", "Esiste già una richiesta in questa data");
      Validation.addError("absenceRequest.endTo", "Esiste già una richiesta in questa data");
      response.status = 400;
      insertable = false;
      render("@edit", absenceRequest, insertable, existing, retroactiveAbsence, periodChain,
          absenceForm, vacationSituations, vacationDelayList, vacationDelayResidual);
    }
    if (!absenceRequest.getPerson()
        .checkLastCertificationDate(new YearMonth(absenceRequest.startAtAsDate().getYear(),
            absenceRequest.startAtAsDate().getMonthOfYear()))) {
      Validation.addError("absenceRequest.startAt",
          "Non è possibile fare una richiesta per una data di un mese già processato in Attestati");
      response.status = 400;
      insertable = false;
      render("@edit", absenceRequest, insertable, retroactiveAbsence, periodChain,
          absenceForm, vacationSituations, vacationDelayList, vacationDelayResidual);
    }

    boolean insideContracts = 
        !absenceRequest.getPerson().getContracts().stream()
          .filter(c -> 
            c.getRange().contains(absenceRequest.startAtAsDate()) 
            && c.getRange().contains(absenceRequest.endToAsDate()))
          .collect(Collectors.toList()).isEmpty();

    if (!insideContracts) {
      val message = "Non è possibile fare una richiesta in una data non "
          + "coperta da nessun contratto del dipendente";
      Validation.addError("absenceRequest.startAt", message);
      Validation.addError("absenceRequest.endTo", message);
      response.status = 400;
      insertable = false;
      render("@edit", absenceRequest, insertable, retroactiveAbsence, periodChain,
          absenceForm, vacationSituations, vacationDelayList, vacationDelayResidual);
    }

    if (Validation.hasErrors()) {
      response.status = 400;
      insertable = false;
      flash.error(Web.msgHasErrors());

      render("@edit", absenceRequest, insertable, retroactiveAbsence, periodChain, absenceForm,
          vacationSituations, vacationDelayList, vacationDelayResidual);
    }

    if (absenceRequest.startAtAsDate().isBefore(LocalDate.now())) {
      retroactiveAbsence = true;
      if (Strings.isNullOrEmpty(absenceRequest.getNote())) {
        Validation.addError("absenceRequest.note",
            "Inserire una motivazione per l'assenza nel passato");
        response.status = 400;
        insertable = false;
        render("@edit", absenceRequest, insertable, retroactiveAbsence, periodChain, absenceForm,
            vacationSituations, vacationDelayList, vacationDelayResidual);
      }
    }
    if (groupAbsenceType == null || !groupAbsenceType.isPersistent()) {
      groupAbsenceType = absenceRequestManager.getGroupAbsenceType(absenceRequest);
    }
    

    InsertReport insertReport =
        absenceService.insert(absenceRequest.getPerson(), 
            absenceForm.groupSelected, absenceForm.from,
            absenceForm.to, absenceForm.absenceTypeSelected, absenceForm.justifiedTypeSelected,
            absenceForm.hours, absenceForm.minutes, false, absenceManager);

    absenceRequestManager.checkAbsenceRequestDates(absenceRequest, insertReport);

    if (absenceRequestManager.isPersonalPermissionNotFullyInsertable(
        absenceRequest, insertReport)) {
      Validation.addError("absenceRequest.endTo", PERSONAL_PERMISSION_NOT_INSERTABLE);
      insertable = false;
    }

    int compensatoryRestAvailable = 0;
    if (absenceRequest.getType().equals(AbsenceRequestType.COMPENSATORY_REST)
        && absenceRequest.getPerson().isTopQualification()) {
      int maxDays = (Integer) configurationManager
          .configValue(absenceRequest.getPerson().getOffice(),
          EpasParam.MAX_RECOVERY_DAYS_13, LocalDate.now().getYear());
      compensatoryRestAvailable = maxDays - compensatoryRestsUsed(absenceRequest.getPerson());

    }
    
    if (absenceRequest.getType().equals(AbsenceRequestType.VACATION_REQUEST)) {
      GroupAbsenceType vacationGroup =
          absenceComponentDao.groupAbsenceTypeByName(DefaultGroup.FERIE_CNR.name()).get();
      IWrapperPerson wperson = wrapperFactory.create(absenceRequest.getPerson());

      // La situazione ferie riusa la catena già calcolata, se è delle ferie alla stessa data
      for (Contract contract : wperson.orderedYearContracts(LocalDate.now().getYear())) {
        VacationSituation vacationSituation = absenceService.buildVacationSituation(contract,
            LocalDate.now().getYear(), vacationGroup, periodChain);
        vacationSituations.add(vacationSituation);
      }
    }
    boolean allDay = true;
    if (absenceForm.absenceTypeSelected != null 
        && absenceForm.absenceTypeSelected.getCode().equals("661M")) {
      allDay = false;
    }
    render(absenceRequest, insertReport, absenceForm, insertable, vacationSituations,
        compensatoryRestAvailable, retroactiveAbsence, periodChain, allDay, vacationDelayList, vacationDelayResidual);
  }

  /**
   * Salvataggio di una richiesta di assenza.
   */
  @PostOnly
  public static void save(@Required @Valid AbsenceRequest absenceRequest, 
      Integer hours, Integer minutes, boolean allDay, AbsenceType absenceType, String absenceCode) {

    log.debug("AbsenceRequest.startAt = {}, AbsenceRequest.endTo = {}", 
        absenceRequest.getStartAt(), absenceRequest.getEndTo());

    // Tramite il salvataggio si possono solo inserire nuove richieste.
    if (absenceRequest.isPersistent()) {
      forbidden();
    }

    notFoundIfNull(absenceRequest.getPerson());
    val currentPerson = Security.getUser().get().getPerson();
    if (currentPerson == null || !currentPerson.equals(absenceRequest.getPerson())) {
      if (!rules.check("AbsenceRequests.blank4OtherPerson", absenceRequest.getPerson())) {
        forbidden();
      }
    } else {
      absenceRequest.setPerson(currentPerson);
    }

    absenceRequestManager.initNewRequest(absenceRequest);
    absenceRequestManager.configure(absenceRequest);

    if (absenceRequest.getEndTo() == null) {
      absenceRequest.setEndTo(absenceRequest.getStartAt());
    }
    
    if (absenceRequest.getType().equals(AbsenceRequestType.PERSONAL_PERMISSION) 
        && absenceType.isAllDayPermitted()) {
      absenceRequest.setHours(null);
      absenceRequest.setMinutes(null);
    } else {
      absenceRequest.setHours(hours);
      if (minutes != null) {
        absenceRequest.setMinutes(minutes);
      } else {
        absenceRequest.setMinutes(0);
      }    
    }
    if (!absenceCode.isBlank()) {
      absenceRequest.setAbsenceCode(absenceCode);
    }
    // Le nuove richieste di proroga ferie sono sempre con il codice corrente: il codice non
    // dipende da quanto inviato dal form.
    if (absenceRequest.getType().equals(AbsenceRequestType.VACATION_DELAY_REQUEST)) {
      absenceRequest.setAbsenceCode(AbsenceRequestManager.VACATION_DELAY_CODE);
      validateVacationDelayRequest(absenceRequest, allDay);
    }

    // Una richiesta con un codice non valido il giorno di inizio non sarebbe approvabile (#749).
    if (absenceRequestManager.expiredCodeProblem(absenceRequest).isPresent()) {
      Validation.addError("absenceRequest.startAt", String.format(
          "Il codice %s non è valido il giorno di inizio della richiesta.",
          absenceRequest.getAbsenceCode()));
      response.status = 400;
      boolean insertable = false;
      flash.error(Web.msgHasErrors());
      AbsenceForm absenceForm = absenceRequestManager.buildAbsenceForm(absenceRequest);
      InsertReport insertReport =
          absenceRequestManager.simulateInsert(absenceRequest, absenceForm);
      PeriodChain periodChain = absenceService
          .residual(absenceRequest.getPerson(), absenceForm.groupSelected, LocalDate.now());
      render("@edit", absenceRequest, insertable, insertReport, absenceForm, periodChain,
          allDay);
    }

    // Le richieste di permesso personale devono essere inseribili per intero: i giorni oltre
    // il limite annuale non verrebbero inseriti all'approvazione della richiesta.
    if (absenceRequest.getType().equals(AbsenceRequestType.PERSONAL_PERMISSION)) {
      AbsenceForm absenceForm = absenceRequestManager.buildAbsenceForm(absenceRequest);
      InsertReport insertReport = 
          absenceRequestManager.simulateInsert(absenceRequest, absenceForm);
      if (absenceRequestManager.isPersonalPermissionNotFullyInsertable(
          absenceRequest, insertReport)) {
        Validation.addError("absenceRequest.endTo", PERSONAL_PERMISSION_NOT_INSERTABLE);
        response.status = 400;
        boolean insertable = false;
        PeriodChain periodChain = absenceService
            .residual(absenceRequest.getPerson(), absenceForm.groupSelected, LocalDate.now());
        render("@edit", absenceRequest, insertable, insertReport, absenceForm, periodChain,
            allDay);
      }
    }

    boolean isNewRequest = !absenceRequest.isPersistent();
    List<LocalDate> troubleDays = absenceRequestManager.getTroubleDays(absenceRequest);
    if (!troubleDays.isEmpty()) {
      absenceRequest.setNote(absenceRequestManager.generateNoteForShiftOrReperibility(troubleDays));
    }

    absenceRequest.save();

    // Avvia il flusso se necessario.
    if (isNewRequest || !absenceRequest.isFlowStarted()) {
      absenceRequestManager.executeEvent(absenceRequest, absenceRequest.getPerson(),
          AbsenceRequestEventType.STARTING_APPROVAL_FLOW, Optional.absent());
      
      //Nel caso si tratti di una "comunicazione" di assenza da parte di 
      //un livelli I-III e non sia necessaria nessuna autorizzazione, allora
      //si invia solo una notifica al responsabile sede e/o responsabile gruppo
      //(dipendente dalla configurazione)
      if (!generalSettingDao.generalSetting().isEnableAbsenceTopLevelAuthorization() 
          && absenceRequest.getPerson().isTopQualification() 
          && absenceRequest.getType().canBeInsertedByTopLevelWithoutApproval) {
        absenceRequestManager.topLevelSelfApproval(absenceRequest, absenceRequest.getPerson());
        notificationManager.sendEmailAbsenceNotification(absenceRequest);
      } else if (absenceRequest.getPerson().isSeatSupervisor() 
          || (absenceRequest.getPerson().isGroupManager()
          && !absenceRequest.isOfficeHeadApprovalForManagerRequired())) {
        approve(absenceRequest.id);
      } else {
        // invio la notifica al primo che deve validare la mia richiesta
        notificationManager.notificationAbsenceRequestPolicy(absenceRequest.getPerson().getUser(),
            absenceRequest, Crud.CREATE);
        // invio anche la mail
        notificationManager.sendEmailAbsenceRequestPolicy(absenceRequest.getPerson().getUser(),
            absenceRequest, true);
      }

    }
    flash.success("Operazione effettuata correttamente");

    AbsenceRequests.list(absenceRequest.getType());
  }

  // }

  /**
   * Ripete lato server, al salvataggio di una nuova richiesta di proroga ferie, i controlli che
   * edit fa nel riepilogo: ferie prorogabili ancora disponibili e sufficienti per i giorni
   * richiesti (contando anche le richieste in attesa), inizio nell'anno
   * VACATION_DELAY_USABLE_YEAR e date nel periodo di validità del codice. Se un controllo non
   * è superato mostra di nuovo il form con gli errori, senza salvare.
   */
  private static void validateVacationDelayRequest(AbsenceRequest absenceRequest,
      boolean allDay) {
    AbsenceType absenceType = absenceComponentDao
        .absenceTypeByCode(AbsenceRequestManager.VACATION_DELAY_CODE).get();
    VacationDelayStatus vacationDelay = vacationDelayStatus(absenceRequest.getPerson());
    boolean valid = validateAbsenceTypeValidity(absenceRequest, absenceType);
    if (vacationDelay.available() <= 0) {
      valid = false;
      Validation.addError("absenceRequest.startAt", String.format(
          "Non ci sono ferie %s da utilizzare.", AbsenceRequestManager.VACATION_DELAY_YEAR));
    }
    if (absenceRequest.getStartAt().getYear()
        != AbsenceRequestManager.VACATION_DELAY_USABLE_YEAR) {
      valid = false;
      Validation.addError("absenceRequest.startAt", String.format(
          "Le ferie %s prorogate si possono richiedere solo per i giorni dell'anno %s.",
          AbsenceRequestManager.VACATION_DELAY_YEAR,
          AbsenceRequestManager.VACATION_DELAY_USABLE_YEAR));
    }
    if (vacationDelay.available() > 0
        && !validateVacationDelayDays(absenceRequest, vacationDelay)) {
      valid = false;
    }
    if (valid) {
      return;
    }
    response.status = 400;
    boolean insertable = false;
    flash.error(Web.msgHasErrors());
    AbsenceForm absenceForm = absenceRequestManager.buildAbsenceForm(absenceRequest);
    InsertReport insertReport = absenceRequestManager.simulateInsert(absenceRequest, absenceForm);
    GroupAbsenceType vacationGroup = absenceComponentDao
        .groupAbsenceTypeByName(DefaultGroup.FERIE_CNR.name()).get();
    PeriodChain periodChain = absenceService
        .residual(absenceRequest.getPerson(), vacationGroup, LocalDate.now());
    List<VacationSituation> vacationSituations = vacationDelay.vacationSituations;
    List<Absence> vacationDelayList = vacationDelay.vacationDelayList;
    int vacationDelayResidual = vacationDelay.vacationDelayResidual;
    render("@edit", absenceRequest, insertable, insertReport, absenceForm, periodChain, allDay,
        vacationSituations, vacationDelayList, vacationDelayResidual);
  }

  /**
   * Metodo che "pulisce" la richiesta di assenza in caso di errori prima della conferma.
   *
   * @param type il tipo di richiesta di assenza
   */
  public static void flush(AbsenceRequestType type, long personId) {

    AbsenceRequest absenceRequest = new AbsenceRequest();
    absenceRequest.setType(type);
    Person person = personDao.getPersonById(personId);
    absenceRequest.setPerson(person);

    boolean persist = false;
    render("@edit", absenceRequest, persist);
  }

  /**
   * Metodo dispatcher che chiama il corretto metodo per approvare la richiesta.
   *
   * @param id l'id della richiesta da approvare
   */
  @PostOnly
  public static void approval(long id) {
    approve(id);
  }

  /**
   * Approva la richiesta. Non è un'azione: è chiamata anche dopo il salvataggio di una
   * richiesta che non richiede altre approvazioni, senza il redirect in GET che passerebbe
   * da approval.
   *
   * @param id l'id della richiesta da approvare
   */
  @Util
  static void approve(long id) {

    AbsenceRequest absenceRequest = AbsenceRequest.findById(id);
    notFoundIfNull(absenceRequest);
    User user = Security.getUser().get();
    if (!absenceRequestManager.isApprover(absenceRequest, user)) {
      forbidden();
    }

    Optional<String> vacationDelayProblem = vacationDelayApprovalProblem(absenceRequest);
    if (vacationDelayProblem.isPresent()) {
      flash.error(vacationDelayProblem.get());
      AbsenceRequests.listToApprove(absenceRequest.getType());
    }
    Optional<String> expiredCodeProblem = absenceRequestManager.expiredCodeProblem(absenceRequest);
    if (expiredCodeProblem.isPresent()) {
      flash.error(expiredCodeProblem.get());
      AbsenceRequests.listToApprove(absenceRequest.getType());
    }

    boolean approved = absenceRequestManager.approval(absenceRequest, user);

    if (approved) {

      notificationManager.sendEmailToUser(Optional.fromNullable(absenceRequest), 
          Optional.absent(), Optional.absent(), true);

      flash.success("Operazione conclusa correttamente");
    } else {
      flash.error("Problemi nel completare l'operazione contattare il supporto tecnico di ePAS.");
    }

    AbsenceRequests.listToApprove(absenceRequest.getType());

  }

  /**
   * Dispatcher che instrada al corretto metodo l'operazione da fare sulla richiesta a seconda dei
   * parametri.
   *
   * @param id l'id della richiesta di assenza
   */
  @PostOnly(confirmParam = "disapproval")
  public static void disapproval(long id, boolean disapproval, String reason) {
    AbsenceRequest absenceRequest = AbsenceRequest.findById(id);
    notFoundIfNull(absenceRequest);
    User user = Security.getUser().get();
    if (!absenceRequestManager.isApprover(absenceRequest, user)) {
      forbidden();
    }
    if (!disapproval) {
      disapproval = true;
      render(absenceRequest, disapproval);
    }
    final Person requester = absenceRequest.getPerson();
    if (absenceRequest.isManagerApprovalRequired() && absenceRequest.getManagerApproved() == null
        && user.isGroupManagerOf(requester)) {
      // caso di approvazione da parte del responsabile di gruppo.
      absenceRequestManager.managerDisapproval(id, reason);
    }
    if (absenceRequest.isAdministrativeApprovalRequired()
        && absenceRequest.getAdministrativeApproved() == null 
        && user.hasRolesOnOffice(requester.getOffice(), Role.PERSONNEL_ADMIN)) {
      // caso di approvazione da parte dell'amministratore del personale
      absenceRequestManager.personnelAdministratorDisapproval(id, reason);
    }

    if ((absenceRequest.isOfficeHeadApprovalRequired() 
          || absenceRequest.isOfficeHeadApprovalForManagerRequired())
        && absenceRequest.getOfficeHeadApproved() == null
        && absenceRequestManager.isSeatSupervisorFor(user, requester)) {
      log.info("Rifiuto da parte del responsabile di sede {} per {}", 
          user.getLabel(), absenceRequest);
      // caso di approvazione da parte del responsabile di sede
      absenceRequestManager.officeHeadDisapproval(id, reason);
    }
    notificationManager.sendEmailToUser(Optional.fromNullable(absenceRequest), 
        Optional.absent(), Optional.absent(), false);
    flash.error("Richiesta respinta");
    render("@show", absenceRequest, user);
  }


  /**
   * Form di modifica di una richiesta di assenza.
   *
   * @param id id della richiesta di assenza da modificare.
   */
  @PostOnly
  public static void delete(long id) {
    AbsenceRequest absenceRequest = AbsenceRequest.findById(id);
    notFoundIfNull(absenceRequest);
    rules.checkIfPermitted(absenceRequest);
    absenceRequestManager.executeEvent(absenceRequest, Security.getUser().get().getPerson(),
        AbsenceRequestEventType.DELETE, Optional.absent());
    flash.success(Web.msgDeleted(AbsenceRequest.class));
    // invio la notifica a chi doveva validare la mia richiesta
    notificationManager.notificationAbsenceRequestPolicy(absenceRequest.getPerson().getUser(),
        absenceRequest, Crud.DELETE);
    list(absenceRequest.getType());
  }

  /**
   * Mostra al template la richiesta.
   *
   * @param id l'id della richiesta da visualizzare
   */
  public static void show(long id, AbsenceRequestType type) {
    AbsenceRequest absenceRequest = AbsenceRequest.findById(id);
    notFoundIfNull(absenceRequest);
    rules.checkIfPermitted(absenceRequest);
    User user = Security.getUser().get();
    boolean disapproval = false;
    render(absenceRequest, type, user, disapproval);
  }
}