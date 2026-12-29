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

package manager.services.absences;

import com.google.common.base.Optional;
import com.google.common.base.Verify;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import com.google.gdata.util.common.base.Preconditions;
import controllers.Security;
import dao.GeneralSettingDao;
import dao.PersonChildrenDao;
import dao.absences.AbsenceComponentDao;
import it.cnr.iit.epas.DateUtility;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import javax.inject.Inject;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import manager.AbsenceManager;
import manager.PersonDayManager;
import manager.SecureManager;
import manager.configurations.ConfigurationManager;
import manager.configurations.EpasParam;
import manager.flows.AbsenceRequestManager;
import manager.response.AbsenceInsertReport;
import manager.response.AbsencesResponse;
import manager.services.absences.errors.AbsenceError;
import manager.services.absences.errors.CriticalError;
import manager.services.absences.model.AbsencePeriod;
import manager.services.absences.model.DayInPeriod;
import manager.services.absences.model.DayInPeriod.TemplateRow;
import manager.services.absences.model.FetchedAbsences;
import manager.services.absences.model.PeriodChain;
import manager.services.absences.model.Scanner;
import manager.services.absences.model.ServiceFactories;
import manager.services.absences.model.VacationSituation;
import manager.services.absences.model.VacationSituation.VacationSummary;
import manager.services.absences.model.VacationSituation.VacationSummary.TypeSummary;
import manager.services.absences.model.VacationSituation.VacationSituationCached;
import manager.services.absences.model.VacationSituation.VacationSummaryCached;
import models.Contract;
import models.Office;
import models.Person;
import models.PersonChildren;
import models.User;
import models.absences.Absence;
import models.absences.AbsenceTrouble.AbsenceProblem;
import models.absences.AbsenceType;
import models.absences.CategoryGroupAbsenceType;
import models.absences.CategoryTab;
import models.absences.GroupAbsenceType;
import models.absences.GroupAbsenceType.GroupAbsenceTypePattern;
import models.absences.InitializationGroup;
import models.absences.JustifiedType;
import models.absences.JustifiedType.JustifiedTypeName;
import models.absences.definitions.DefaultGroup;
import models.base.IPropertiesInPeriodOwner;
import org.joda.time.DateTime;
import org.joda.time.LocalDate;
import org.joda.time.MonthDay;
import org.joda.time.Seconds;
import play.cache.Cache;

/**
 * Interfaccia epas per il componente assenze. le richieste via form.
 *
 * @author Alessandro Martelli
 */
@Slf4j
public class AbsenceService {

  private final AbsenceEngineUtility absenceEngineUtility;
  private final AbsenceComponentDao absenceComponentDao;
  private final PersonChildrenDao personChildrenDao;
  private final ServiceFactories serviceFactories;
  private final EnumAllineator enumAllineator;
  private final ConfigurationManager confManager;
  private final SecureManager secureManager;
  private final ConfigurationManager configurationManager;
  private final GeneralSettingDao generalSettingDao;

  /**
   * Costruttore injection.
   *
   * @param absenceEngineUtility injected
   * @param serviceFactories injected
   * @param absenceComponentDao injected
   * @param personChildrenDao injected
   */
  @Inject
  public AbsenceService(ConfigurationManager configurationManager,
      AbsenceEngineUtility absenceEngineUtility, ServiceFactories serviceFactories,
      AbsenceComponentDao absenceComponentDao, PersonChildrenDao personChildrenDao,
      ConfigurationManager confManager, SecureManager secureManager,
      EnumAllineator enumAllineator, GeneralSettingDao generalSettingDao) {
    this.configurationManager = configurationManager;
    this.generalSettingDao = generalSettingDao;
    this.absenceEngineUtility = absenceEngineUtility;
    this.serviceFactories = serviceFactories;
    this.absenceComponentDao = absenceComponentDao;
    this.personChildrenDao = personChildrenDao;
    this.confManager = confManager;
    this.secureManager = secureManager;
    this.enumAllineator = enumAllineator;
  }

  /**
   * La absenceForm utile alla lista delle categorie abilitate per la persona alla data, ordinate
   * per priorità. Se groupAbsenceType è presente imposta il gruppo come selezionato.
   *
   * @param person persona
   * @param date data
   * @param groupAbsenceType gruppo selezionato
   * @return absenceForm.
   */
  public AbsenceForm buildForCategorySwitch(Person person, LocalDate date,
      GroupAbsenceType groupAbsenceType) {

    if (groupAbsenceType == null || !groupAbsenceType.isPersistent()) {
      groupAbsenceType =
          absenceComponentDao.categoriesByPriority().get(0).getGroupAbsenceTypes()
          .iterator().next();
    }

    AbsenceForm form = buildAbsenceForm(person, date, null, null, null, groupAbsenceType, true,
        null, null, null, null, true, false);

    return form;
  }


  /**
   * Genera la form di inserimento assenza.
   *
   * @param person person
   * @param from data inizio
   * @param categoryTab tab
   * @param to data fine
   * @param groupAbsenceType gruppo
   * @param switchGroup se passa a nuovo gruppo
   * @param absenceType tipo assenza
   * @param justifiedType giustificativo
   * @param hours ore
   * @param minutes minuti
   * @param readOnly se richiesta sola lettura
   * @return form
   */
  public AbsenceForm buildAbsenceForm(Person person, LocalDate from, CategoryTab categoryTab, // tab
      LocalDate to, LocalDate recoveryDate, GroupAbsenceType groupAbsenceType, boolean switchGroup,
      AbsenceType absenceType, JustifiedType justifiedType, // reconf
      Integer hours, Integer minutes, boolean readOnly, boolean fromWorkFlow) {

    // clean entities
    if (groupAbsenceType == null || !groupAbsenceType.isPersistent()) {
      groupAbsenceType = null;
      switchGroup = true;
    }
    if (justifiedType == null || !justifiedType.isPersistent()) {
      justifiedType = null;
    }
    if (absenceType == null || !absenceType.isPersistent()) {
      absenceType = null;
    }
    if (categoryTab == null || !categoryTab.isPersistent()) {
      categoryTab = null;
    }

    // TODO: in base al parametro passato al metodo verifico come popolare la lista dei
    // groupsPermitted
    List<GroupAbsenceType> groupsPermitted = Lists.newArrayList();
    if (fromWorkFlow) {
      // provengo dal flusso di approvazione ferie/permessi
      groupsPermitted = groupsPermittedFlow();
    } else {
      // iter normale di inserimento assenze
      groupsPermitted = groupsPermitted(person, from, readOnly);
    }

    if (groupAbsenceType != null) {
      Verify.verify(groupsPermitted.contains(groupAbsenceType));
      categoryTab = groupAbsenceType.getCategory().getTab();
    } else {
      if (categoryTab != null) {
        // il primo gruppo della tab, per priorità, fra quelli permessi, preferendo quelli con
        // codici prendibili alla data (#745)
        final List<GroupAbsenceType> permitted = groupsPermitted;
        List<GroupAbsenceType> groupsInTab = categoryTab.getCategoryGroupAbsenceTypes().stream()
            .sorted(Comparator.comparing(CategoryGroupAbsenceType::getPriority))
            .flatMap(category -> category.orderedGroupsInCategory(true).stream())
            .filter(permitted::contains)
            .collect(Collectors.toList());
        groupAbsenceType = firstTakable(groupsInTab, from);
        Verify.verifyNotNull(groupAbsenceType);
      } else {
        // selezionare missione?
        for (GroupAbsenceType group : groupsPermitted) {
          if (group.getName().equals(DefaultGroup.MISSIONE_GIORNALIERA.name())) {
            groupAbsenceType = group;
            break;
          }
        }
        if (groupAbsenceType == null) {
          groupAbsenceType = firstTakable(groupsPermitted, from);
        }
        categoryTab = groupAbsenceType.getCategory().getTab();
      }
    }

    if (switchGroup) {
      absenceType = null;
      justifiedType = null;
      hours = null;
      minutes = null;
    }

    // Errore grave
    Verify.verifyNotNull(groupAbsenceType);

    // TODO: Preconditions se groupAbsenceType presente verificare che permesso per la persona

    return new AbsenceForm(person, from, to, recoveryDate, groupAbsenceType, absenceType,
        justifiedType, hours, minutes, groupsPermitted, absenceComponentDao, absenceEngineUtility);
  }

  /**
   * Il primo gruppo con codici prendibili alla data o, se nessuno ne ha, il primo gruppo.
   */
  private static GroupAbsenceType firstTakable(List<GroupAbsenceType> groups, LocalDate date) {
    return groups.stream().filter(group -> AbsenceForm.hasTakableCodes(group, date))
        .findFirst().orElse(groups.isEmpty() ? null : groups.get(0));
  }

  /**
   * Effettua la simulazione dell'inserimento. Genera il report di inserimento. Senza il campo note.
   *
   */
  public InsertReport insert(Person person, GroupAbsenceType groupAbsenceType, LocalDate from,
      LocalDate to, AbsenceType absenceType, JustifiedType justifiedType, Integer hours,
      Integer minutes, boolean forceInsert, AbsenceManager absenceManager) {
    return insert(person, groupAbsenceType, from, to, absenceType, justifiedType, hours, minutes, forceInsert, absenceManager, Optional.absent());
  }

  /**
   * Effettua la simulazione dell'inserimento. Genera il report di inserimento.
   *
   * @param person person
   * @param groupAbsenceType gruppo
   * @param from data inizio
   * @param to data fine
   * @param absenceType tipo assenza
   * @param justifiedType giustificativo
   * @param hours ore
   * @param minutes minuti
   * @param absenceManager absenceManager inject (circular dependency)
   * @return insert report
   */
  public InsertReport insert(Person person, GroupAbsenceType groupAbsenceType, LocalDate from,
      LocalDate to, AbsenceType absenceType, JustifiedType justifiedType, Integer hours,
      Integer minutes, boolean forceInsert, AbsenceManager absenceManager, Optional<String> note) {

    if ((from != null && from.isBefore(from.minusMonths(6)))
        || (to != null && to.isAfter(from.plusMonths(6)))) {
      log.warn("ATTENZIONE effettuo la simulazione di inserimento delle assenze di {} "
          + "a partire da {} fino a {}. Il periodo è molto lungo, potrebbe compromettere "
          + "le presentazioni del sistema.",
          person.getFullname(), from, to);
    }

    // Inserimento forzato (nessun controllo)
    if (forceInsert) {
      Preconditions.checkNotNull(absenceType);
      return forceInsert(person, from, to, absenceType, justifiedType, hours, minutes);
    }

    if (groupAbsenceType.getPattern().equals(GroupAbsenceTypePattern.compensatoryRestCnr)) {
      InsertReport insertReport =
          temporaryInsertCompensatoryRest(person, groupAbsenceType, from, to, null, absenceManager);
      return insertReport;
    }

    List<PeriodChain> chains = Lists.newArrayList();
    List<Absence> previousInserts = Lists.newArrayList();
    List<CriticalError> criticalErrors = Lists.newArrayList();
    LocalDate currentDate = from;
    Integer specifiedMinutes = absenceEngineUtility.getMinutes(hours, minutes);
    long start = System.currentTimeMillis();
    log.trace("inizio creazione catena periodi, person = {}, from = {}, to = {}", 
        person.getFullname(), from, to);
    
    List<PersonChildren> orderedChildren = personChildrenDao.getAllPersonChildren(person);
    List<Contract> fetchedContracts = person.getContracts(); // TODO: fetch
    List<InitializationGroup> initializationGroups =
        absenceComponentDao.personInitializationGroups(person);
    // Le catene dei giorni dell'intervallo rileggerebbero le stesse assenze (#712)
    final FetchedAbsences fetchedAbsences = new FetchedAbsences();

    while (true) {

      // Preparare l'assenza da inserire
      Absence absenceToInsert = new Absence();
      absenceToInsert.date = currentDate;
      absenceToInsert.setAbsenceType(absenceType);
      absenceToInsert.setJustifiedType(justifiedType);
      absenceToInsert.setNote(note.orNull());
      if (specifiedMinutes != null) {
        absenceToInsert.setJustifiedMinutes(specifiedMinutes);
      }

      PeriodChain periodChain =
          serviceFactories.buildPeriodChain(person, groupAbsenceType, currentDate, previousInserts,
              absenceToInsert, orderedChildren, fetchedContracts, initializationGroups,
              fetchedAbsences);

      criticalErrors.addAll(periodChain.criticalErrors());

      chains.add(periodChain);

      if (to == null) {
        break;
      }
      currentDate = currentDate.plusDays(1);
      if (currentDate.isAfter(to)) {
        break;
      }
    }
    log.trace("fine creazione catena periodi in {} millsecondi. Person = {}, from = {}, to = {}", 
        person.getFullname(), from, to, System.currentTimeMillis() - start);

    return buildInsertReport(chains, criticalErrors);

  }

  /**
   * Costruisce il report per l'inserimento.
   *
   * @param chains catene con gli inserimenti.
   * @param criticalErrors errori critici.
   * @return insert report
   */
  private InsertReport buildInsertReport(List<PeriodChain> chains,
      List<CriticalError> criticalErrors) {

    InsertReport insertReport = new InsertReport();

    // Se una catena contiene errori critici il report è vuoto.
    if (!criticalErrors.isEmpty()) {
      insertReport.criticalErrors = criticalErrors;
      return insertReport;
    }

    // Gli esiti sotto forma di template rows
    List<TemplateRow> insertTemplateRows = Lists.newArrayList();
    // Prelevato una sola volta: dentro i cicli comporterebbe una query per ogni giorno
    // di ogni periodo, con tempi molto lunghi per i gruppi con storico esteso.
    final JustifiedType nothingJustifiedType =
        absenceComponentDao.getOrBuildJustifiedType(JustifiedTypeName.nothing);
    for (PeriodChain periodChain : chains) {

      // caso particolare di errore figli: figlio mancante o codice di una fascia di età
      // diversa da quella del figlio alla data.
      if (periodChain.childIsMissing() || codeOutOfChildAge(periodChain)) {
        TemplateRow templateRow = new TemplateRow();
        templateRow.date = periodChain.date;
        templateRow.absenceErrors
            .add(AbsenceError.builder().absenceProblem(AbsenceProblem.NoChildExist).build());
        insertTemplateRows.add(templateRow);
        continue;
      }

      AbsencePeriod failurePeriod = failurePeriod(periodChain);
      for (AbsencePeriod absencePeriod : periodChain.periods) {
        boolean addResult = false;
        // Aggiungo il risultato in caso di fallimento per il solo periodo del fallimento
        if (periodChain.successPeriodInsert == null && absencePeriod.equals(failurePeriod)) {
          addResult = true;
        }
        // Aggiungo il risultato in caso di successo per il solo periodo di successo
        if (periodChain.successPeriodInsert != null
            && periodChain.successPeriodInsert.equals(absencePeriod)) {
          addResult = true;
        }
        if (addResult) {
          for (DayInPeriod dayInPeriod : absencePeriod.daysInPeriod.values()) {
            insertTemplateRows.addAll(dayInPeriod.templateRowsForInsert(nothingJustifiedType));
          }
        }
      }
    }
    insertReport.insertTemplateRows = insertTemplateRows;

    for (TemplateRow templateRow : insertReport.insertTemplateRows) {
      if (templateRow.usableColumn) {
        insertReport.usableColumn = true;
      }
      if (templateRow.complationColumn) {
        insertReport.complationColumn = true;
      }
    }

    // le assenze da persistere
    for (PeriodChain periodChain : chains) {
      if (periodChain.successPeriodInsert != null) {
        insertReport.absencesToPersist.add(periodChain.successPeriodInsert.attemptedInsertAbsence);
      }
    }

    return insertReport;
  }

  /**
   * Il periodo di cui mostrare l'esito di un inserimento fallito: l'ultimo periodo in cui
   * l'assenza è stata presa (es. oltre il limite), altrimenti l'ultimo periodo della catena.
   */
  private AbsencePeriod failurePeriod(PeriodChain periodChain) {
    AbsencePeriod failurePeriod = periodChain.lastPeriod();
    for (AbsencePeriod absencePeriod : periodChain.periods) {
      Absence attempted = absencePeriod.attemptedInsertAbsence;
      if (attempted == null) {
        continue;
      }
      DayInPeriod dayInPeriod = absencePeriod.daysInPeriod.get(attempted.getAbsenceDate());
      if (dayInPeriod != null && dayInPeriod.containTakenAbsence(attempted)) {
        failurePeriod = absencePeriod;
      }
    }
    return failurePeriod;
  }

  /**
   * Se in una catena di periodi figlio il codice da inserire non appartiene a nessuno dei
   * periodi validi alla data (es. il 12 quando il figlio ha già 3 anni).
   */
  private boolean codeOutOfChildAge(PeriodChain periodChain) {
    if (periodChain.successPeriodInsert != null || periodChain.periods.isEmpty()
        || !periodChain.groupAbsenceType.getPeriodType().isChildPeriod()) {
      return false;
    }
    for (AbsencePeriod absencePeriod : periodChain.periods) {
      Absence attempted = absencePeriod.attemptedInsertAbsence;
      if (attempted == null || attempted.getAbsenceType() == null) {
        return false;
      }
      AbsenceType type = attempted.getAbsenceType();
      if (absencePeriod.isTakable() && (absencePeriod.takableCodes.contains(type)
          || absencePeriod.takenCodes.contains(type))) {
        return false;
      }
      if (absencePeriod.isComplation() && (absencePeriod.complationCodes.contains(type)
          || absencePeriod.replacingTimes.containsKey(type))) {
        return false;
      }
    }
    return true;
  }

  /**
   * Effettua la simulazione dell'inserimento forzato. Genera il report di inserimento.
   *
   * @param person person
   * @param from data inizio
   * @param to data fine
   * @param absenceType tipo assenza
   * @param justifiedType giustificativo
   * @param hours ore
   * @param minutes minuti
   * @return insert report
   */
  public InsertReport forceInsert(Person person, LocalDate from, LocalDate to,
      AbsenceType absenceType, JustifiedType justifiedType, Integer hours, Integer minutes) {
    InsertReport insertReport = new InsertReport();

    Integer specifiedMinutes = absenceEngineUtility.getMinutes(hours, minutes);
    LocalDate currentDate = from;

    while (true) {

      // Preparare l'assenza da inserire
      Absence absenceToInsert = new Absence();
      absenceToInsert.date = currentDate;
      absenceToInsert.setAbsenceType(absenceType);
      absenceToInsert.setJustifiedType(justifiedType);
      if (specifiedMinutes != null) {
        absenceToInsert.setJustifiedMinutes(specifiedMinutes);
      }

      insertReport.absencesToPersist.add(absenceToInsert);

      TemplateRow templateRow = new TemplateRow();
      templateRow.absence = absenceToInsert;
      templateRow.date = currentDate;
      templateRow.absenceWarnings.add(AbsenceError.builder().absence(absenceToInsert)
          .absenceProblem(AbsenceProblem.ForceInsert).build());
      insertReport.insertTemplateRows.add(templateRow);

      if (to == null) {
        break;
      }
      currentDate = currentDate.plusDays(1);
      if (currentDate.isAfter(to)) {
        break;
      }
    }

    return insertReport;
  }


  /**
   * Esegue lo scanning delle assenze della persona a partire dalla data passata come parametro per
   * verificarne la correttezza. Gli errori riscontrati vengono persistiti all'assenza.
   *
   * <p>
   * Microservices Questo metodo dovrebbe avere una person dove sono fetchate tutte le informazioni
   * per i calcoli non mantenute del componente assenze:
   * </p>
   * I Contratti / Tempi a lavoro / Piani ferie I Figli Le Altre Tutele
   *
   * @param person persona
   * @param from data inizio
   */
  public Scanner scanner(Person person, LocalDate from) {

    log.debug("Lanciata procedura scan assenze person={}, from={}", person.fullName(), from);

    List<Absence> absencesToScan =
        absenceComponentDao.orderedAbsences(person, from, null, Sets.newHashSet());
    List<PersonChildren> orderedChildren = personChildrenDao.getAllPersonChildren(person);
    List<Contract> fetchedContracts = person.getContracts(); // TODO: fetch
    List<InitializationGroup> initializationGroups =
        absenceComponentDao.personInitializationGroups(person);

    Scanner absenceScan = serviceFactories.buildScanInstance(person, from, absencesToScan,
        orderedChildren, fetchedContracts, initializationGroups);

    // scan dei gruppi
    log.info("Chiamata la scan delle assenze per {} a partire dalla data {}", person, from);

    absenceScan.scan();

    return absenceScan;

  }

  /**
   * Calcola la situazione residuale per la persona per quel gruppo alla data.
   *
   * @param person persona
   * @param groupAbsenceType gruppo
   * @param date data
   * @return situazione (sotto forma di periodChain)
   */
  public PeriodChain residual(Person person, GroupAbsenceType groupAbsenceType, LocalDate date) {

    if (date == null) {
      date = LocalDate.now();
    }

    List<PersonChildren> orderedChildren = personChildrenDao.getAllPersonChildren(person);
    List<Contract> fetchedContracts = person.getContracts(); // TODO: fetch
    List<InitializationGroup> initializationGroups =
        absenceComponentDao.personInitializationGroups(person);

    PeriodChain periodChain = serviceFactories.buildPeriodChain(person, groupAbsenceType, date,
        Lists.newArrayList(), null, orderedChildren, fetchedContracts, initializationGroups);

    return periodChain;

  }

  /**
   * Ritorna la lista dei gruppi di assenza abilitati per il flusso di approvazione.
   *
   * @return la lista dei gruppi di assenza abilitati per il flusso di approvazione.
   */
  public List<GroupAbsenceType> groupsPermittedFlow() {
    List<GroupAbsenceType> groupsPermitted = Lists.newArrayList();
    final GroupAbsenceType vacation =
        absenceComponentDao.groupAbsenceTypeByName(DefaultGroup.FERIE_CNR.name()).get();
    final GroupAbsenceType compensatory =
        absenceComponentDao.groupAbsenceTypeByName(DefaultGroup.RIPOSI_CNR.name()).get();
    final GroupAbsenceType permissions =
        absenceComponentDao.groupAbsenceTypeByName(DefaultGroup.G_661.name()).get();
    groupsPermitted.add(vacation);
    groupsPermitted.add(compensatory);
    groupsPermitted.add(permissions);

    // Tutti i gruppi di proroga ferie definiti, non solo quello corrente del flusso: le
    // richieste fatte con il codice di un anno precedente (es. 31_2024) devono restare
    // approvabili con il gruppo del loro anno.
    for (DefaultGroup defaultGroup : DefaultGroup.values()) {
      if (defaultGroup.name().startsWith(AbsenceRequestManager.VACATION_DELAY_GROUP_PREFIX)) {
        absenceComponentDao.groupAbsenceTypeByName(defaultGroup.name())
            .toJavaUtil().ifPresent(groupsPermitted::add);
      }
    }
    return groupsPermitted;
  }

  /**
   * I gruppi con quei nomi, letti con una sola query e indicizzati per nome.
   */
  private Map<String, GroupAbsenceType> groupsByName(DefaultGroup... defaultGroups) {
    final List<String> names = Lists.newArrayList();
    for (DefaultGroup defaultGroup : defaultGroups) {
      names.add(defaultGroup.name());
    }
    final Map<String, GroupAbsenceType> groups = Maps.newHashMap();
    for (GroupAbsenceType group : absenceComponentDao.groupsAbsenceTypeByName(names)) {
      groups.put(group.getName(), group);
    }
    return groups;
  }

  /**
   * Il gruppo letto con {@link #groupsByName(DefaultGroup...)}: come con la lettura del singolo
   * gruppo, se manca è un errore.
   */
  private static GroupAbsenceType specialGroup(Map<String, GroupAbsenceType> groups,
      DefaultGroup defaultGroup) {
    return Optional.fromNullable(groups.get(defaultGroup.name())).get();
  }

  /**
   * I gruppi su cui l'utente collegato ha i diritti per la persona passata. A seconda che la
   * richista avvenga in lettura. o in scrittura.
   *
   * @param person persona
   * @param date il giorno delle assenze: contano i diritti sulla sede di afferenza in quel giorno
   * @param readOnly sola lettura
   * @return list la lista dei gruppi di assenza abilitati per la persona.
   */
  public List<GroupAbsenceType> groupsPermitted(Person person, LocalDate date,
      boolean readOnly) {
    List<GroupAbsenceType> groupsPermitted = absenceComponentDao.allGroupAbsenceType(false);
    log.debug("Configurazione groupsPermitted, readOnly = {}, groupsPermitted = {}", readOnly,
        groupsPermitted);
    if (readOnly) {
      return groupsPermitted;
    }

    // Fetch special groups, con una sola query (#712)
    final Map<String, GroupAbsenceType> specialGroups = groupsByName(
        DefaultGroup.FERIE_CNR_DIPENDENTI, DefaultGroup.RIPOSI_CNR_DIPENDENTI,
        DefaultGroup.LAVORO_FUORI_SEDE, DefaultGroup.TELELAVORO,
        DefaultGroup.TELELAVORO_RICERCATORI_TECNOLOGI, DefaultGroup.G_19_DIPENDENTI,
        DefaultGroup.G_19_DIPENDENTIM, DefaultGroup.G_26_DIPENDENTI,
        DefaultGroup.G_STUDIO_DIPENDENTI, DefaultGroup.G_COVID19, DefaultGroup.G_LAGILE,
        DefaultGroup.G_OA_DIPENDENTI, DefaultGroup.G_18_PARENTI_DIPENDENTI,
        DefaultGroup.G_18_PARENTI_DIPENDENTIM, DefaultGroup.G_182_PARENTI_DIPENDENTI,
        DefaultGroup.G_182_PARENTI_DIPENDENTIM, DefaultGroup.G_183_PARENTI_DIPENDENTI,
        DefaultGroup.G_183_PARENTI_DIPENDENTIM, DefaultGroup.G_631_DIPENDENTI, DefaultGroup.G_39LA,
        DefaultGroup.G_SMART, DefaultGroup.G_21P, DefaultGroup.G_21P2, DefaultGroup.G_632,
        DefaultGroup.G_633);
    final GroupAbsenceType employeeVacation =
        specialGroup(specialGroups, DefaultGroup.FERIE_CNR_DIPENDENTI);
    final GroupAbsenceType employeeCompensatory =
        specialGroup(specialGroups, DefaultGroup.RIPOSI_CNR_DIPENDENTI);
    final GroupAbsenceType employeeOffseat =
        specialGroup(specialGroups, DefaultGroup.LAVORO_FUORI_SEDE);
    final GroupAbsenceType telework = specialGroup(specialGroups, DefaultGroup.TELELAVORO);
    final GroupAbsenceType teleworkResearcher =
        specialGroup(specialGroups, DefaultGroup.TELELAVORO_RICERCATORI_TECNOLOGI);
    final GroupAbsenceType disabledPersonAbsence =
        specialGroup(specialGroups, DefaultGroup.G_19_DIPENDENTI);
    final GroupAbsenceType disabledPersonAbsenceHourly =
        specialGroup(specialGroups, DefaultGroup.G_19_DIPENDENTIM);
    final GroupAbsenceType disabledPersonAbsenceTwoHours =
        specialGroup(specialGroups, DefaultGroup.G_26_DIPENDENTI);
    final GroupAbsenceType rightToStudy =
        specialGroup(specialGroups, DefaultGroup.G_STUDIO_DIPENDENTI);
    final GroupAbsenceType covid19 = specialGroup(specialGroups, DefaultGroup.G_COVID19);
    final GroupAbsenceType lagile = specialGroup(specialGroups, DefaultGroup.G_LAGILE);
    final GroupAbsenceType additionalHours =
        specialGroup(specialGroups, DefaultGroup.G_OA_DIPENDENTI);
    final GroupAbsenceType disabledRelativeAbsence =
        specialGroup(specialGroups, DefaultGroup.G_18_PARENTI_DIPENDENTI);
    final GroupAbsenceType disabledRelativeAbsenceHourly =
        specialGroup(specialGroups, DefaultGroup.G_18_PARENTI_DIPENDENTIM);
    final GroupAbsenceType secondDisabledRelativeAbsence =
        specialGroup(specialGroups, DefaultGroup.G_182_PARENTI_DIPENDENTI);
    final GroupAbsenceType secondDisabledRelativeAbsenceHourly =
        specialGroup(specialGroups, DefaultGroup.G_182_PARENTI_DIPENDENTIM);
    final GroupAbsenceType thirdDisabledRelativeAbsence =
        specialGroup(specialGroups, DefaultGroup.G_183_PARENTI_DIPENDENTI);
    final GroupAbsenceType thirdDisabledRelativeAbsenceHourly =
        specialGroup(specialGroups, DefaultGroup.G_183_PARENTI_DIPENDENTIM);
    final GroupAbsenceType medicalExams =
        specialGroup(specialGroups, DefaultGroup.G_631_DIPENDENTI);
    final GroupAbsenceType cod39LA = specialGroup(specialGroups, DefaultGroup.G_39LA);
    final GroupAbsenceType smart = specialGroup(specialGroups, DefaultGroup.G_SMART);
    final GroupAbsenceType parentalLeaveForFathers =
        specialGroup(specialGroups, DefaultGroup.G_21P);
    final GroupAbsenceType parentalLeaveTwinsForFathers =
        specialGroup(specialGroups, DefaultGroup.G_21P2);
    final GroupAbsenceType rareDiseasesPermit = specialGroup(specialGroups, DefaultGroup.G_632);
    final GroupAbsenceType childRareDiseasesPermit =
        specialGroup(specialGroups, DefaultGroup.G_633);

    final User currentUser = Security.getUser().get();
    // dopo un trasferimento ogni sede gestisce i giorni di propria afferenza
    final Office office = person.getOfficeAtOrCurrent(date);

    final Set<Office> officesWriteAllowed = secureManager.officesWriteAllowed(currentUser);
    final boolean officeWriteAdmin = officesWriteAllowed.contains(office);

    log.debug("officeWriteAdmin = {}, officeWriteAllowed = {}", officeWriteAdmin,
        officesWriteAllowed);

    // Utente di sistema o amministratore della persona
    if (currentUser.isSystemUser() || officeWriteAdmin) {
      groupsPermitted.remove(employeeVacation);
      groupsPermitted.remove(employeeOffseat);
      groupsPermitted.remove(employeeCompensatory);
      groupsPermitted.remove(disabledPersonAbsence);
      groupsPermitted.remove(disabledPersonAbsenceHourly);
      groupsPermitted.remove(disabledPersonAbsenceTwoHours);
      groupsPermitted.remove(rightToStudy);
      for (AbsenceType abt : covid19.getCategory().getAbsenceTypes()) {
        if (abt.isExpired()) {
          groupsPermitted.remove(covid19);
        }
      }
      groupsPermitted.remove(medicalExams);
      groupsPermitted.remove(disabledRelativeAbsence);
      groupsPermitted.remove(additionalHours);
      groupsPermitted.remove(secondDisabledRelativeAbsence);
      groupsPermitted.remove(secondDisabledRelativeAbsenceHourly);
      groupsPermitted.remove(thirdDisabledRelativeAbsence);
      groupsPermitted.remove(thirdDisabledRelativeAbsenceHourly);
      if (!isSmartworkingAvailable(smart)) {
        groupsPermitted.remove(smart);
      }
      if (!enabled(person, 
          EpasParam.ENABLE_632_CODE)) {
        groupsPermitted.remove(rareDiseasesPermit);
      }
      if (!enabled(person, 
          EpasParam.ENABLE_633_CODE)) {
        groupsPermitted.remove(childRareDiseasesPermit);
      }
      return groupsPermitted;
    }

    // Persona stessa non autoamministrata
    if (currentUser.getPerson().equals(person) && !officeWriteAdmin) {

      log.debug("configurazione gruppi per persona, officeWriteAdmin = {}", officeWriteAdmin);
      // vedere le configurazioni
      groupsPermitted = Lists.newArrayList();
      
      if (enabled(office,
          EpasParam.PEOPLE_ALLOWED_INSERT_MEDICAL_EXAM)) {
        groupsPermitted.add(medicalExams);
      }

      if (enabled(office, EpasParam.WORKING_OFF_SITE)
          && enabled(person,
              EpasParam.OFF_SITE_ABSENCE_WITH_CONVENTION)) {
        groupsPermitted.add(employeeOffseat);
      }

      if (enabled(person, EpasParam.TELEWORK)) {
        groupsPermitted.add(telework);
      }
      
      if (enabled(person, 
          EpasParam.ENABLE_TELEWORK_STAMPINGS_FOR_WORKTIME)) {
        groupsPermitted.add(teleworkResearcher);
      }

      if (enabled(person, EpasParam.DISABLED_PERSON_PERMISSION)) {
        groupsPermitted.add(disabledPersonAbsence);
        groupsPermitted.add(disabledPersonAbsenceHourly);
        groupsPermitted.add(disabledPersonAbsenceTwoHours);
      }

      if (enabled(person, EpasParam.RIGHT_TO_STUDY)) {
        groupsPermitted.add(rightToStudy);
      }

      if (enabled(person, EpasParam.COVID_19)) {
        groupsPermitted.add(covid19);
      }
      
      if (enabled(person, EpasParam.AGILE_WORK)) {
        groupsPermitted.add(lagile);
      }

      if (enabled(person, EpasParam.ADDITIONAL_HOURS)) {
        groupsPermitted.add(additionalHours);
      }

      if (enabled(person, EpasParam.DISABLED_RELATIVE_PERMISSION)) {
        groupsPermitted.add(disabledRelativeAbsence);
        groupsPermitted.add(disabledRelativeAbsenceHourly);
        if (enabled(person, 
            EpasParam.SECOND_DISABLED_RELATIVE_PERMISSION)) {
          groupsPermitted.add(secondDisabledRelativeAbsence);
          groupsPermitted.add(secondDisabledRelativeAbsenceHourly);
          if (enabled(person, EpasParam.THIRD_DISABLED_RELATIVE_PERMISSION)) {
            groupsPermitted.add(thirdDisabledRelativeAbsence);
            groupsPermitted.add(thirdDisabledRelativeAbsenceHourly);
          }
        }
      }
      
      if (enabled(person, EpasParam.PARENTAL_LEAVE_AND_CHILD_ILLNESS)) {
        List<GroupAbsenceType> groups = 
            absenceComponentDao.groupsAbsenceTypeByName(namesOfChildGroups());
        groupsPermitted.addAll(groups);
      }
      
      if (enabled(person, 
          EpasParam.AGILE_WORK_OR_DISABLED_PEOPLE_ASSISTANCE)) {
        groupsPermitted.add(cod39LA);
      }
      
      // come per gli amministratori: anche con il parametro attivo, solo dove l'opzione
      // generale è attiva e il codice non è scaduto (#742)
      if (enabled(person, EpasParam.SMARTWORKING) && isSmartworkingAvailable(smart)) {
        groupsPermitted.add(smart);
      }
      
      if (enabled(person, EpasParam.PARENTAL_LEAVE_FOR_FATHERS)) {
        groupsPermitted.add(parentalLeaveForFathers);
        groupsPermitted.add(parentalLeaveTwinsForFathers);
        groupsPermitted.addAll(absenceComponentDao.groupsAbsenceTypeByName(
            Lists.newArrayList(DefaultGroup.G_212P.name(), DefaultGroup.G_213P.name())));
      }

      log.debug("groupPermitted = {}", groupsPermitted);
      return groupsPermitted;
    }

    return Lists.newArrayList();
  }
  
  private List<String> namesOfChildGroups() {
    List<String> names = Lists.newArrayList();
    names.add(DefaultGroup.G_23.name());
    names.add(DefaultGroup.G_25.name());
    names.add(DefaultGroup.G_25A.name());
    names.add(DefaultGroup.G_232.name());
    names.add(DefaultGroup.G_233.name());
    names.add(DefaultGroup.G_234.name());
    names.add(DefaultGroup.G_252.name());
    names.add(DefaultGroup.G_253.name());
    names.add(DefaultGroup.G_254.name());
    names.add(DefaultGroup.G_252A.name());
    names.add(DefaultGroup.G_253A.name());
    names.add(DefaultGroup.G_254A.name());
    names.add(DefaultGroup.G_235.name());
    names.add(DefaultGroup.G_255.name());
    names.add(DefaultGroup.G_255A.name());
    names.add(DefaultGroup.G_25S.name());
    names.add(DefaultGroup.G_252S.name());
    names.add(DefaultGroup.G_24PROV.name());
    names.add(DefaultGroup.G_242PROV.name());
    names.add(DefaultGroup.G_243PROV.name());
    names.add(DefaultGroup.G_244PROV.name());
    names.add(DefaultGroup.G_245PROV.name());
    names.add(DefaultGroup.MALATTIA_FIGLIO_1.name());
    names.add(DefaultGroup.MALATTIA_FIGLIO_2.name());
    names.add(DefaultGroup.MALATTIA_FIGLIO_3.name());
    names.add(DefaultGroup.MALATTIA_FIGLIO_4.name());
    names.add(DefaultGroup.MALATTIA_FIGLIO_5.name());
    names.add(DefaultGroup.MALATTIA_FIGLIO_1_14.name());
    names.add(DefaultGroup.MALATTIA_FIGLIO_1_13.name());
    names.add(DefaultGroup.MALATTIA_FIGLIO_2_14.name());
    names.add(DefaultGroup.MALATTIA_FIGLIO_2_13.name());
    names.add(DefaultGroup.MALATTIA_FIGLIO_3_14.name());
    names.add(DefaultGroup.MALATTIA_FIGLIO_3_13.name());
    names.add(DefaultGroup.MALATTIA_FIGLIO_4_14.name());
    names.add(DefaultGroup.MALATTIA_FIGLIO_4_13.name());
    names.add(DefaultGroup.MALATTIA_FIGLIO_5_14.name());
    names.add(DefaultGroup.MALATTIA_FIGLIO_5_13.name());
    names.add(DefaultGroup.G_25P.name());

    return names;
  }

  @Deprecated
  private InsertReport temporaryInsertCompensatoryRest(Person person,
      GroupAbsenceType groupAbsenceType, LocalDate from, LocalDate to, AbsenceType absenceType,
      AbsenceManager absenceManager) {

    if (absenceType == null || !absenceType.isPersistent()) {
      absenceType = absenceComponentDao.absenceTypeByCode("91").get();
    }

    return insertReportFromOldReport(
        absenceManager.insertAbsenceSimulation(person, from, Optional.fromNullable(to), absenceType,
            Optional.absent(), Optional.absent(), Optional.absent()),
        groupAbsenceType);

  }

  @Deprecated
  private InsertReport insertReportFromOldReport(AbsenceInsertReport absenceInsertReport,
      GroupAbsenceType groupAbsenceType) {

    InsertReport insertReport = new InsertReport();

    for (AbsencesResponse absenceResponse : absenceInsertReport.getAbsences()) {

      if (absenceResponse.isInsertSucceeded()) {
        TemplateRow templateRow = new TemplateRow();
        templateRow.date = absenceResponse.getDate();
        templateRow.absence = absenceResponse.getAbsenceAdded();
        templateRow.groupAbsenceType = groupAbsenceType;
        insertReport.insertTemplateRows.add(templateRow);
        insertReport.absencesToPersist.add(templateRow.absence);
        if (PersonDayManager.isAbsenceIncompatibleWithReperibility(templateRow.absence)
            && absenceResponse.isDayInReperibility()) {
          templateRow.absenceWarnings.add(AbsenceError.builder().absence(templateRow.absence)
              .absenceProblem(AbsenceProblem.InReperibility).build());
        }
        if (absenceResponse.isDayInShift()) {
          templateRow.absenceWarnings.add(AbsenceError.builder().absence(templateRow.absence)
              .absenceProblem(AbsenceProblem.InShift).build());
        }
        continue;
      }
      TemplateRow templateRow = new TemplateRow();
      templateRow.date = absenceResponse.getDate();
      templateRow.absence = absenceResponse.getAbsenceInError();
      if (absenceResponse.isHoliday()) {
        templateRow.absenceErrors
            .add(AbsenceError.builder().absence(absenceResponse.getAbsenceAdded())
                .absenceProblem(AbsenceProblem.NotOnHoliday).build());
      } 
      if (!absenceResponse.getWarning().isEmpty()) {
        templateRow.absenceErrors.add(AbsenceError.builder()
            .absence(absenceResponse.getAbsenceAdded())
            .absenceProblem(AbsenceProblem.MinimumTimeViolated).build());
      } else {
        templateRow.absenceErrors
            .add(AbsenceError.builder().absence(absenceResponse.getAbsenceAdded())
                .absenceProblem(AbsenceProblem.LimitExceeded).build());
      }
      insertReport.insertTemplateRows.add(templateRow);
    }

    if (absenceInsertReport.getAbsences().isEmpty()) {
      insertReport.warningsPreviousVersion = absenceInsertReport.getWarnings();
    }

    return insertReport;
  }

  /**
   * Report con le informazioni derivante da un inserimento assenza.
   */
  @ToString
  public static class InsertReport {

    public List<CriticalError> criticalErrors = Lists.newArrayList();
    public List<TemplateRow> insertTemplateRows = Lists.newArrayList();
    public boolean usableColumn;
    public boolean complationColumn;

    public List<Absence> absencesToPersist = Lists.newArrayList();

    public List<String> warningsPreviousVersion = Lists.newArrayList();

    /**
     * Numero di inserimenti di assenze con successo.
     */
    public int howManySuccess() {
      return insertTemplateRows.size() - howManyReplacing() - howManyError() - howManyIgnored();
    }

    /**
     * Quanti codici di rimpiazzamento.
     *
     * @return int
     */
    public int howManyReplacing() {
      int result = 0;
      for (TemplateRow templateRow : insertTemplateRows) {
        if (templateRow.isReplacingRow) {
          result++;
        }
      }
      return result;
    }

    /**
     * Quanti inserimenti da ignorare.
     *
     * @return int
     */
    public int howManyIgnored() {
      int result = 0;
      for (TemplateRow templateRow : insertTemplateRows) {
        if (templateRow.onlyNotOnHoliday()) {
          result++;
        }
      }
      return result;
    }

    /**
     * Quanti inserimenti con errori.
     *
     * @return int
     */
    public int howManyError() {
      int result = 0;
      for (TemplateRow templateRow : insertTemplateRows) {
        if (!templateRow.absenceErrors.isEmpty() && !templateRow.onlyNotOnHoliday()) {
          result++;
        }
      }
      return result;
    }

    /**
     * Quanti inserimenti con warning.
     *
     * @return int
     */
    public int howManyWarning() {
      int result = 0;
      for (TemplateRow templateRow : insertTemplateRows) {
        if (!templateRow.absenceWarnings.isEmpty()) {
          result++;
        }
      }
      return result;
    }

    /**
     * Le date in repiribilità o in turno.
     *
     * @return date list
     */
    public List<LocalDate> reperibilityShiftDate() {
      List<LocalDate> dates = Lists.newArrayList();
      for (TemplateRow templateRow : insertTemplateRows) {
        if (templateRow.absence == null) {
          continue;
        }
        if (!absencesToPersist.contains(templateRow.absence)) {
          continue;
        }
        if (templateRow.absenceWarnings.isEmpty()) {
          continue;
        }
        for (AbsenceError absenceWarning : templateRow.absenceWarnings) {
          if (absenceWarning.absenceProblem.equals(AbsenceProblem.InReperibility)
              || absenceWarning.absenceProblem.equals(AbsenceProblem.InShift)
              || absenceWarning.absenceProblem.equals(AbsenceProblem.InReperibilityOrShift)) {
            dates.add(templateRow.absence.getAbsenceDate());
          }
        }
      }
      return dates;
    }
  }

  /**
   * Allinea la modellazione db assenze con quella degli enumerati.
   */
  public void enumAllineator() {

    // enumAllineator.patchGroupsProduction();

    enumAllineator.handleTab(false);
    enumAllineator.handleCategory(false);

    enumAllineator.handleAbsenceTypes(false);
    enumAllineator.handleComplations(false);
    enumAllineator.handleTakables(false);
    enumAllineator.handleGroup(false);
    enumAllineator.handleCategory(false);
    enumAllineator.handleTab(false);

  }

  /**
   * Inizializza il db.
   */
  public void enumInitializator() {

    if (AbsenceType.count() > 0) {
      return;
    }
    enumAllineator.handleTab(true);
    enumAllineator.handleCategory(true);

    enumAllineator.handleAbsenceTypes(true);
    enumAllineator.handleComplations(true);
    enumAllineator.handleTakables(true);
    enumAllineator.handleGroup(true);

  }

  /**
   * Situazione riepilogativa della persona.
   *
   * @param contract contratto
   * @param year anno situation
   * @param vacationGroup injected
   * @param residualDate data per maturazione giorni
   * @param cache se prelevare i dati dalla cache
   * @return situazione
   */
  public VacationSituation buildVacationSituation(Contract contract, int year,
      GroupAbsenceType vacationGroup, Optional<LocalDate> residualDate, boolean cache) {
    return buildVacationSituation(contract, year, vacationGroup, residualDate, cache, null);
  }

  /**
   * Situazione riepilogativa della persona alla data odierna (vedi
   * {@link #buildVacationSituation(Contract, int, GroupAbsenceType, Optional, boolean)}), senza
   * cache, riusando la catena già calcolata con {@link #residual(Person, GroupAbsenceType,
   * LocalDate)} se è della stessa persona, dello stesso gruppo e alla stessa data della
   * situazione. Altrimenti la catena viene calcolata come di consueto (#712).
   *
   * @param contract contratto
   * @param year anno situation
   * @param vacationGroup il gruppo delle ferie
   * @param residualChain catena residuale già calcolata, può essere null
   * @return situazione
   */
  public VacationSituation buildVacationSituation(Contract contract, int year,
      GroupAbsenceType vacationGroup, PeriodChain residualChain) {
    return buildVacationSituation(contract, year, vacationGroup, Optional.absent(), false,
        residualChain);
  }

  private VacationSituation buildVacationSituation(Contract contract, int year,
      GroupAbsenceType vacationGroup, Optional<LocalDate> residualDate, boolean cache,
      PeriodChain residualChain) {

    VacationSituation situation = new VacationSituation();
    situation.person = contract.getPerson();
    situation.contract = contract;
    situation.year = year;

    // La data target per il riepilogo contrattuale
    LocalDate date = vacationResidualDate(contract, residualDate, year);
    if (date == null) {
      return situation;
    }
    situation.date = date;

    // Una chiave per contratto e anno della situazione: i riepiloghi dell'anno precedente
    // della situazione dell'anno Y e quelli dell'anno corrente della situazione dell'anno Y-1
    // sono calcolati a date diverse e non devono condividere la chiave.
    final String key = vacationCacheKey(contract, year);

    // Provo a prelevare la situazione dalla cache, valida solo per la stessa data
    if (cache) {
      final Object value = Cache.get(key);
      if (value instanceof VacationSituationCached
          && date.equals(((VacationSituationCached) value).date)) {
        final VacationSituationCached cached = (VacationSituationCached) value;
        situation.lastYearCached = cached.lastYear;
        situation.currentYearCached = cached.currentYear;
        situation.permissionsCached = cached.permissions;
        return situation;
      }
      log.debug("La situazione di {} non era cachata", contract.getPerson().fullName());
    }
    final PeriodChain periodChain;
    if (residualChain != null && date.equals(residualChain.date)
        && vacationGroup.equals(residualChain.groupAbsenceType)
        && contract.getPerson().equals(residualChain.person)) {
      periodChain = residualChain;
    } else {
      periodChain = residual(contract.getPerson(), vacationGroup, date);
    }
    if (!periodChain.vacationSupportList.get(0).isEmpty()) {
      situation.lastYear = new VacationSummary(contract,
          periodChain.vacationSupportList.get(0).get(0), year - 1, date, TypeSummary.VACATION);
    }
    if (!periodChain.vacationSupportList.get(1).isEmpty()) {
      situation.currentYear = new VacationSummary(contract,
          periodChain.vacationSupportList.get(1).get(0), year, date, TypeSummary.VACATION);
    }
    if (!periodChain.vacationSupportList.get(2).isEmpty()) {
      situation.permissions = new VacationSummary(contract,
          periodChain.vacationSupportList.get(2).get(0), year, date, TypeSummary.PERMISSION);
    }

    if (cache) {
      situation.lastYearCached = new VacationSummaryCached(situation.lastYear, year - 1,
          date, TypeSummary.VACATION);
      situation.currentYearCached = new VacationSummaryCached(situation.currentYear, year,
          date, TypeSummary.VACATION);
      situation.permissionsCached = new VacationSummaryCached(situation.permissions, year,
          date, TypeSummary.PERMISSION);

      // Scade a fine giornata: il giorno dopo la data di calcolo è diversa
      Cache.set(key, new VacationSituationCached(date, situation.lastYearCached,
          situation.currentYearCached, situation.permissionsCached),
          secondsUntilTomorrow() + "s");
    }

    return situation;

  }

  /**
   * Elimina i riepiloghi ferie in cache del contratto della persona che contiene la data from.
   * Vengono svuotati tutti gli anni del contratto: le modifiche al contratto (date, piani ferie,
   * contratto precedente) cambiano anche gli anni precedenti la data da cui parte il ricalcolo.
   *
   * @param person persona
   * @param from from
   */
  public void emptyVacationCache(Person person, LocalDate from) {
    for (Contract contract : person.getContracts()) {
      if (DateUtility.isDateIntoInterval(from, contract.periodInterval())) {
        emptyVacationCache(contract);
      }
    }
  }

  /**
   * Elimina tutte le situazioni ferie in cache per quel contratto, dall'anno di inizio del
   * contratto fino a quello successivo l'attuale. Le chiavi vengono cancellate e non impostate a
   * null: in EhCache un valore null occupa comunque un elemento della cache e fa uscire le
   * situazioni valide.
   *
   * @param contract cotratto
   */
  public void emptyVacationCache(Contract contract) {
    final int lastYear = LocalDate.now().getYear() + 1;
    for (int year = contract.getBeginDate().getYear(); year <= lastYear; year++) {
      Cache.delete(vacationCacheKey(contract, year));
    }
  }

  /**
   * La chiave in cache della situazione ferie del contratto per l'anno.
   *
   * @param contract contratto
   * @param year anno della situazione
   * @return la chiave
   */
  public static String vacationCacheKey(Contract contract, int year) {
    return "vacationSituation-" + contract.id + "-" + year;
  }

  private static int secondsUntilTomorrow() {
    final DateTime now = DateTime.now();
    final int seconds = Seconds.secondsBetween(now,
        now.toLocalDate().plusDays(1).toDateTimeAtStartOfDay()).getSeconds();
    return Math.max(seconds, 1);
  }

  /**
   * La data per cui fornire il residuo. Se non l'ho fornita ritorno un default.
   */
  private LocalDate vacationResidualDate(Contract contract, Optional<LocalDate> residualDate,
      int year) {
    if (!residualDate.isPresent()) {
      LocalDate date = LocalDate.now();
      if (date.getYear() > year) {
        date = new LocalDate(year, 12, 31);
      }
      if (contract.calculatedEnd() != null && contract.calculatedEnd().getYear() == year
          && !DateUtility.isDateIntoInterval(date, contract.periodInterval())) {
        date = contract.calculatedEnd();
      }
      return date;
    } else {
      // La data che passo deve essere una data contenuta nell'anno.
      if (residualDate.get().getYear() != year) {
        log.debug("VacationSummary: anno={} data={}: la data deve appartenere all'anno.");
        return null;
      }
      return residualDate.get();
    }
  }

  private LocalDate vacationsLastYearExpireDate(int year, Office office) {

    MonthDay dayMonthExpiryVacationPastYear = (MonthDay) configurationManager.configValue(office,
        EpasParam.EXPIRY_VACATION_PAST_YEAR, year);

    LocalDate expireDate = LocalDate.now().withYear(year)
        .withMonthOfYear(dayMonthExpiryVacationPastYear.getMonthOfYear())
        .withDayOfMonth(dayMonthExpiryVacationPastYear.getDayOfMonth());

    return expireDate;
  }

  /**
   * Se sono scadute le ferie per l'anno passato.
   *
   * @param year anno
   * @param office data scadenza
   * @return esito
   */
  public boolean isVacationsLastYearExpired(int year, Office office) {
    LocalDate today = LocalDate.now();

    LocalDate expireDate = vacationsLastYearExpireDate(year, office);
    if (year < today.getYear()) { // query anni passati
      return true;
    } else if (year == today.getYear() && today.isAfter(expireDate)) { // query anno attuale
      return true;
    }
    return false;
  }

  /**
   * Il gruppo SMART è utilizzabile se la configurazione generale abilita lo smartworking e
   * nessun codice del gruppo è scaduto: il codice è scaduto in alcune installazioni (CNR) e
   * ancora in uso in altre (INAF).
   */
  private boolean isSmartworkingAvailable(GroupAbsenceType smart) {
    if (!generalSettingDao.generalSetting().isEnableAutoconfigSmartworking()) {
      return false;
    }
    return smart.getCategory().getAbsenceTypes().stream().noneMatch(AbsenceType::isExpired);
  }

  /**
   * Valore di un parametro booleano alla data odierna. Un valore assente (es. la persona non ha
   * una configurazione valida oggi per il parametro) vale come disabilitato, invece di causare una
   * NullPointerException (#842).
   */
  private boolean enabled(IPropertiesInPeriodOwner owner, EpasParam epasParam) {
    return Boolean.TRUE.equals(confManager.configValue(owner, epasParam));
  }
}
