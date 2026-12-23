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
import com.google.common.base.Preconditions;
import com.google.common.base.Verify;
import common.security.PostOnly;
import common.security.SecurityRules;
import dao.GeneralSettingDao;
import dao.OfficeDao;
import dao.PersonDao;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import manager.PeriodManager;
import manager.PersonRecomputations;
import manager.configurations.ConfigurationDto;
import manager.configurations.ConfigurationManager;
import manager.configurations.EpasParam;
import manager.configurations.EpasParam.EpasParamCategory;
import manager.configurations.EpasParam.EpasParamValueType;
import manager.configurations.EpasParam.EpasParamValueType.IpList;
import manager.configurations.EpasParam.EpasParamValueType.LocalTimeInterval;
import manager.recaps.recomputation.RecomputeRecap;
import models.Attachment;
import models.Configuration;
import models.Office;
import models.Person;
import models.PersonConfiguration;
import models.base.IPropertyInPeriod;
import models.enumerate.AccountRole;
import models.enumerate.AttachmentType;
import org.joda.time.LocalDate;
import org.joda.time.LocalTime;
import org.joda.time.MonthDay;
import play.data.validation.Validation;
import play.db.jpa.Blob;
import play.libs.MimeTypes;
import play.mvc.Controller;
import play.mvc.With;

/**
 * Controller per la gestione delle configurazioni.
 */
@With({Resecure.class})
@Slf4j
public class Configurations extends Controller {

  @Inject
  static PersonDao personDao;
  @Inject
  static OfficeDao officeDao;
  @Inject
  static PersonRecomputations personRecomputations;
  @Inject
  static ConfigurationManager configurationManager;
  @Inject
  static PeriodManager periodManager;
  @Inject
  static SecurityRules rules;
  @Inject
  static GeneralSettingDao generalSettingDao;

  /**
   * Aggiunta al messaggio di salvataggio quando il ricalcolo delle persone avviene dopo la
   * richiesta (#732).
   */
  private static String recomputationMessage(int persons) {
    if (persons == 0) {
      return "";
    }
    return String.format(" Il ricalcolo delle giornate e dei riepiloghi %s è in corso e può "
        + "richiedere alcuni minuti: il suo stato è nella pagina dei parametri della sede.",
        persons == 1 ? "della persona" : "di " + persons + " persone");
  }

  private static IPropertyInPeriod compute(IPropertyInPeriod configuration, EpasParam epasParam,
      ConfigurationDto configurationDto) {

    IPropertyInPeriod newConfiguration = null;

    if (epasParam.isGeneral()) {
      configurationDto.validityBegin = null;
      configurationDto.validityEnd = null;
    }
    if (epasParam.isYearly()) {
      configurationDto.validityBegin = configurationManager
          .targetYearBegin(configuration.getOwner(), configurationDto.validityYear);
      if (!configurationDto.toTheEnd) {
        configurationDto.validityEnd = configurationManager
            .targetYearEnd(configuration.getOwner(), configurationDto.validityYear);
      }
      if (configurationDto.validityBegin == null) {
        Validation.addError("configurationDto.validityYear", "anno non ammesso.");
      }
    }
    if (epasParam.isPeriodic()) {
      //validazione periodo
      if (epasParam.equals(EpasParam.AGILE_WORK_MONTHLY_LIMIT)) {
        // Il limite è mensile: il periodo deve coprire mesi interi
        if (configurationDto.validityBegin != null
            && configurationDto.validityBegin.getDayOfMonth() != 1) {
          Validation.addError("configurationDto.validityBegin",
              "deve essere il primo giorno del mese.");
        }
        if (configurationDto.validityEnd != null
            && !configurationDto.validityEnd.equals(
                configurationDto.validityEnd.dayOfMonth().withMaximumValue())) {
          Validation.addError("configurationDto.validityEnd",
              "deve essere l'ultimo giorno del mese.");
        }
      }
    }
    if (Validation.hasErrors()) {
      return newConfiguration;
    }

    if (epasParam.epasParamValueType.equals(EpasParamValueType.BOOLEAN)) {
      if (configurationDto.booleanNewValue == null) {
        Validation.addError("configurationDto.booleanNewValue", "valore non valido.");
      } else {
        newConfiguration = configurationManager.updateBoolean(epasParam,
            configuration.getOwner(), configurationDto.booleanNewValue,
            Optional.fromNullable(configurationDto.validityBegin),
            Optional.fromNullable(configurationDto.validityEnd), false);
      }
    }
    if (epasParam.epasParamValueType.equals(EpasParamValueType.INTEGER)) {
      // Per il limite personale di lavoro agile il valore vuoto indica il limite standard
      boolean emptyAllowed = epasParam.equals(EpasParam.AGILE_WORK_MONTHLY_LIMIT);
      if ((configurationDto.integerNewValue == null && !emptyAllowed)
          || (configurationDto.integerNewValue != null && emptyAllowed
              && configurationDto.integerNewValue < 0)) {
        Validation.addError("configurationDto.integerNewValue", "valore non valido.");
      } else {
        newConfiguration = configurationManager.updateInteger(epasParam,
            configuration.getOwner(), configurationDto.integerNewValue,
            Optional.fromNullable(configurationDto.validityBegin),
            Optional.fromNullable(configurationDto.validityEnd), false);
      }
    }
    if (epasParam.epasParamValueType.equals(EpasParamValueType.IP_LIST)) {
      if (configurationDto.stringNewValue != null) {
        IpList ipList = (IpList) EpasParamValueType.parseValue(
            epasParam.epasParamValueType, configurationDto.stringNewValue);
        List<String> invalidAddresses = ipList.invalidAddresses();
        if (!invalidAddresses.isEmpty()) {
          Validation.addError("configurationDto.stringNewValue",
              "indirizzi IP non validi: " + String.join(", ", invalidAddresses) + ".");
        } else {
          newConfiguration = configurationManager.updateIpList(epasParam,
              configuration.getOwner(), ipList.ipList,
              Optional.fromNullable(configurationDto.validityBegin),
              Optional.fromNullable(configurationDto.validityEnd), false);
        }
      } else {
        Validation.addError("configurationDto.stringNewValue", "valore non valido.");
      }
    }
    if (epasParam.epasParamValueType.equals(EpasParamValueType.LOCALDATE)) {
      if (configurationDto.localdateNewValue == null) {
        Validation.addError("configurationDto.localdateNewValue", "valore non valido.");
      } else {
        newConfiguration = configurationManager.updateLocalDate(epasParam,
            configuration.getOwner(), configurationDto.localdateNewValue,
            Optional.fromNullable(configurationDto.validityBegin),
            Optional.fromNullable(configurationDto.validityEnd), false);
      }
    }
    if (epasParam.epasParamValueType.equals(EpasParamValueType.EMAIL)) {
      if (configurationDto.stringNewValue != null) {
        // TODO: validazione sulla email
        newConfiguration = configurationManager.updateEmail(epasParam,
            configuration.getOwner(), configurationDto.stringNewValue,
            Optional.fromNullable(configurationDto.validityBegin),
            Optional.fromNullable(configurationDto.validityEnd), false);
      } else {
        Validation.addError("configurationDto.stringNewValue", "valore non valido.");
      }
    }
    if (epasParam.epasParamValueType.equals(EpasParamValueType.DAY_MONTH)) {
      MonthDay dayMonth = (MonthDay) EpasParamValueType
          .parseValue(EpasParamValueType.DAY_MONTH, configurationDto.stringNewValue);
      if (dayMonth != null) {
        newConfiguration = configurationManager.updateDayMonth(epasParam,
            configuration.getOwner(), dayMonth.getDayOfMonth(), dayMonth.getMonthOfYear(),
            Optional.fromNullable(configurationDto.validityBegin),
            Optional.fromNullable(configurationDto.validityEnd), false);

      } else {
        Validation.addError("configurationDto.stringNewValue", "valore non valido.");
      }
    }
    if (epasParam.epasParamValueType.equals(EpasParamValueType.MONTH)) {
      if (configurationDto.integerNewValue == null || configurationDto.integerNewValue < 0
          || configurationDto.integerNewValue > 12) {
        Validation.addError("configurationDto.integerNewValue", "valore non valido.");
      } else {
        newConfiguration = configurationManager.updateMonth(epasParam,
            configuration.getOwner(), configurationDto.integerNewValue,
            Optional.fromNullable(configurationDto.validityBegin),
            Optional.fromNullable(configurationDto.validityEnd), false);
      }
    }
    if (epasParam.epasParamValueType.equals(EpasParamValueType.LOCALTIME)) {
      LocalTime localtime = (LocalTime) EpasParamValueType
          .parseValue(EpasParamValueType.LOCALTIME, configurationDto.stringNewValue);
      if (localtime != null) {
        newConfiguration = configurationManager.updateLocalTime(epasParam,
            configuration.getOwner(), localtime,
            Optional.fromNullable(configurationDto.validityBegin),
            Optional.fromNullable(configurationDto.validityEnd), false);
      } else {
        Validation.addError("configurationDto.stringNewValue", "valore non valido.");
      }
    }
    if (epasParam.epasParamValueType.equals(EpasParamValueType.LOCALTIME_INTERVAL)) {
      LocalTimeInterval localtimeInterval = (LocalTimeInterval) EpasParamValueType
          .parseValue(EpasParamValueType.LOCALTIME_INTERVAL, configurationDto.stringNewValue);
      if (localtimeInterval != null) {
        newConfiguration = configurationManager.updateLocalTimeInterval(epasParam,
            configuration.getOwner(), localtimeInterval.from, localtimeInterval.to,
            Optional.fromNullable(configurationDto.validityBegin),
            Optional.fromNullable(configurationDto.validityEnd), false);
      } else {
        Validation.addError("configurationDto.stringNewValue",
            "valore non valido. Formato accettato HH:mm-HH:mm");
      }
    }
    if (epasParam.epasParamValueType.equals(EpasParamValueType.ENUM)) {
      if (configurationDto.blockTypeNewValue == null) {
        Validation.addError("configurationDto.blockTypeNewValue", "valore non valido.");
      } else {
        newConfiguration = configurationManager.updateEnum(epasParam,
            configuration.getOwner(), configurationDto.blockTypeNewValue,
            Optional.fromNullable(configurationDto.validityBegin),
            Optional.fromNullable(configurationDto.validityEnd), false);
      }
    }

    return newConfiguration;
  }

  /**
   * Visualizzazioine nuova gestione configurazione.
   *
   * @param officeId l'id della sede di cui visualizzare le configurazioni.
   */
  public static void show(Long officeId, EpasParamCategory paramCategory) {

    final Office office = officeDao.getOfficeById(officeId);
    notFoundIfNull(office);

    rules.checkIfPermitted(office);
    
    if (paramCategory == null) {
      paramCategory = EpasParam.EpasParamCategory.GENERAL;
    }

    // I parametri nascosti hanno un valore fisso o non sono più una scelta della sede (#742).
    final List<Configuration> configurations = configurationManager
        .getOfficeConfigurationsByDate(office, LocalDate.now()).stream()
        .filter(conf -> !conf.getEpasParam().isHidden())
        .collect(Collectors.toList());

    final List<Configuration> generals = configurations.stream()
        .filter(conf -> conf.getEpasParam().category == EpasParam.EpasParamCategory.GENERAL)
        .collect(Collectors.toList());

    final List<Configuration> yearlies = configurations.stream()
        .filter(conf -> conf.getEpasParam().category == EpasParam.EpasParamCategory.YEARLY)
        .collect(Collectors.toList());

    final List<Configuration> periodics = configurations.stream()
        .filter(conf -> conf.getEpasParam().category == EpasParam.EpasParamCategory.PERIODIC)
        .collect(Collectors.toList());

    final List<Configuration> autocertifications = configurations.stream()
        .filter(conf -> conf.getEpasParam().category 
            == EpasParam.EpasParamCategory.AUTOCERTIFICATION)
        .collect(Collectors.toList());

    List<Configuration> flows = configurations.stream()
        .filter(conf -> conf.getEpasParam().category == EpasParam.EpasParamCategory.FLOWS)
        .collect(Collectors.toList());
    
    if (!generalSettingDao.generalSetting().isEnableAbsenceTopLevelAuthorization()) {
      flows = flows.stream().filter(conf -> 
          !conf.getEpasParam().equals(EpasParam
              .COMPENSATORY_REST_REQUEST_I_III_MANAGER_APPROVAL_REQUIRED) 
          && !conf.getEpasParam().equals(EpasParam
              .COMPENSATORY_REST_REQUEST_I_III_OFFICE_HEAD_APPROVAL_REQUIRED) 
          && !conf.getEpasParam().equals(EpasParam
              .VACATION_REQUEST_I_III_MANAGER_APPROVAL_REQUIRED) 
          && !conf.getEpasParam().equals(EpasParam
              .VACATION_REQUEST_I_III_OFFICE_HEAD_APPROVAL_REQUIRED))
        .collect(Collectors.toList());
    } else {
      flows = flows.stream().filter(conf -> 
          !conf.getEpasParam().equals(EpasParam.ABSENCE_TOP_LEVEL_GROUP_MANAGER_NOTIFICATION) 
          && !conf.getEpasParam().equals(EpasParam
              .ABSENCE_TOP_LEVEL_OFFICE_HEAD_NOTIFICATION) 
          && !conf.getEpasParam().equals(EpasParam
              .ABSENCE_TOP_LEVEL_OF_GROUP_MANAGER_OFFICE_HEAD_NOTIFICATION))
        .collect(Collectors.toList());
    }
    final List<Configuration> competenceFlows = configurations.stream()
        .filter(conf -> conf.getEpasParam().category 
            == EpasParam.EpasParamCategory.COMPETENCE_FLOWS)
        .collect(Collectors.toList());
    
    final List<Configuration> informationFlows = configurations.stream()
        .filter(conf -> conf.getEpasParam().category 
            == EpasParam.EpasParamCategory.INFORMATION_FLOWS)
        .collect(Collectors.toList());
   
    
    // id relativo all'allegato di autorizzazione per l'attivazione dell'autocertificazione
    java.util.Optional<Configuration> target = autocertifications.stream()
        .filter(conf -> conf.getEpasParam().equals(EpasParam.TR_AUTOCERTIFICATION) 
            && conf.getFieldValue().equals("false")).findFirst();
    boolean stampingsAutocertification = true;
    if (target.isPresent()) {
      autocertifications.remove(target.get());
      stampingsAutocertification = false;
    }
    final Attachment autocert = office.getAttachments().stream()
        .filter(
            attachment -> attachment.getType() == AttachmentType.TR_AUTOCERTIFICATION).findFirst()
        .orElse(null);


    final long recomputing = PersonRecomputations.recomputingCount(office.getPersons());
    render(office, paramCategory, generals, yearlies, periodics, stampingsAutocertification,
        autocertifications, autocert, flows, competenceFlows, informationFlows, recomputing);

  }

  /**
   * Per gli utenti che non sono amministratori di sistema l'inizio della validità di un
   * parametro periodico della sede non può essere precedente al primo gennaio dell'anno
   * precedente (#731): una data più vecchia farebbe ricalcolare anni di dati per tutta la sede.
   *
   * @param configurationDto i dati della modifica
   */
  private static void checkValidityBeginLimit(ConfigurationDto configurationDto) {
    LocalDate limit = validityBeginLimit();
    if (limit != null && configurationDto.validityBegin != null
        && configurationDto.validityBegin.isBefore(limit)) {
      Validation.addError("configurationDto.validityBegin",
          "non può essere precedente al " + limit.toString("dd/MM/yyyy") + ".");
    }
  }

  /**
   * L'inizio più vecchio ammesso per la validità di un parametro periodico della sede per
   * l'utente corrente.
   *
   * @return il primo gennaio dell'anno precedente, null per gli amministratori di sistema.
   */
  private static LocalDate validityBeginLimit() {
    if (isSystemAdmin()) {
      return null;
    }
    return ConfigurationManager.minValidityBegin(LocalDate.now());
  }

  /**
   * Indica se l'utente corrente è un amministratore di sistema (sviluppatore o amministratore).
   */
  private static boolean isSystemAdmin() {
    return Security.getUser().get().hasAccountRoles(AccountRole.DEVELOPER, AccountRole.ADMIN);
  }

  /**
   * Aggiunge al riepilogo il costo del ricalcolo della sede: persone e giornate coinvolte.
   *
   * @param recomputeRecap il riepilogo del ricalcolo
   * @param office la sede
   */
  private static void setRecomputationCost(RecomputeRecap recomputeRecap, Office office) {
    if (!recomputeRecap.needRecomputation || recomputeRecap.epasParam.recomputationTypes.isEmpty()
        || recomputeRecap.recomputeFrom == null || !recomputeRecap.recomputeTo.isPresent()) {
      return;
    }
    recomputeRecap.persons = personDao.countActiveInInterval(office,
        recomputeRecap.recomputeFrom, recomputeRecap.recomputeTo.get());
    recomputeRecap.personDays = recomputeRecap.persons * recomputeRecap.days;
    recomputeRecap.longRecomputation =
        recomputeRecap.recomputeFrom.isBefore(LocalDate.now().minusYears(1));
  }

  /**
   * L'inizio della validità da suggerire nella pagina di conferma, al posto di quello scelto,
   * quando il ricalcolo parte da prima del mese corrente.
   *
   * @param epasParam il parametro
   * @param configurationDto i dati della modifica
   * @param recomputeRecap il riepilogo del ricalcolo
   * @return la data da suggerire, null se non c'è un'alternativa più recente.
   */
  private static LocalDate suggestedBegin(EpasParam epasParam,
      ConfigurationDto configurationDto, RecomputeRecap recomputeRecap) {
    if (!epasParam.isPeriodic() || epasParam.recomputationTypes.isEmpty()
        || !recomputeRecap.needRecomputation) {
      return null;
    }
    LocalDate suggested = ConfigurationManager.proposedValidityBegin(
        configurationDto.validityBegin, configurationDto.validityEnd, LocalDate.now());
    if (suggested == null || suggested.equals(configurationDto.validityBegin)) {
      return null;
    }
    return suggested;
  }

  /**
   * Edit del parametro di configurazione.
   *
   * @param configurationId l'id della configurazione da editare.
   */
  public static void edit(Long configurationId) {

    Configuration configuration = Configuration.findById(configurationId);
    notFoundIfNull(configuration);
    rules.checkIfPermitted(configuration);

    ConfigurationDto configurationDto = new ConfigurationDto(configuration.getEpasParam(),
        configuration.getBeginDate(), configuration.calculatedEnd(),
        configurationManager.parseValue(
            configuration.getEpasParam(), configuration.getFieldValue()));
    if (configuration.getEpasParam().isPeriodic()) {
      configurationDto.validityBegin = ConfigurationManager.proposedValidityBegin(
          configuration.getBeginDate(), configuration.calculatedEnd(), LocalDate.now());
    }
    LocalDate validityBeginLimit = validityBeginLimit();

    render(configuration, configurationDto, validityBeginLimit);
  }

  /**
   * Modifica la configurazione.
   *
   * @param configuration    la configurazione da modificare.
   * @param configurationDto l'oggetto contenente la nuova configurazione.
   * @param confirmed        se siamo nel caso della conferma o no.
   */
  @PostOnly
  public static void update(Configuration configuration,
      ConfigurationDto configurationDto, boolean confirmed) {

    notFoundIfNull(configuration);
    notFoundIfNull(configuration.getOffice());

    rules.checkIfPermitted(configuration);

    if (configuration.getEpasParam().isPeriodic()) {
      checkValidityBeginLimit(configurationDto);
    }

    Configuration newConfiguration = (Configuration) compute(configuration,
        configuration.getEpasParam(), configurationDto);

    if (Validation.hasErrors()) {
      response.status = 400;
      log.warn("validation errors: {}", validation.errorsMap());
      LocalDate validityBeginLimit = validityBeginLimit();
      render("@edit", configuration, configurationDto, validityBeginLimit);
    }

    Verify.verifyNotNull(newConfiguration);

    List<IPropertyInPeriod> periodRecaps = periodManager.updatePeriods(newConfiguration, false);
    RecomputeRecap recomputeRecap =
        periodManager.buildRecap(configuration.getOffice().getBeginDate(),
            Optional.fromNullable(LocalDate.now()),
            periodRecaps, Optional.<LocalDate>absent());
    recomputeRecap.epasParam = configuration.getEpasParam();

    if (!confirmed) {
      setRecomputationCost(recomputeRecap, configuration.getOffice());
      LocalDate suggestedBegin = suggestedBegin(configuration.getEpasParam(), configurationDto,
          recomputeRecap);

      response.status = 400;
      confirmed = true;
      render("@edit", confirmed, recomputeRecap, configuration, configurationDto,
          suggestedBegin);
    }

    periodManager.updatePeriods(newConfiguration, true);

    final int persons = personRecomputations.recomputePersons(configuration.getOffice(),
        configuration.getEpasParam().recomputationTypes, recomputeRecap.recomputeFrom);

    flash.success("Parametro aggiornato correttamente." + recomputationMessage(persons));
    
    show(configuration.getOffice().id, configuration.getEpasParam().category);
  }

  /**
   * Visualizzazioine nuova gestione configurazione.
   *
   * @param personId l'id della persona di cui vedere la configurazione.
   */
  public static void personShow(Long personId) {

    Person person = personDao.getPersonById(personId);
    notFoundIfNull(person);

    rules.checkIfPermitted(person.getOffice());

    List<PersonConfiguration> currentConfiguration = configurationManager
        .getPersonConfigurationsByDate(person, LocalDate.now());

    // Del limite personale di lavoro agile sono mostrati tutti i periodi (passati e futuri)
    List<PersonConfiguration> agileWorkLimitPeriods = person.getPersonConfigurations().stream()
        .filter(pc -> pc.getEpasParam() == EpasParam.AGILE_WORK_MONTHLY_LIMIT)
        .sorted(Comparator.comparing(PersonConfiguration::getBeginDate))
        .collect(Collectors.toList());

    render(person, currentConfiguration, agileWorkLimitPeriods);
  }

  /**
   * Edit del parametro di configurazione.
   *
   * @param configurationId l'id della configurazione della persona da editare.
   */
  public static void personEdit(Long configurationId) {

    PersonConfiguration configuration = PersonConfiguration.findById(configurationId);
    notFoundIfNull(configuration);
    rules.checkIfPermitted(configuration.getPerson().getOffice());
    if (!configurationManager.isEditableBy(configuration, Security.getUser().get())) {
      forbidden();
    }

    ConfigurationDto configurationDto = new ConfigurationDto(configuration.getEpasParam(),
        configuration.getBeginDate(), configuration.calculatedEnd(),
        configurationManager.parseValue(
            configuration.getEpasParam(), configuration.getFieldValue()));

    LocalDate currentMonthBegin = LocalDate.now().dayOfMonth().withMinimumValue();
    LocalDate rowBegin = configuration.getBeginDate();
    boolean futurePeriod = rowBegin != null && rowBegin.getDayOfMonth() == 1
        && rowBegin.isAfter(currentMonthBegin);
    if (configuration.getEpasParam().equals(EpasParam.AGILE_WORK_MONTHLY_LIMIT)
        && !futurePeriod) {
      // Il periodo deve iniziare il primo giorno di un mese: per un periodo già iniziato
      // si propone il mese corrente, o il primo mese intero dopo l'attivazione della persona.
      // Per un periodo futuro si mantiene il suo inizio.
      LocalDate begin = currentMonthBegin;
      LocalDate personBegin = configuration.getPerson().getBeginDate();
      if (personBegin != null && begin.isBefore(personBegin)) {
        begin = personBegin.getDayOfMonth() == 1
            ? personBegin : personBegin.plusMonths(1).dayOfMonth().withMinimumValue();
      }
      configurationDto.validityBegin = begin;
    } else if (configuration.getEpasParam().isPeriodic()) {
      configurationDto.validityBegin = ConfigurationManager.proposedValidityBegin(
          rowBegin, configuration.calculatedEnd(), LocalDate.now());
    }

    render(configuration, configurationDto);
  }

  /**
   * Modifica la configurazione della persona.
   *
   * @param configurationId  l'id della configurazione della persona da modificare.
   * @param configurationDto l'oggetto contenente la configurazione nuova.
   * @param confirmed        se siamo nello stato di conferma delle operazioni.
   */
  @PostOnly
  public static void personUpdate(Long configurationId,
      ConfigurationDto configurationDto, boolean confirmed) {

    // La configurazione è ricaricata per id: i suoi campi (persona, parametro) non devono
    // poter essere modificati dai parametri della richiesta
    PersonConfiguration configuration = PersonConfiguration.findById(configurationId);
    notFoundIfNull(configuration);
    notFoundIfNull(configuration.getPerson());
    notFoundIfNull(configuration.getPerson().getOffice());

    rules.checkIfPermitted(configuration.getPerson().getOffice());
    if (!configurationManager.isEditableBy(configuration, Security.getUser().get())) {
      forbidden();
    }
    
    // Per i parametri periodici possono esistere più periodi con date di inizio diverse
    if (!configuration.getEpasParam().isPeriodic()
        && !configuration.getBeginDate().isEqual(configuration.getPerson().getBeginDate())) {
      flash.error("La data di inizio della configurazione (%s) e la data di attivazione della persona (%s) sono diverse. "
          + "Modificare la data di attivazione della persona nei dati anagrafici per procedere con la modifica di questo parametro.", 
          configuration.getBeginDate(), configuration.getPerson().getBeginDate());
      personShow(configuration.getPerson().id);
    }

    PersonConfiguration newConfiguration = (PersonConfiguration) compute(configuration,
        configuration.getEpasParam(), configurationDto);

    if (Validation.hasErrors()) {
      response.status = 400;
      log.warn("validation errors: {}", validation.errorsMap());

      render("@personEdit", configuration, configurationDto);
    }

    Verify.verifyNotNull(newConfiguration);

    List<IPropertyInPeriod> periodRecaps = periodManager.updatePeriods(newConfiguration, false);
    RecomputeRecap recomputeRecap =
        periodManager.buildRecap(configuration.getPerson().getBeginDate(),
            Optional.fromNullable(LocalDate.now()),
            periodRecaps, Optional.<LocalDate>absent());
    recomputeRecap.epasParam = configuration.getEpasParam();

    if (!confirmed) {

      response.status = 400;
      confirmed = true;
      render("@personEdit", confirmed, recomputeRecap, configuration, configurationDto);
    }

    if (configuration.getEpasParam().equals(EpasParam.OFF_SITE_STAMPING)
        && !(Boolean) configurationManager.configValue(configuration.getPerson().getOffice(),
        EpasParam.WORKING_OFF_SITE)) {
      response.status = 400;
      flash.error("Prima abilitare la timbratura per lavoro fuori sede per i dipendenti "
          + "tra i parametri della sede.");
      personShow(configuration.getPerson().id);
    }

    periodManager.updatePeriods(newConfiguration, true);

    final int persons = personRecomputations.recomputePersons(configuration.getPerson(),
        configuration.getEpasParam().recomputationTypes, recomputeRecap.recomputeFrom);

    flash.success("Parametro aggiornato correttamente." + recomputationMessage(persons));

    personShow(configuration.getPerson().id);
  }

  /**
   * Aggiorna il file allegato.
   *
   * @param officeId id dell'ufficio a cui associare l'allegato.
   * @param file file allegato.
   * @throws FileNotFoundException in casi di problemi con il file allegato.
   */
  @PostOnly
  public static void uploadAttachment(Long officeId, File file) throws FileNotFoundException {

    final Office office = officeDao.getOfficeById(officeId);

    Preconditions.checkState(office.isPersistent());
    Preconditions.checkNotNull(file);

    rules.checkIfPermitted(office);

    final Attachment attachment = new Attachment();

    attachment.setFilename(file.getName());
    attachment.setType(AttachmentType.TR_AUTOCERTIFICATION);
    Blob blob = new Blob();
    blob.set(new FileInputStream(file), MimeTypes.getContentType(file.getName()));
    attachment.setFile(blob);
    attachment.setOffice(office);
    attachment.save();

    show(officeId, EpasParam.EpasParamCategory.AUTOCERTIFICATION);
  }

  /**
   * Permette di rimuovere l'allegato all'autocertificazione per le timbrature.
   *
   * @param attachmentId l'identificativo dell'allegato da rimuovere
   */
  @PostOnly
  public static void removeAttachment(Long attachmentId) {

    final Attachment attachment = Attachment.findById(attachmentId);

    notFoundIfNull(attachment);

    rules.checkIfPermitted(attachment);

    final Long officeId = attachment.getOffice().id;

    attachment.delete();

    show(officeId, EpasParam.EpasParamCategory.AUTOCERTIFICATION);
  }

  /**
   * Ritorna l'allegato con identificativo attachmentId.
   *
   * @param attachmentId l'identificativo dell'allegato da ritornare
   */
  public static void getAttachment(Long attachmentId) {

    final Attachment attachment = Attachment.findById(attachmentId);

    notFoundIfNull(attachment);

    rules.checkIfPermitted(attachment);

    renderBinary(attachment.getFile().get(), attachment.getFilename(), false);
  }

  @PostOnly
  public static void copyConfiguration(Office sourceOffice, Office destinationOffice) {
    Preconditions.checkNotNull(sourceOffice);
    Preconditions.checkNotNull(destinationOffice);
    
    rules.checkIfPermitted(sourceOffice);
    rules.checkIfPermitted(destinationOffice);
    
    List<Configuration> sourceConfiguration = sourceOffice.getConfigurations();
    List<String> skipped = new ArrayList<>();
    int persons = 0;
    for (Configuration conf : sourceConfiguration) {
      
      ConfigurationDto dto = new ConfigurationDto(conf.getEpasParam(), conf.getBeginDate(), conf.getEndDate(), configurationManager.parseValue(
          conf.getEpasParam(), conf.getFieldValue()));
      
      Configuration newConfiguration = (Configuration) compute(conf,
          conf.getEpasParam(), dto);
      if (newConfiguration == null) {
        // Valore che non supera la validazione (ad esempio indirizzi IP non validi): il
        // parametro non si copia e gli errori non devono bloccare i parametri successivi
        log.warn("Configurazione {} della sede {} non copiata: {}", conf.getEpasParam(),
            sourceOffice, Validation.errors());
        skipped.add(conf.getEpasParam().name());
        Validation.clear();
        continue;
      }
      
      List<IPropertyInPeriod> periodRecaps = periodManager.updatePeriods(newConfiguration, false);
 
      RecomputeRecap recomputeRecap =
          periodManager.buildRecap(destinationOffice.getBeginDate(),
              Optional.fromNullable(LocalDate.now()),
              periodRecaps, Optional.<LocalDate>absent());
      recomputeRecap.epasParam = conf.getEpasParam();
      
      periodManager.updatePeriods(newConfiguration, true);

      persons = Math.max(persons, personRecomputations.recomputePersons(destinationOffice,
          conf.getEpasParam().recomputationTypes, recomputeRecap.recomputeFrom));
    }
    if (skipped.isEmpty()) {
      flash.success("Configurazione aggiornata per la sede %s." + recomputationMessage(persons),
          destinationOffice);
    } else {
      flash.error("Configurazione aggiornata per la sede %s." + recomputationMessage(persons)
          + " Non sono stati copiati i parametri con valori "
          + "non ammessi: %s", destinationOffice, String.join(", ", skipped));
    }
    Administration.utilities();
  }
}