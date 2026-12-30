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

package manager.services.absences.model;

import com.google.common.collect.Lists;
import com.google.common.collect.Sets;
import dao.PersonReperibilityDayDao;
import dao.PersonShiftDayDao;
import dao.absences.AbsenceComponentDao;
import it.cnr.iit.epas.DateInterval;
import it.cnr.iit.epas.DateUtility;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import manager.PersonDayManager;
import manager.configurations.ConfigurationManager;
import manager.configurations.EpasParam;
import manager.services.absences.AbsenceEngineUtility;
import manager.services.absences.errors.CriticalError.CriticalProblem;
import manager.services.absences.errors.ErrorsBox;
import models.Contract;
import models.Person;
import models.PersonChildren;
import models.absences.Absence;
import models.absences.AbsenceTrouble.AbsenceProblem;
import models.absences.AbsenceType;
import models.absences.ComplationAbsenceBehaviour;
import models.absences.GroupAbsenceType;
import models.absences.GroupAbsenceType.GroupAbsenceTypePattern;
import models.absences.GroupAbsenceType.PeriodType;
import models.absences.InitializationGroup;
import models.absences.JustifiedType.JustifiedTypeName;
import models.absences.TakableAbsenceBehaviour;
import models.absences.TakableAbsenceBehaviour.TakeAmountAdjustment;
import models.absences.TakableAbsenceBehaviour.TakeCountBehaviour;
import models.absences.definitions.DefaultAbsenceType;
import models.absences.definitions.DefaultGroup;
import org.joda.time.DateTimeConstants;
import org.joda.time.LocalDate;

/**
 * Contiene factory di utilità per la gestione delle assenze.
 *
 * @author Alessandro Martelli
 */
@Slf4j
public class ServiceFactories {

  private AbsenceEngineUtility absenceEngineUtility;
  private AbsenceComponentDao absenceComponentDao;
  private PersonDayManager personDayManager;
  private final PersonReperibilityDayDao personReperibilityDayDao;
  private final PersonShiftDayDao personShiftDayDao;
  private final VacationFactory vacationFactory;
  private final ConfigurationManager configurationManager;

  /**
   * Constructor.
   *
   * @param absenceEngineUtility inj
   * @param absenceComponentDao inj
   * @param personDayManager inj
   */
  @Inject
  public ServiceFactories(AbsenceEngineUtility absenceEngineUtility, 
      AbsenceComponentDao absenceComponentDao, PersonDayManager personDayManager, 
      PersonReperibilityDayDao personReperibilityDayDao, 
      PersonShiftDayDao personShiftDayDao, VacationFactory vacationFactory, 
      ConfigurationManager configurationManager) {
    this.absenceEngineUtility = absenceEngineUtility;
    this.absenceComponentDao = absenceComponentDao;
    this.personDayManager = personDayManager;
    this.personReperibilityDayDao = personReperibilityDayDao;
    this.personShiftDayDao = personShiftDayDao;
    this.vacationFactory = vacationFactory;
    this.configurationManager = configurationManager;
    
  }
  
  /**
   * Costruttore per richiesta di scan.
   *
   * @param person persona
   * @param scanFrom scanFrom
   * @param absencesToScan le assenze da scannerizzare
   * @param orderedChildren i figli ordinati per data di nascita
   * @param fetchedContracts i contratti
   * @return scanner
   */
  public Scanner buildScanInstance(Person person, LocalDate scanFrom, 
      List<Absence> absencesToScan, List<PersonChildren> orderedChildren, 
      List<Contract> fetchedContracts, List<InitializationGroup> initializationGroups) {
    Scanner absenceEngineScan = new Scanner(person, scanFrom, 
        absencesToScan, orderedChildren, fetchedContracts, initializationGroups,
        this, absenceEngineUtility, personDayManager);
    for (Absence absence : absenceEngineScan.absencesToScan) {
      Set<GroupAbsenceType> groupsToScan = 
          absenceEngineUtility.involvedGroup(absence.getAbsenceType()); 
      absenceEngineScan.absencesGroupsToScan.put(absence, groupsToScan);
    }
    return absenceEngineScan;
  }
  

  /**
   * Costruisce lo stato del gruppo (la periodChain). <br>
   * absenceToInsert se presente viene inserita nella computazione del gruppo per la valutazione
   * della soundness.
   *
   * @param person persona
   * @param groupAbsenceType gruppo
   * @param date data
   * @param previousInserts gli inserimenti di successo precedenti (optional)
   * @param absenceToInsert la nuova assenza da inserire (optional)
   * @param orderedChildren la lista dei figli ordinati per data di nascita
   * @param fetchedContracts i contratti
   * @return periodChain
   */
  public PeriodChain buildPeriodChain(
      Person person, GroupAbsenceType groupAbsenceType, LocalDate date,
      List<Absence> previousInserts,
      Absence absenceToInsert,
      List<PersonChildren> orderedChildren, List<Contract> fetchedContracts, 
      List<InitializationGroup> initializationGroups) { 
    return buildPeriodChain(person, groupAbsenceType, date, previousInserts, absenceToInsert,
        orderedChildren, fetchedContracts, initializationGroups, null);
  }

  /**
   * Costruisce lo stato del gruppo (la periodChain), come
   * {@link #buildPeriodChain(Person, GroupAbsenceType, LocalDate, List, Absence, List, List,
   * List)}, riusando le assenze già lette nella stessa simulazione di inserimento.
   *
   * @param fetchedAbsences le assenze già lette nella simulazione, null per leggerle sempre
   * @return periodChain
   */
  public PeriodChain buildPeriodChain(
      Person person, GroupAbsenceType groupAbsenceType, LocalDate date,
      List<Absence> previousInserts,
      Absence absenceToInsert,
      List<PersonChildren> orderedChildren, List<Contract> fetchedContracts, 
      List<InitializationGroup> initializationGroups, FetchedAbsences fetchedAbsences) { 
    
    //1 costruire i periods
    PeriodChain periodChain = buildPeriodChainPhase1(person, groupAbsenceType, date, 
        orderedChildren, fetchedContracts, initializationGroups, previousInserts);

    List<Absence> allPersistedAbsences = Lists.newArrayList();
    List<Absence> groupPersistedAbsences = Lists.newArrayList();

    //DAO fetch delle assenze (una volta ottenuti i limiti temporali della catena)
    // separato per inject nei test
    if (groupAbsenceType.getPattern() == GroupAbsenceTypePattern.simpleGrouping) {
      if (absenceToInsert == null) {
        return periodChain;
      }
      allPersistedAbsences = orderedAbsences(fetchedAbsences, periodChain.person, 
          absenceToInsert.getAbsenceDate().minusDays(7),    //costante da inserire nel vincolo
          absenceToInsert.getAbsenceDate().plusDays(7),     //del week end 
          Sets.newHashSet());
    } else {
      allPersistedAbsences = orderedAbsences(fetchedAbsences, periodChain.person, 
          periodChain.from, periodChain.to, Sets.newHashSet());
      groupPersistedAbsences = orderedAbsences(fetchedAbsences, periodChain.person, 
          periodChain.from, periodChain.to, 
          periodChain.periodChainInvolvedCodes());
    }

    //2 assegnare ad ogni periodo le assenze di competenza e calcoli
    if (groupAbsenceType.getPattern() == GroupAbsenceTypePattern.simpleGrouping) {

      insertAbsenceInSimpleGroup(periodChain, allPersistedAbsences, absenceToInsert);

    } else {
      buildPeriodChainPhase2(periodChain, absenceToInsert, 
          allPersistedAbsences, groupPersistedAbsences, fetchedContracts);
    }

    completePeriodChain(periodChain);
    
    return periodChain;
  }

  private List<Absence> orderedAbsences(FetchedAbsences fetchedAbsences, Person person,
      LocalDate begin, LocalDate end, Set<AbsenceType> codeSet) {
    if (fetchedAbsences == null) {
      return absenceComponentDao.orderedAbsences(person, begin, end, codeSet);
    }
    return fetchedAbsences.orderedAbsences(absenceComponentDao, person, begin, end, codeSet);
  }

  /**
   * Prima fase di costruzione (generazione dei periodi).
   *
   * @param person person
   * @param groupAbsenceType group
   * @param date date
   * @param orderedChildren orderedChildren
   * @param initializationGroups initializationGroups
   * @param previousInserts previousInserts
   * @return periodChain phase1
   */
  public PeriodChain buildPeriodChainPhase1(Person person, GroupAbsenceType groupAbsenceType, 
      LocalDate date, List<PersonChildren> orderedChildren, List<Contract> fetchedContracts,
      List<InitializationGroup> initializationGroups, List<Absence> previousInserts) {
    
    PeriodChain periodChain = new PeriodChain(person, groupAbsenceType, date);

    if (groupAbsenceType.getPattern().equals(GroupAbsenceTypePattern.vacationsCnr)) {
      periodChain = vacationFactory
          .buildVacationChain(person, groupAbsenceType, fetchedContracts, date);
    } else if (groupAbsenceType.getPattern().equals(GroupAbsenceTypePattern.compensatoryRestCnr)) {
      //TODO: implementare la migrazione riposi compensativi. Una volta completata 
      // riattivare lo scan del gruppo 
      throw new IllegalStateException();
    } else {
      GroupAbsenceType currentGroup = groupAbsenceType;
      while (currentGroup != null) {
        AbsencePeriod currentPeriod = buildAbsencePeriod(person, currentGroup, date, 
            orderedChildren, initializationGroups);
        if (!currentPeriod.ignorePeriod) { 
          periodChain.periods.add(currentPeriod);  
        }

        if (currentPeriod.errorsBox.containsCriticalErrors()) {
          return periodChain;
        }
        currentGroup = currentGroup.getNextGroupToCheck();
      }
    }

    if (periodChain.periods.isEmpty()) {
      return periodChain;
    }
    
    //le date
    periodChain.from = periodChain.firstPeriod().from;
    periodChain.to = periodChain.firstPeriod().to;
    for (AbsencePeriod absencePeriod : periodChain.periods) {
      if (absencePeriod.from == null && absencePeriod.to == null) {
        //always
        periodChain.from = null;
        periodChain.to = null;
        break;
      }
      if (absencePeriod.from.isBefore(periodChain.from)) {
        periodChain.from = absencePeriod.from;
      }
      if (absencePeriod.to.isAfter(periodChain.to)) {
        periodChain.to = absencePeriod.to;
      }
    }
    
    periodChain.previousInserts = previousInserts;
    
    return periodChain;
  }
  
  /**
   * Seconda fase di costruzione dispatch ed analisi delle assenze (esistenti, inserite e
   * da inserire).
   *
   * @param periodChain periodChain
   * @param absenceToInsert assenza da inserire
   * @param allPersistedAbsences tutte le assenze persistite nel periodo (tutti i tipi)
   * @param groupPersistedAbsences le assenze persistite nel periodo (relative al gruppo)
   */
  public void buildPeriodChainPhase2(PeriodChain periodChain, 
      Absence absenceToInsert, List<Absence> allPersistedAbsences, 
      List<Absence> groupPersistedAbsences, List<Contract> fetchedContracts) {
    
    periodChain.allInvolvedAbsences = absenceEngineUtility
        .mapAbsences(allPersistedAbsences, null);
    periodChain.allInvolvedAbsences = absenceEngineUtility
        .mapAbsences(periodChain.previousInserts, periodChain.allInvolvedAbsences);
    
    periodChain.involvedAbsencesInGroup = absenceEngineUtility
        .orderAbsences(groupPersistedAbsences, periodChain.previousInserts);
    
    boolean typeToInfer = (absenceToInsert != null && absenceToInsert.getAbsenceType() == null);

    //Dispatch di tutte le assenze coinvolte gruppo e inserimenti precedenti
    for (AbsencePeriod absencePeriod : periodChain.periods) {
      for (Absence absence : absencePeriod
          .filterAbsencesInPeriod(periodChain.involvedAbsencesInGroup)) {
        dispatchAbsenceInPeriod(periodChain, absencePeriod, absence, fetchedContracts);
      }
    }

    //Gestione assenza da inserire (per ultima)
    for (AbsencePeriod absencePeriod : periodChain.periods) {
      
      boolean successInsertInPeriod = 
          insertAbsenceInPeriod(periodChain, absencePeriod, absenceToInsert, fetchedContracts);

      // Se la situazione non è compromessa eseguo lo scan dei rimpiazzamenti
      if (!absencePeriod.containsCriticalErrors() && !absencePeriod.isCompromisedComplation()) {
        absencePeriod.computeCorrectReplacingInPeriod(absenceEngineUtility);
      }
      
      if (successInsertInPeriod) {
        periodChain.previousInserts.add(absenceToInsert);
        periodChain.successPeriodInsert = absencePeriod;
        return;
      }
      if (typeToInfer) {
        //Preparare l'assenza da inserire nel prossimo gruppo (generalmente si resetta absenceType
        // nuovo oggetto identico per avere una istanza nuova indipendente da inserire nei 
        //report)
        Absence nextAbsenceToInsert = new Absence();
        nextAbsenceToInsert.date = absenceToInsert.getAbsenceDate();
        nextAbsenceToInsert.setJustifiedType(absenceToInsert.getJustifiedType());
        nextAbsenceToInsert.setJustifiedMinutes(absenceToInsert.getJustifiedMinutes());
        absenceToInsert = nextAbsenceToInsert;
      }
    } 
    
    //Le assenze non assegnate
    for (Absence absence : periodChain.involvedAbsencesInGroup) {
      if (!periodChain.involvedAbsences.contains(absence)) {
        periodChain.orphanAbsences.add(absence);
      }
    }
    
    // Se il gruppo è compromesso tutte le sue assenze sono compromesse
    if (periodChain.containsCriticalErrors()) {
      for (AbsencePeriod absencePeriod : periodChain.periods) {
        for (Absence absence : absencePeriod
            .filterAbsencesInPeriod(Lists.newArrayList(periodChain.involvedAbsences))) {
          absencePeriod.errorsBox.addAbsenceError(absence, AbsenceProblem.ImplementationProblem);
        }
      }
    }
   
  }
  
  private AbsencePeriod buildAbsencePeriod(Person person, GroupAbsenceType groupAbsenceType, 
      LocalDate date, 
      List<PersonChildren> orderedChildren, 
      List<InitializationGroup> initializationGroup) {
    
    AbsencePeriod absencePeriod = new AbsencePeriod(person, groupAbsenceType, 
        personDayManager);
    
    if (absencePeriod.groupAbsenceType.getPeriodType().equals(PeriodType.year)) {
      absencePeriod.from = new LocalDate(date.getYear(), 1, 1);
      absencePeriod.to = new LocalDate(date.getYear(), 12, 31);
    } else if (absencePeriod.groupAbsenceType.getPeriodType().equals(PeriodType.month)) {
      absencePeriod.from = date.dayOfMonth().withMinimumValue();
      absencePeriod.to = date.dayOfMonth().withMaximumValue();
    } else if (absencePeriod.groupAbsenceType.getPeriodType().equals(PeriodType.always)) {
      absencePeriod.from = null;
      absencePeriod.to = null;
    } else if (absencePeriod.groupAbsenceType.getPeriodType().isChildPeriod()) {
      // Caso inerente i figli.
      try {
        final PeriodType periodType = absencePeriod.groupAbsenceType.getPeriodType();
        final LocalDate bornDate = orderedChildren.get(periodType.childNumber - 1).getBornDate();
        DateInterval childInterval = periodType.getChildInterval(bornDate);
        absencePeriod.from = childInterval.getBegin();
        absencePeriod.to = childInterval.getEnd();
        if (!DateUtility.isDateIntoInterval(date, childInterval)) {
          absencePeriod.ignorePeriod = true;
          return absencePeriod; 
        }
        // per anno di vita: solo l'anno di vita del figlio che contiene la data
        DateInterval periodInterval = periodType.getChildPeriodInterval(bornDate, date);
        absencePeriod.from = periodInterval.getBegin();
        absencePeriod.to = periodInterval.getEnd();
      } catch (Exception ex) {
        absencePeriod.ignorePeriod = true;
        return absencePeriod;
      }
    }
    
    // recuperare l'inizializzazione
    for (InitializationGroup initialization : initializationGroup) {
      if (initialization.getGroupAbsenceType().equals(groupAbsenceType) 
          && DateUtility.isDateIntoInterval(initialization.getDate(), 
              absencePeriod.periodInterval())) {
        absencePeriod.initialization = initialization;
      }
    }
    
    // Parte takable
    if (absencePeriod.groupAbsenceType.getTakableAbsenceBehaviour() != null) {

      TakableAbsenceBehaviour takableBehaviour = 
          absencePeriod.groupAbsenceType.getTakableAbsenceBehaviour();

      absencePeriod.takeAmountType = takableBehaviour.getAmountType();

      absencePeriod.setFixedPeriodTakableAmount(takableBehaviour.getFixedLimit());
      TakeAmountAdjustment amountAdjustment = absenceEngineUtility
          .takableAmountAdjustmentInForce(takableBehaviour, absencePeriod.periodInterval());
      if (amountAdjustment != null) {
        
        Integer adjustment = absenceEngineUtility.takableAmountAdjustment(absencePeriod, date,
            takableBehaviour.getFixedLimit(), amountAdjustment, 
            absencePeriod.periodInterval(), person.getContracts());
        
        if (absencePeriod.containsCriticalErrors()) {
          return absencePeriod;
        }
      
        absencePeriod.setFixedPeriodTakableAmount(adjustment);

      }
      // Limite mensile personale di lavoro agile (valido al primo giorno del mese, o alla
      // data di attivazione della persona se successiva): sostituisce il limite standard
      // del gruppo
      if (groupAbsenceType.getName().equals(DefaultGroup.G_LAGILE.name())) {
        LocalDate limitDate = absencePeriod.from;
        if (person.getBeginDate() != null && person.getBeginDate().isAfter(limitDate)) {
          limitDate = person.getBeginDate();
        }
        Object personalLimit = configurationManager
            .configValue(person, EpasParam.AGILE_WORK_MONTHLY_LIMIT, limitDate);
        if (personalLimit instanceof Integer) {
          absencePeriod.setFixedPeriodTakableAmount((Integer) personalLimit);
          absencePeriod.personalAgileWorkLimit = true;
          absencePeriod.verticalPartTime =
              verticalPartTime(person, absencePeriod.from, absencePeriod.to);
        }
      }
      if (absencePeriod.initialization != null 
          && absencePeriod.initialization.getTakableTotal() != null) {
        absencePeriod.setFixedPeriodTakableAmount(absencePeriod.initialization.getTakableTotal());
        // L'inizializzazione ha la precedenza sul limite personale
        absencePeriod.personalAgileWorkLimit = false;
      }

      absencePeriod.takableCountBehaviour = TakeCountBehaviour.period;
      absencePeriod.takenCountBehaviour = TakeCountBehaviour.period;

      absencePeriod.takenCodes = takableBehaviour.getTakenCodes();
      absencePeriod.takableCodes = takableBehaviour.getTakableCodes();

    }
    
    if (absencePeriod.groupAbsenceType.getComplationAbsenceBehaviour() != null) {
      
      ComplationAbsenceBehaviour complationBehaviour = 
          absencePeriod.groupAbsenceType.getComplationAbsenceBehaviour();
      
      absencePeriod.complationAmountType = complationBehaviour.getAmountType();
      absencePeriod.complationCodes = complationBehaviour.getComplationCodes();
      
      // i codici di rimpiazzamento li preparo ordinati per ammontare di rimpiazzamento
      absenceEngineUtility.setReplacingCodesDesc(
          absencePeriod.complationAmountType, complationBehaviour.getReplacingCodes(), date, //final
          absencePeriod.replacingCodesDesc, absencePeriod.errorsBox);                        //edit
      // genero la mappa inversa
      for (Integer amount : absencePeriod.replacingCodesDesc.keySet()) {
        List<AbsenceType> absenceTypes = absencePeriod.replacingCodesDesc.get(amount);
        for (AbsenceType absenceType : absenceTypes) {
          absencePeriod.replacingTimes.put(absenceType, amount);          
        }
      }
    }
    
    return absencePeriod;
  }

  private void dispatchAbsenceInPeriod(PeriodChain periodChain, 
      AbsencePeriod absencePeriod, 
      Absence absence, List<Contract> fetchedContracts) {
    
    //se il period ha problemi critici esco
    if (absencePeriod.containsCriticalErrors()) {
      return;
    }
    
    //computo il ruolo dell'assenza nel period
    boolean isTaken = false;
    boolean isComplation = false;
    boolean isReplacing = false;
    if (absencePeriod.isTakable()) {
      isTaken = absencePeriod.takenCodes.contains(absence.getAbsenceType()) 
        || absencePeriod.takableCodes.contains(absence.getAbsenceType());
    }
    if (absencePeriod.isComplation()) {
      isReplacing = absencePeriod.replacingTimes.keySet().contains(absence.getAbsenceType());
      isComplation = absencePeriod.complationCodes.contains(absence.getAbsenceType());
    }
    if (!isTaken && !isComplation && !isReplacing) {
      return; //ex 23 appartiene al 100% ma non al 30% quindi non ha ruolo
    }

    //una tipo di assenza può essere di rimpiazzamento e nient'altro
    if (isReplacing && (isComplation || isTaken)) {
      absencePeriod.errorsBox.addAbsenceError(absence, AbsenceProblem.ImplementationProblem);
      absencePeriod.errorsBox.addCriticalError(absence, CriticalProblem.OnlyReplacingRuleViolated);
      return;  
    }

    //una assenza con un ruolo può essere assegnata ad un solo period
    if (isTaken || isComplation) {
      if (periodChain.involvedAbsences.contains(absence)) {
        absencePeriod.errorsBox.addAbsenceError(absence, AbsenceProblem.ImplementationProblem);
        absencePeriod.errorsBox.addCriticalError(absence, CriticalProblem.TwoPeriods);
        return;            
      } else {
        periodChain.involvedAbsences.add(absence);  
      }
    } 

    if (isTaken) {
      
      TakableAbsenceBehaviour takableBehaviour = 
          absencePeriod.groupAbsenceType.getTakableAbsenceBehaviour();
      
      int takenAmount = absenceEngineUtility.absenceJustifiedAmount(absencePeriod.person,
          absence, absencePeriod.takeAmountType);
      
      if (takenAmount < 0) {
        absencePeriod.errorsBox.addAbsenceError(absence, AbsenceProblem.ImplementationProblem);
        absencePeriod.errorsBox.addCriticalError(absence, 
            CriticalProblem.IncalcolableJustifiedAmount);
        return;
      }
      
      takenAmount = absenceEngineUtility.takenBehaviouralFixes(absence, takenAmount, 
          fetchedContracts, absenceEngineUtility.takableAmountAdjustmentInForce(
              takableBehaviour, absencePeriod.periodInterval()));
      
      TakenAbsence takenAbsence = absencePeriod.buildTakenAbsence(absence, takenAmount);
      if (!takenAbsence.canAddTakenAbsence()) {
        absencePeriod.errorsBox.addAbsenceError(absence, AbsenceProblem.LimitExceeded);
        absencePeriod.setLimitExceededDate(absence.getAbsenceDate());
      }
      if (takenAbsence.isBeforeInitialization()) {
        absencePeriod.errorsBox.addAbsenceWarning(absence, 
            AbsenceProblem.IgnoredBeforeInitialization);
      }
      absencePeriod.addTakenAbsence(takenAbsence);
    }

    if (isComplation) {

      if (absencePeriod.isCompromisedComplation()) {
        // TODO: devo aggiungere all'assenza gli errori di completamento riscontrati nel periodo
        // fino a quel punto
        absencePeriod.errorsBox.addAbsenceError(absence, AbsenceProblem.CompromisedTwoComplation);
      }
      int complationAmount = absenceEngineUtility.absenceJustifiedAmount(absencePeriod.person, 
          absence, absencePeriod.complationAmountType);
      if (complationAmount <= 0) {
        absencePeriod.errorsBox.addAbsenceError(absence, AbsenceProblem.ImplementationProblem);
        absencePeriod.errorsBox.addCriticalError(absence, 
            CriticalProblem.IncalcolableJustifiedAmount);
        return;
      }
      absencePeriod.addComplationAbsence(absence);
    }

    if (isReplacing) {
      if (absencePeriod.isCompromisedComplation()) {
        // TODO: devo aggiungere all'assenza gli errori di completamento riscontrati nel periodo
        // fino a quel punto
        absencePeriod.errorsBox.addAbsenceError(absence, AbsenceProblem.CompromisedTwoComplation);
      }
      absencePeriod.addReplacingAbsence(absence);
    }
  }
  
  private boolean insertAbsenceInPeriod(PeriodChain periodChain, AbsencePeriod absencePeriod, 
      Absence absenceToInsert, List<Contract> fetchedContracts) {
    if (absenceToInsert == null) {
      return false;
    }
    if (!DateUtility.isDateIntoInterval(absenceToInsert.getAbsenceDate(), 
        absencePeriod.periodInterval())) {
      return false;
    }
    
    if (absenceToInsert.getAbsenceType() == null) {
      absenceToInsert = absenceEngineUtility.inferAbsenceType(absencePeriod, absenceToInsert);
      if (absenceToInsert.getAbsenceType() == null) {
        return false;
      }
    }
    
    // i vincoli generici
    genericConstraints(absencePeriod.errorsBox, 
        periodChain.person, absenceToInsert, 
        periodChain.allInvolvedAbsences);
    
    // i vincoli dentro il periodo
    absencePeriod.attemptedInsertAbsence = absenceToInsert;
    dispatchAbsenceInPeriod(periodChain, absencePeriod, absenceToInsert, fetchedContracts);
    
    // sono riuscito a inserirla
    if (!absencePeriod.getDayInPeriod(absenceToInsert.getAbsenceDate())
        .containTakenAbsence(absenceToInsert)) {
      return false;
    }
    
    // gli esiti
    if (absencePeriod.errorsBox.containsCriticalErrors()) {
      return false;
    }
    if (absencePeriod.errorsBox.containAbsenceErrors(absenceToInsert)) {
      return false;
    }
    return true;

  }


  /**
   * Inserimento nel caso di GroupAbsenceTypePattern.simpleGrouping.
   *
   * @param periodChain catena
   * @param absenceToInsert assenza da inserire
   * @return la catena con l'esito
   */
  private PeriodChain insertAbsenceInSimpleGroup(PeriodChain periodChain, 
      List<Absence> allPersistedAbsences, 
      Absence absenceToInsert) {

    //nel caso simple grouping controllo solo i vincoli generici per la nuova assenza da inserire
    if (absenceToInsert == null) { 
      return periodChain;
    }
    
    if (absenceToInsert.getAbsenceType() == null) {
      absenceToInsert = absenceEngineUtility
          .inferAbsenceType(periodChain.firstPeriod(), absenceToInsert);
      if (absenceToInsert.getAbsenceType() == null) {
        periodChain.errorsBox.addCriticalError(absenceToInsert, 
            CriticalProblem.CantInferAbsenceCode);
        return periodChain;
      }
    }

    periodChain.allInvolvedAbsences = absenceEngineUtility
        .mapAbsences(allPersistedAbsences, null);
    periodChain.allInvolvedAbsences = absenceEngineUtility
        .mapAbsences(periodChain.previousInserts, periodChain.allInvolvedAbsences);

    AbsencePeriod absencePeriod = periodChain.firstPeriod(); 
    absencePeriod.attemptedInsertAbsence = absenceToInsert;

    // i vincoli generici
    genericConstraints(absencePeriod.errorsBox, 
        periodChain.person, absenceToInsert, 
        periodChain.allInvolvedAbsences);
    TakenAbsence takenAbsence = absencePeriod.buildTakenAbsence(absenceToInsert, 0);
    absencePeriod.addTakenAbsence(takenAbsence);
    if (!absencePeriod.errorsBox.containsCriticalErrors() 
        && !absencePeriod.errorsBox.containAbsenceErrors(absenceToInsert)) {
      // successo
      periodChain.successPeriodInsert = absencePeriod;
    }

    return periodChain;
  }

  /**
   * I vincoli generici assenza.
   *
   * @param genericErrors box errori
   * @param person persona
   * @param absence assenza
   * @param allCodeAbsences tutti i codici che potrebbero conflittuare.
   * @return error box
   */
  public ErrorsBox genericConstraints(ErrorsBox genericErrors, 
      Person person, Absence absence, 
      Map<LocalDate, Set<Absence>> allCodeAbsences) {

    final boolean isHoliday = personDayManager.isHoliday(person, absence.getAbsenceDate());

    //Codice non prendibile nei giorni di festa ed è festa.
    if (!absence.getAbsenceType().isConsideredWeekEnd() && isHoliday) {
      genericErrors.addAbsenceError(absence, AbsenceProblem.NotOnHoliday);
    } else {
      log.debug("Controllo la reperibilità per {} nel giorno {}", 
          person, absence.getAbsenceDate());
      //check sulla reperibilità
      if (PersonDayManager.isAbsenceIncompatibleWithReperibility(absence) 
          && personReperibilityDayDao.getPersonReperibilityDay(
              person, absence.getAbsenceDate()).isPresent()) {
        genericErrors.addAbsenceWarning(absence, AbsenceProblem.InReperibility);
        log.info("Aggiunto warning di reperibilità per {} in data {}", person, 
            absence.getAbsenceDate());
      }
      log.debug("Controllo i turni per {} nel giorno {}", person, absence.getAbsenceDate());
      if (personShiftDayDao.getPersonShiftDay(person, absence.getAbsenceDate()).isPresent()) {
        if (!absence.getAbsenceType().isShiftCompatible()) {
          genericErrors.addAbsenceWarning(absence, AbsenceProblem.InShift);
        }
        log.info("Aggiunto warning di turno per {} in data {}", person, absence.getAbsenceDate());
      }
    }

    //Un codice giornaliero già presente 
    Set<Absence> dayAbsences = allCodeAbsences.get(absence.getAbsenceDate());
    if (dayAbsences == null) {
      dayAbsences = Sets.newHashSet();
    }
    for (Absence oldAbsence : dayAbsences) {
      //stessa entità
      if (/*oldAbsence.isPersistent() && absence.isPersistent() && */oldAbsence.equals(absence)) {
        continue;
      }
      //altra data
      if (!oldAbsence.getAbsenceDate().isEqual(absence.getAbsenceDate())) {
        continue;
      }
      // Legge 104: giornata intera (18G, ...) in un giorno con le ore dello stesso gruppo (18M)
      if (absenceEngineUtility.isFullDay104WithHours(absence, oldAbsence)) {
        genericErrors.addAbsenceError(absence, AbsenceProblem.FullDay104WithHours, oldAbsence);
        continue;
      }
      //tempo giustificato non giornaliero
      if ((oldAbsence.getJustifiedType().getName().equals(JustifiedTypeName.all_day) 
          || oldAbsence.getJustifiedType().getName()
          .equals(JustifiedTypeName.assign_all_day)) == false) {
        continue;
      }
      genericErrors.addAbsenceError(absence, AbsenceProblem.AllDayAlreadyExists, oldAbsence);
    }

    // Violazione mimino e massimo
    if (absence.getJustifiedMinutes() != null) {
      if (absence.violateMinimumTime()) {
        genericErrors.addAbsenceError(absence, AbsenceProblem.MinimumTimeViolated, absence);
      }
      if (absence.violateMaximumTime()) {
        genericErrors.addAbsenceError(absence, AbsenceProblem.MaximumTimeExceed, absence);
      }
    }

    // Legge 104: la giornata intera si inserisce con i codici a intera giornata (18G, ...)
    if (absenceEngineUtility.isHourly104FullDay(person, absence)) {
      genericErrors.addAbsenceError(absence, AbsenceProblem.Hourly104FullDay, absence);
    }
    
    if (absence.getAbsenceType().getCode().equals(DefaultAbsenceType.A_661MO.getCode())
        && DateUtility.isDateIntoInterval(absence.getAbsenceDate(), 
              DateUtility.getYearInterval(2018)) 
        && absence.getJustifiedMinutes() != null 
        && absence.getJustifiedMinutes() >= 360) {
      genericErrors.addAbsenceWarning(absence, AbsenceProblem.Migration661);
    }
    
    if (absence.getAbsenceType().isExpired(absence.getAbsenceDate())) {
      genericErrors.addAbsenceError(absence, AbsenceProblem.Expired, absence);
    }

    //TODO:
    // Strange weekend

    // Configuration qualification grant

    // DayLimitGroupCode


    return genericErrors;
  }

  /**
   * Azioni da compiere alla fine della costruzione della periodChain.
   */
  private void completePeriodChain(PeriodChain periodChain) {
    
    if (periodChain.groupAbsenceType.getPattern().equals(GroupAbsenceTypePattern.vacationsCnr)) {
      vacationFactory.removeAccruedFirstYear(periodChain);
    }  
    
  }

  /**
   * Se la persona ha un orario di lavoro con part time verticale nell'intervallo, cioè un
   * tipo orario con almeno un giorno dal lunedì al venerdì non lavorativo.
   *
   * @param person la persona
   * @param from inizio dell'intervallo
   * @param to fine dell'intervallo
   * @return true se la persona ha un part time verticale nell'intervallo.
   */
  private boolean verticalPartTime(Person person, LocalDate from, LocalDate to) {
    final DateInterval interval = new DateInterval(from, to);
    return person.getContracts().stream()
        .flatMap(contract -> contract.getContractWorkingTimeType().stream())
        .filter(cwtt -> DateUtility.intervalIntersection(interval,
            new DateInterval(cwtt.getBeginDate(), cwtt.getEndDate())) != null)
        .anyMatch(cwtt -> cwtt.getWorkingTimeType().getWorkingTimeTypeDays().stream()
            .anyMatch(wttd -> wttd.getDayOfWeek() <= DateTimeConstants.FRIDAY
                && wttd.isHoliday()));
  }
}
