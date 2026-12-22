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

package manager;

import com.google.common.base.Optional;
import com.google.common.base.Preconditions;
import com.google.common.base.Verify;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import dao.AbsenceDao;
import dao.OfficeDao;
import dao.PersonDao;
import dao.PersonDayDao;
import dao.PersonShiftDayDao;
import dao.absences.AbsenceComponentDao;
import dao.wrapper.IWrapperContract;
import dao.wrapper.IWrapperFactory;
import dao.wrapper.IWrapperPerson;
import dao.wrapper.IWrapperPersonDay;
import helpers.jpa.AfterCommitJobs;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import javax.inject.Inject;
import javax.persistence.EntityManager;
import manager.cache.StampTypeManager;
import manager.configurations.ConfigurationManager;
import manager.configurations.EpasParam;
import manager.configurations.EpasParam.EpasParamValueType.LocalTimeInterval;
import manager.configurations.EpasParam.RecomputationType;
import manager.services.absences.AbsenceService;
import models.Contract;
import models.ContractMonthRecap;
import models.Office;
import models.Person;
import models.PersonDay;
import models.PersonOffice;
import models.PersonShiftDay;
import models.PersonalWorkingTime;
import models.StampModificationType;
import models.StampModificationTypeCode;
import models.Stamping;
import models.Stamping.WayType;
import models.TimeVariation;
import models.User;
import models.absences.Absence;
import models.absences.GroupAbsenceType;
import models.absences.definitions.DefaultGroup;
import models.base.IPropertiesInPeriodOwner;
import models.enumerate.MealTicketBehaviour;
import org.hibernate.FlushMode;
import org.hibernate.Session;
import org.hibernate.engine.spi.EntityEntry;
import org.hibernate.engine.spi.PersistenceContext;
import org.hibernate.engine.spi.SessionImplementor;
import org.hibernate.proxy.HibernateProxy;
import org.joda.time.LocalDate;
import org.joda.time.LocalDateTime;
import org.joda.time.LocalTime;
import org.joda.time.YearMonth;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import play.db.jpa.JPA;
import play.jobs.Job;
import play.libs.F.Promise;

/**
 * Manager per la gestione della consistenza tra timbrature ed assenze.
 *
 * @author Alessandro Martelli
 */
public class ConsistencyManager {

  private static final Logger log = LoggerFactory.getLogger(ConsistencyManager.class);
  private final SecureManager secureManager;
  private final OfficeDao officeDao;
  private final PersonDao personDao;
  private final PersonDayManager personDayManager;
  private final ContractMonthRecapManager contractMonthRecapManager;
  private final PersonDayInTroubleManager personDayInTroubleManager;
  private final IWrapperFactory wrapperFactory;
  private final PersonDayDao personDayDao;
  private final PersonShiftDayDao personShiftDayDao;
  private final StampTypeManager stampTypeManager;
  private final ConfigurationManager configurationManager;
  private final ShiftManager2 shiftManager2;
  private final AbsenceService absenceService;
  private final AbsenceComponentDao absenceComponentDao;
  private final AbsenceDao absenceDao;

  /**
   * Constructor.
   *
   * @param secureManager secureManager
   * @param officeDao officeDao
   * @param personDao personDao
   * @param personDayDao personDayDao
   * @param personDayManager personDayManager
   * @param contractMonthRecapManager contractMonthRecapManager
   * @param personDayInTroubleManager personDayInTroubleManager
   * @param configurationManager configurationManager
   * @param stampTypeManager stampTypeManager
   * @param absenceService absenceService
   * @param wrapperFactory wrapperFactory
   */
  @Inject
  public ConsistencyManager(SecureManager secureManager,
      OfficeDao officeDao,
      PersonDao personDao,
      PersonDayDao personDayDao,
      PersonShiftDayDao personShiftDayDao,

      PersonDayManager personDayManager,
      ContractMonthRecapManager contractMonthRecapManager,
      PersonDayInTroubleManager personDayInTroubleManager,
      ConfigurationManager configurationManager,
      StampTypeManager stampTypeManager,
      ShiftManager2 shiftManager2,
      AbsenceService absenceService,
      AbsenceComponentDao absenceComponentDao,
      IWrapperFactory wrapperFactory, AbsenceDao absenceDao) {

    this.secureManager = secureManager;
    this.officeDao = officeDao;
    this.personDao = personDao;
    this.personDayManager = personDayManager;
    this.contractMonthRecapManager = contractMonthRecapManager;
    this.personDayInTroubleManager = personDayInTroubleManager;
    this.configurationManager = configurationManager;
    this.absenceService = absenceService;
    this.absenceComponentDao = absenceComponentDao;
    this.wrapperFactory = wrapperFactory;
    this.personDayDao = personDayDao;
    this.stampTypeManager = stampTypeManager;
    this.personShiftDayDao = personShiftDayDao;
    this.shiftManager2 = shiftManager2;
    this.absenceDao = absenceDao;
  }

  /**
   * Ricalcolo della situazione di una persona (o tutte) dal mese e anno specificati ad oggi.
   *
   * @param person persona (se absent tutte)
   * @param user utente loggato
   * @param fromDate dalla data
   * @param onlyRecap se si vuole aggiornare solo i riepiloghi
   * @return la promise che si completa quando sono terminati i ricalcoli di tutte le persone
   *     (i ricalcoli sono eseguiti in job separati: chi deve attenderli chiami get()).
   */
  public Promise<List<Void>> fixPersonSituation(Optional<Person> person, Optional<User> user,
      LocalDate fromDate, boolean onlyRecap) {

    Set<Office> offices = user.isPresent() ? secureManager.officesWriteAllowed(user.get())
        : Sets.newHashSet(officeDao.getAllOffices());

    // (0) Costruisco la lista di persone su cui voglio operare
    List<Person> personList = Lists.newArrayList();

    if (person.isPresent() && user.isPresent()) {
      // if(personManager.isAllowedBy(user.get(), person.get()))
      personList.add(person.get());
    } else {
      personList = personDao.list(Optional.<String>absent(), offices, false, fromDate,
          LocalDate.now().minusDays(1), true).list();
    }

    final List<Promise<Void>> results = new ArrayList<>();
    for (Person p : personList) {

      results.add(new Job<Void>() {

        @Override
        public void doJob() {
          final Person person = Person.findById(p.id);

          if (onlyRecap) {
            updatePersonRecaps(person.id, fromDate);
          } else {
            updatePersonSituation(person.id, fromDate);
          }

          personDayInTroubleManager.cleanPersonDayInTrouble(person);
          log.debug("Elaborata la persona ... {}", person);
        }
      }.now());

    }
    log.info("Avviata procedura FixPersonsSituation con parametri per {} persone",
        personList.size());
    return Promise.waitAll(results);
  }

  /**
   * Ricalcolo della situazione di una lista di persone dal mese e anno specificati ad oggi.
   *
   * @param personList la lista delle persone da ricalcolare
   * @param fromDate dalla data
   * @param onlyRecap se si vuole aggiornare solo i riepiloghi
   */
  public void fixPersonSituation(List<Person> personList, LocalDate fromDate, boolean onlyRecap) {

    final List<Promise<Void>> results = new ArrayList<>();
    for (Person p : personList) {

      results.add(new Job<Void>() {

        @Override
        public void doJob() {
          final Person person = Person.findById(p.id);

          if (onlyRecap) {
            updatePersonRecaps(person.id, fromDate);
          } else {
            updatePersonSituation(person.id, fromDate);
          }

          personDayInTroubleManager.cleanPersonDayInTrouble(person);
          log.debug("Elaborata la persona ... {}", person);
        }
      }.now());

    }
    Promise.waitAll(results);
    log.info("Conclusa procedura FixPersonsSituation con parametri!");
  }

  /**
   * Ricalcola i riepiloghi mensili del contratto a partire dalla data from.
   *
   * @param personId id della persona
   * @param from data dalla quale effettuare i ricalcoli
   */
  public void updatePersonRecaps(Long personId, LocalDate from) {
    updatePersonSituationEngine(personId, from, Optional.<LocalDate>absent(), true, true);
  }

  /**
   * Aggiorna la situazione della persona a partire dalla data from.
   *
   * @param personId id della persona
   * @param from data dalla quale effettuare i ricalcoli
   */
  public void updatePersonSituation(Long personId, LocalDate from) {
    updatePersonSituationEngine(personId, from, Optional.<LocalDate>absent(), false, true);
  }

  /**
   * Aggiorna la situazione della persona a partire dalla data from dopo una modifica alle sole
   * timbrature. La situazione ferie in cache resta valida e non viene ricalcolata: dipende da
   * assenze, contratti, piani ferie, figli e inizializzazioni, che una timbratura non cambia.
   * Il ricalcolo dei giorni tocca solo i permessi brevi (PB) e i minuti delle assenze che
   * riducono lo straordinario, che non contano per le ferie (#711). La cache viene comunque
   * svuotata se la scan delle assenze corregge dei completamenti, cancellando o creando
   * assenze.
   *
   * @param personId id della persona
   * @param from data dalla quale effettuare i ricalcoli
   */
  public void updatePersonSituationAfterStampings(Long personId, LocalDate from) {
    updatePersonSituationEngine(personId, from, Optional.<LocalDate>absent(), false, false);
  }

  /**
   * Aggiorna la situazione del contratto a partire dalla data from.
   *
   * @param contract contract
   * @param from la data da cui far partire l'aggiornamento.
   */
  public void updateContractSituation(Contract contract, LocalDate from) {

    LocalDate to = wrapperFactory.create(contract).getContractDatabaseInterval().getEnd();
    updatePersonSituationEngine(contract.getPerson().id, from, Optional.fromNullable(to), false,
        true);
  }

  /**
   * Ricalcola i riepiloghi mensili del contratto a partire dalla data from.
   *
   * @param contract contract
   * @param from la data da cui far partire l'aggiornamento.
   */
  public void updateContractRecaps(Contract contract, LocalDate from) {

    LocalDate to = wrapperFactory.create(contract).getContractDatabaseInterval().getEnd();
    updatePersonSituationEngine(contract.getPerson().id, from, Optional.fromNullable(to), true,
        true);
  }

  /**
   * Effettua la ricomputazione.
   */
  public void performRecomputation(IPropertiesInPeriodOwner target,
      List<RecomputationType> recomputationTypes, LocalDate recomputeFrom) {

    if (recomputationTypes.isEmpty()) {
      return;
    }
    if (recomputeFrom == null) {
      return;
    }

    List<Person> personToRecompute = Lists.newArrayList();

    if (target instanceof Office) {
      //La relazione con le persone è periodicizzata: vanno ricalcolate tutte le persone
      //che afferiscono alla sede in un qualsiasi momento a partire da recomputeFrom,
      //comprese quindi quelle che nel frattempo sono state trasferite altrove.
      personToRecompute = ((Office) target).getPersonOffices().stream()
          .filter(personOffice -> personOffice.getEndDate() == null
              || !personOffice.getEndDate().isBefore(recomputeFrom))
          .map(PersonOffice::getPerson)
          .distinct()
          .collect(Collectors.toList());
    } else if (target instanceof Person) {
      personToRecompute.add((Person) target);
    }

    for (Person person : personToRecompute) {
      if (recomputationTypes.contains(RecomputationType.DAYS)) {
        updatePersonSituation(person.id, recomputeFrom);
      } else if (recomputationTypes.contains(RecomputationType.RESIDUAL_HOURS)
          || recomputationTypes.contains(RecomputationType.RESIDUAL_MEALTICKETS)) {
        updatePersonRecaps(person.id, recomputeFrom);
      }
      JPA.em().flush();
      JPA.em().clear();
    }
  }


  private void updatePersonSituationEngine(Long personId, LocalDate from, Optional<LocalDate> to,
      boolean updateOnlyRecaps, boolean updateVacations) {

    final Person person = personDao.fetchPersonForComputation(personId, Optional.fromNullable(from),
        Optional.<LocalDate>absent());
    
    log.debug("Lanciato aggiornamento situazione {} da {} a oggi", person.getFullname(), from);

    if (person.getQualification() == null) {
      log.warn("... annullato ricalcolo per {} in quanto priva di qualifica", person.getFullname());
      return;
    }

    IWrapperPerson wrPerson = wrapperFactory.create(person);

    // Gli intervalli di ricalcolo dei person day.
    LocalDate lastPersonDayToCompute = LocalDate.now();
    if (to.isPresent() && to.get().isBefore(lastPersonDayToCompute)) {
      lastPersonDayToCompute = to.get();
    }
    LocalDate date = personFirstDateForEpasComputation(person, Optional.fromNullable(from));

    // I person day sono caricati un mese alla volta e, a ogni cambio di mese, quelli già
    // ricalcolati vengono tolti dal contesto di persistenza: ogni save() fa un flush, che
    // controlla tutte le entità del contesto, e con tutti i giorni del periodo caricati il tempo
    // del ricalcolo cresceva con il quadrato dei giorni (#794).
    HashMap<LocalDate, PersonDay> personDaysMap = Maps.newHashMap();
    // Le entità che il chiamante aveva già nel contesto restano gestite.
    final Set<Object> callerEntities = managedEntities();
    final List<PersonDay> computedPersonDays = Lists.newArrayList();

    log.trace("... fetch dei dati conclusa, inizio dei ricalcoli.");

    PersonDay previous = null;
    
    if (!updateOnlyRecaps) {

      boolean firstDay = true;
      while (!date.isAfter(lastPersonDayToCompute)) {

        if (firstDay || date.getDayOfMonth() == 1) {
          releaseComputedPersonDays(computedPersonDays, previous, callerEntities);
          loadMonthPersonDays(person, date, lastPersonDayToCompute, personDaysMap);
          firstDay = false;
        }

        if (!wrPerson.isActiveInDay(date)) {
          date = date.plusDays(1);
          previous = null;
          continue;
        }

        // Prendere da map
        PersonDay personDay = personDaysMap.get(date);
        if (personDay == null) {
          personDay = new PersonDay(person, date);
        }

        IWrapperPersonDay wrPersonDay = wrapperFactory.create(personDay);

        if (previous != null) {
          // set previous for progressive
          wrPersonDay.setPreviousForProgressive(Optional.fromNullable(previous));
          // set previous for night stamp
          wrPersonDay.setPreviousForNightStamp(Optional.fromNullable(previous));
        }

        populatePersonDay(wrPersonDay);

        previous = personDay;
        computedPersonDays.add(personDay);
        date = date.plusDays(1);
      }

      log.trace("... ricalcolo dei giorni lavorativi conclusa.");
    }
        
    // (3) Ricalcolo dei residui per mese        
    populateContractMonthRecapByPerson(person, new YearMonth(from));

    // (4) Scan degli errori sulle assenze
    final boolean absencesFixed = scanWithoutAutoFlush(person, from);
    
    // (5) Svuotamento della cache ferie e ricalcolo in background, solo se la modifica può
    // cambiare la situazione ferie: anche dopo le sole timbrature, se la scan ha corretto
    // delle assenze (#711)
    final boolean vacationsChanged = updateVacations || absencesFixed;
    final Optional<Contract> contract = vacationsChanged
        ? wrPerson.getCurrentContract() : Optional.<Contract>absent();
    if (vacationsChanged) {
      absenceService.emptyVacationCache(person, from);
    }

    if (contract.isPresent()) {
      // Il job cattura solo l'id: il contratto viene ricaricato dopo il commit.
      final Long contractId = contract.get().id;
      AfterCommitJobs.schedule(new Job<Void>() {
        @Override
        public void doJob() {
          Verify.verifyNotNull(contractId);
          Contract currentContract = Contract.findById(contractId);
          Verify.verifyNotNull(currentContract, 
              String.format("currentcontract is null, contract.id = %s", contractId));
          GroupAbsenceType vacationGroup = absenceComponentDao
              .groupAbsenceTypeByName(DefaultGroup.FERIE_CNR.name()).get();
          absenceService.buildVacationSituation(currentContract, LocalDate.now().getYear(),
              vacationGroup, Optional.absent(), true);
        }
      });
    }
    // (6) Ricontrollo dei turni della persona nei giorni ricalcolati
    checkPersonShifts(person, from, lastPersonDayToCompute);

    log.trace("... ricalcolo dei riepiloghi conclusa.");
  }

  /**
   * Le entità presenti nel contesto di persistenza, confrontate per identità: nel contesto
   * ogni riga corrisponde a una sola istanza.
   */
  private static Set<Object> managedEntities() {
    final Set<Object> entities = Collections.newSetFromMap(new IdentityHashMap<>());
    entities.addAll(JPA.em().unwrap(SessionImplementor.class).getPersistenceContext()
        .getEntitiesByKey().values());
    return entities;
  }

  /**
   * Salva i person day già ricalcolati e li toglie dal contesto di persistenza, insieme a
   * timbrature, assenze e problemi, che non hanno il cascade DETACH. Restano gestiti il giorno
   * precedente, che serve al calcolo del giorno successivo, e le entità che il chiamante può
   * avere in mano (vedi {@link #isCallers}), che potrebbe ancora usare e modificare.
   *
   * @param computed i person day ricalcolati, svuotato e poi riempito con il solo previous
   * @param previous l'ultimo person day ricalcolato
   * @param callerEntities le entità da lasciare nel contesto
   */
  private static void releaseComputedPersonDays(List<PersonDay> computed, PersonDay previous,
      Set<Object> callerEntities) {
    if (computed.isEmpty()) {
      return;
    }
    final EntityManager em = JPA.em();
    em.flush();
    final PersistenceContext context =
        em.unwrap(SessionImplementor.class).getPersistenceContext();
    for (PersonDay personDay : computed) {
      if (personDay == previous || isCallers(personDay, callerEntities, context)) {
        continue;
      }
      detachUnlessCallers(em, personDay.getStampings(), callerEntities, context);
      detachUnlessCallers(em, personDay.getAbsences(), callerEntities, context);
      detachUnlessCallers(em, personDay.getTroubles(), callerEntities, context);
      em.detach(personDay);
    }
    computed.clear();
    if (previous != null) {
      computed.add(previous);
    }
  }

  private static void detachUnlessCallers(EntityManager em, List<?> entities,
      Set<Object> callerEntities, PersistenceContext context) {
    for (Object entity : entities) {
      if (!isCallers(entity, callerEntities, context)) {
        em.detach(entity);
      }
    }
  }

  /**
   * Se l'entità può essere in mano al chiamante: era nel contesto prima del ricalcolo, oppure
   * nel contesto c'è un suo proxy. Un'entità raggiunta da una relazione LAZY (per esempio il
   * person day di una timbratura) è un proxy, che non compare tra le entità del contesto, e la
   * query del ricalcolo restituisce quel proxy invece dell'istanza.
   */
  private static boolean isCallers(Object entity, Set<Object> callerEntities,
      PersistenceContext context) {
    final Object instance = entity instanceof HibernateProxy
        ? ((HibernateProxy) entity).getHibernateLazyInitializer().getImplementation()
        : entity;
    if (callerEntities.contains(instance)) {
      return true;
    }
    final EntityEntry entry = context.getEntry(instance);
    return entry != null && context.getProxy(entry.getEntityKey()) != null;
  }

  /**
   * Carica nella mappa (svuotata) i person day della persona dal giorno date alla fine del suo
   * mese, al più fino a last.
   */
  private void loadMonthPersonDays(Person person, LocalDate date, LocalDate last,
      HashMap<LocalDate, PersonDay> personDaysMap) {
    personDaysMap.clear();
    LocalDate monthEnd = date.dayOfMonth().withMaximumValue();
    if (monthEnd.isAfter(last)) {
      monthEnd = last;
    }
    for (PersonDay personDay : personDayDao.getPersonDayInPeriod(person, date,
        Optional.of(monthEnd))) {
      personDaysMap.put(personDay.getDate(), personDay);
    }
  }

  /**
   * Scan delle assenze senza flush automatico prima delle query.
   *
   * <p>Lo scanner esegue molte query e, con il flush automatico, prima di ognuna Hibernate
   * controlla tutte le entità del contesto, che dopo il ricalcolo dei riepiloghi comprende
   * tutti i giorni del periodo (#794). Le scritture dello scanner (completamenti e problemi
   * delle assenze) passano da save() e delete() di Play, che fanno un flush esplicito: le
   * query successive le vedono comunque.</p>
   *
   * @return true se lo scanner ha cancellato o creato delle assenze
   */
  private boolean scanWithoutAutoFlush(Person person, LocalDate from) {
    final Session session = JPA.em().unwrap(Session.class);
    final FlushMode flushMode = session.getHibernateFlushMode();
    session.flush();
    session.setHibernateFlushMode(FlushMode.MANUAL);
    final boolean absencesChanged;
    try {
      absencesChanged = absenceService.scanner(person, from).isAbsencesChanged();
    } finally {
      session.setHibernateFlushMode(flushMode);
    }
    session.flush();
    return absencesChanged;
  }

  /**
   * Ricontrolla i turni della persona dal giorno from al giorno to compresi. Le timbrature
   * arrivano di solito nel giorno stesso del turno, quando i controlli sulle tolleranze non
   * possono ancora essere fatti (il turno è segnato come giorno futuro): i turni vanno quindi
   * ricontrollati nei ricalcoli successivi, compreso quello notturno.
   * Il turno del giorno from è controllato sempre, come in passato. Gli altri sono
   * ricontrollati solo dal primo giorno del mese precedente (la finestra del ricalcolo
   * notturno), per non cambiare le segnalazioni dei turni storici nei ricalcoli che partono da
   * molto indietro, e solo se il mese dell'attività non è già stato approvato, per non
   * modificare le segnalazioni su cui sono state calcolate le competenze.
   *
   * @param person la persona di cui ricontrollare i turni
   * @param from il primo giorno da ricontrollare
   * @param to l'ultimo giorno da ricontrollare (se precedente a from si controlla solo from,
   *     ad esempio per un'assenza inserita in un giorno futuro)
   */
  private void checkPersonShifts(Person person, LocalDate from, LocalDate to) {
    final LocalDate last = to.isBefore(from) ? from : to;
    final LocalDate windowStart = shiftRecheckWindowStart();
    for (PersonShiftDay shift : personShiftDayDao.listByPeriod(person, from, last)) {
      if (shift.getShiftType() == null) {
        continue;
      }
      if (shift.getDate().equals(from)
          || (!shift.getDate().isBefore(windowStart)
              && !shift.getShiftType().approvedOn(shift.getDate()))) {
        shiftManager2.checkShiftValid(shift);
      }
    }
  }

  /**
   * Il primo giorno da cui i ricalcoli ricontrollano i turni: il primo giorno del mese
   * precedente, lo stesso da cui parte il ricalcolo notturno.
   */
  public static LocalDate shiftRecheckWindowStart() {
    return LocalDate.now().minusMonths(1).dayOfMonth().withMinimumValue();
  }

  /**
   * Il primo giorno di ricalcolo ePAS per la persona. <br> La data più recente fra: 1) from <br> 2)
   * inizio utilizzo software per l'office della persona <br> 3) creazione della persona.
   */
  private LocalDate personFirstDateForEpasComputation(Person person, Optional<LocalDate> from) {

    LocalDate officeLimit = person.getOffice().getBeginDate();

    // Calcolo a partire da
    LocalDate lowerBoundDate = new LocalDate(person.getBeginDate());

    if (officeLimit.isAfter(lowerBoundDate)) {
      lowerBoundDate = officeLimit;
    }

    if (from.isPresent() && from.get().isAfter(lowerBoundDate)) {
      lowerBoundDate = from.get();
    }

    return lowerBoundDate;
  }


  /**
   * Azzera i giorni della persona a partire dalla data from che non ricadono in alcun contratto
   * (ad esempio i giorni successivi alla chiusura di un contratto), in modo che non maturino
   * residuo. Il ricalcolo della situazione salta i giorni fuori contratto, che altrimenti
   * resterebbero con i valori calcolati quando il contratto era ancora attivo.
   *
   * @param person la persona
   * @param from la data da cui azzerare i giorni fuori contratto
   * @return il numero di giorni azzerati
   */
  public int resetPersonDaysOutOfContract(Person person, LocalDate from) {
    int count = 0;
    for (PersonDay personDay : personDayDao.getPersonDayInPeriod(person, from,
        Optional.<LocalDate>absent())) {
      IWrapperPersonDay pd = wrapperFactory.create(personDay);
      if (!pd.getPersonDayContract().isPresent() && !isReset(personDay)) {
        resetPersonDay(personDay);
        count++;
      }
    }
    if (count > 0) {
      log.info("Azzerati {} giorni fuori contratto di {} a partire dal {}", count,
          person.getFullname(), from);
    }
    return count;
  }

  private boolean isReset(PersonDay personDay) {
    return !personDay.isHoliday() && Integer.valueOf(0).equals(personDay.getTimeAtWork())
        && Integer.valueOf(0).equals(personDay.getProgressive())
        && Integer.valueOf(0).equals(personDay.getDifference())
        && personDay.getStampModificationType() == null
        && (personDay.isTicketForcedByAdmin() || !personDay.isTicketAvailable());
  }

  /**
   * Azzera i valori calcolati del giorno (tempo a lavoro, differenza, progressivo, buono pasto
   * se non forzato) e lo persiste.
   */
  private void resetPersonDay(PersonDay personDay) {
    personDay.setHoliday(false);
    personDay.setTimeAtWork(0);
    personDay.setProgressive(0);
    personDay.setDifference(0);
    personDayManager.setTicketStatusIfNotForced(personDay,
        MealTicketBehaviour.notAllowMealTicket);
    personDay.setStampModificationType(null);
    personDay.save();
  }

  /**
   * (1) Controlla che il personDay sia ben formato (altrimenti lo inserisce nella tabella
   * PersonDayInTrouble) (2) Popola i valori aggiornati del person day e li persiste nel db.
   */
  private void populatePersonDay(IWrapperPersonDay pd) {

    // isHoliday = personManager.isHoliday(this.value.person, this.value.date);

    // il contratto non esiste più nel giorno perchè è stata inserita data terminazione
    if (!pd.getPersonDayContract().isPresent()) {
      resetPersonDay(pd.getValue());
      return;
    }

    // Nel caso in cui il personDay non sia successivo a sourceContract imposto i valori a 0
    if (pd.getPersonDayContract().isPresent()
        && pd.getPersonDayContract().get().getSourceDateResidual() != null
        && pd.getValue().getDate().isBefore(pd.getPersonDayContract()
            .get().getSourceDateResidual())) {
      resetPersonDay(pd.getValue());
      return;
    }

    // decido festivo / lavorativo
    pd.getValue().setHoliday(personDayManager
        .isHoliday(pd.getValue().getPerson(), pd.getValue().getDate()));
    pd.getValue().save();

    // controllo uscita notturna
    handlerNightStamp(pd);

    log.trace("populatePersonDay {}", pd.getValue());
    Preconditions.checkArgument(pd.getWorkingTimeTypeDay().isPresent(),
        String.format("getWorkingTimeTypeDay di %s non presente per il giorno %s",
            pd.getValue().getPerson().getFullname(), pd.getValue().getDate()));

    LocalTimeInterval lunchInterval = (LocalTimeInterval) configurationManager.configValue(
        pd.getValue().getPerson().getOfficeAtOrCurrent(pd.getValue().getDate()),
        EpasParam.LUNCH_INTERVAL, pd.getValue().getDate());

    
    LocalTimeInterval workInterval = null;
    Optional<PersonalWorkingTime> pwt = pd.getPersonalWorkingTime();
    if (pwt.isPresent()) {
      workInterval = new LocalTimeInterval(pwt.get().getTimeSlot().getBeginSlot(), 
          pwt.get().getTimeSlot().getEndSlot());
    } else {
      workInterval = (LocalTimeInterval) configurationManager.configValue(
        pd.getValue().getPerson().getOfficeAtOrCurrent(pd.getValue().getDate()),
        EpasParam.WORK_INTERVAL, pd.getValue().getDate());
    }
    
    personDayManager.updateTimeAtWork(pd.getValue(), pd.getWorkingTimeTypeDay().get(),
        pd.isFixedTimeAtWork(), lunchInterval.from, lunchInterval.to, workInterval.from,
        workInterval.to, Optional.absent());
   
    personDayManager.updateDifference(pd.getValue(), pd.getWorkingTimeTypeDay().get(),
        pd.isFixedTimeAtWork(), lunchInterval.from, lunchInterval.to, workInterval.from,
        workInterval.to, Optional.absent());
   
    personDayManager.updateProgressive(pd.getValue(), pd.getPreviousForProgressive());
    
    personDayManager.checkAndManageMandatoryTimeSlot(pd.getValue());

    // controllo problemi strutturali del person day
    if (pd.getValue().getDate().isBefore(LocalDate.now())) {
      personDayManager.checkForPersonDayInTrouble(pd);
    }

    pd.getValue().save();
  }
  
 

  /**
   * Se al giorno precedente l'ultima timbratura è una entrata disaccoppiata e nel giorno attuale vi
   * è una uscita nei limiti notturni in configurazione, allora vengono aggiunte le timbrature
   * default a 00:00.
   */
  private void handlerNightStamp(IWrapperPersonDay pd) {

    if (pd.isFixedTimeAtWork()) {
      return;
    }

    if (!pd.getPreviousForNightStamp().isPresent()) {
      return;
    }

    PersonDay previous = pd.getPreviousForNightStamp().get();

    Stamping lastStampingPreviousDay = wrapperFactory.create(previous).getLastStamping();

    if (lastStampingPreviousDay != null && lastStampingPreviousDay.isIn()) {

      // TODO: controllare, qui esiste un caso limite. Considero pd.date o previous.date?
      LocalTime maxHour = (LocalTime) configurationManager
          .configValue(pd.getValue().getPerson().getOfficeAtOrCurrent(pd.getValue().getDate()),
          EpasParam.HOUR_MAX_TO_CALCULATE_WORKTIME, pd.getValue().getDate());

      Collections.sort(pd.getValue().getStampings());

      if (pd.getValue().getStampings().size() > 0 
          && pd.getValue().getStampings().get(0).getWay() == WayType.out
          && maxHour.isAfter(pd.getValue().getStampings().get(0).getDate().toLocalTime())) {

        StampModificationType smtMidnight = stampTypeManager.getStampMofificationType(
            StampModificationTypeCode.TO_CONSIDER_TIME_AT_TURN_OF_MIDNIGHT);

        // timbratura chiusura giorno precedente
        Stamping exitStamp = new Stamping(previous, new LocalDateTime(previous.getDate().getYear(),
            previous.getDate().getMonthOfYear(), previous.getDate().getDayOfMonth(), 23, 59));

        exitStamp.setWay(WayType.out);
        exitStamp.setMarkedByAdmin(false);
        exitStamp.setStampModificationType(smtMidnight);
        exitStamp.setNote(
            "Ora inserita automaticamente per considerare il tempo di lavoro a cavallo della "
                + "mezzanotte");
        exitStamp.setPersonDay(previous);
        exitStamp.save();
        previous.getStampings().add(exitStamp);
        previous.save();

        populatePersonDay(wrapperFactory.create(previous));

        // timbratura apertura giorno attuale
        Stamping enterStamp =
            new Stamping(
                pd.getValue(), new LocalDateTime(pd.getValue().getDate().getYear(),
                pd.getValue().getDate().getMonthOfYear(),
                pd.getValue().getDate().getDayOfMonth(), 0, 0));

        enterStamp.setWay(WayType.in);
        enterStamp.setMarkedByAdmin(false);

        enterStamp.setStampModificationType(smtMidnight);

        enterStamp.setNote(
            "Ora inserita automaticamente per considerare il tempo di lavoro a cavallo "
                + "della mezzanotte");

        enterStamp.save();
      }
    }
  }

  /**
   * Costruisce i riepiloghi mensili dei contratti della persona a partire da yearMonthFrom.
   */
  private void populateContractMonthRecapByPerson(Person person, YearMonth yearMonthFrom) {
    
    for (Contract contract : person.getContracts()) {

      IWrapperContract wrContract = wrapperFactory.create(contract);

      // I riepiloghi arrivano al più al mese corrente o, se precedente, al mese di fine
      // contratto. Da un mese successivo non c'è nulla da costruire: senza questo controllo,
      // mancando il riepilogo del mese precedente, verrebbero ricostruiti tutti i riepiloghi
      // del contratto (#710).
      if (!yearMonthFrom.isAfter(wrContract.getLastMonthToRecap())) {

        if (contract.getExtendedVacationPeriods().isEmpty()) {
          log.error("No vacation period {}", contract.toString());
          continue;
        }
        
        // Le variazioni servono a tutti i riepiloghi ricostruiti, fino all'ultimo mese da
        // riepilogare: ogni riepilogo considera solo quelle del proprio mese.
        LocalDate begin = person.getOffice().getBeginDate();
        LocalDate end = wrContract.getLastMonthToRecap().toLocalDate(1)
            .dayOfMonth().withMaximumValue();
        
        List<Absence> absences = absenceDao.absenceInPeriod(person, begin, end, "91CE");
        List<TimeVariation> list = absences.stream()
            .flatMap(abs -> abs.getTimeVariations().stream()
                .filter(tv -> !tv.getDateVariation().isBefore(begin) 
                    && !tv.getDateVariation().isAfter(end)))
            .collect(Collectors.toList());
        
        
        populateContractMonthRecap(wrContract, Optional.fromNullable(yearMonthFrom), list);
      }
    }
    
    
  }

  /**
   * Costruzione di un ContractMonthRecap pulito. <br> Se esiste già un oggetto per il contract e
   * yearMonth specificati viene azzerato.
   */
  private ContractMonthRecap buildContractMonthRecap(IWrapperContract contract,
      YearMonth yearMonth) {

    Optional<ContractMonthRecap> cmrOld = contract.getContractMonthRecap(yearMonth);

    if (cmrOld.isPresent()) {
      cmrOld.get().clean();
      return cmrOld.get();
    }

    ContractMonthRecap cmr = new ContractMonthRecap();
    cmr.setYear(yearMonth.getYear());
    cmr.setMonth(yearMonth.getMonthOfYear());
    cmr.setContract(contract.getValue());

    return cmr;
  }

  /**
   * Costruttore dei riepiloghi mensili per contract. <br> Se il contratto non è inizializzato
   * correttamente non effettua alcun ricalcolo. <br> Se yearMonthFrom è absent() calcola tutti i
   * riepiloghi dall'inizio del contratto. <br> Se yearMonthFrom è present() calcola tutti i
   * riepiloghi da yearMonthFrom. <br> Se yearMonthFrom è successivo all'ultimo mese da riepilogare
   * non c'è nulla da costruire (#710). <br> Se non esiste il riepilogo precedente a yearMonthFrom
   * ricostruisce tutti i riepiloghi dall'inizio del contratto, che includono già yearMonthFrom e
   * i mesi successivi (succede quando mancano riepiloghi passati).
   */
  private void populateContractMonthRecap(IWrapperContract contract,
      Optional<YearMonth> yearMonthFrom, List<TimeVariation> timeVariationList) {

    // Conterrà il riepilogo precedente di quello da costruire all'iterazione n.
    Optional<ContractMonthRecap> previousMonthRecap = Optional.<ContractMonthRecap>absent();

    Optional<YearMonth> firstContractMonthRecap = contract.getFirstMonthToRecap();
    if (!firstContractMonthRecap.isPresent()) {
      // Non ho inizializzazione.
      return;
    }

    // Ultimo mese da costruire: il mese corrente o, se precedente, quello di fine contratto.
    YearMonth lastMonthToCompute = contract.getLastMonthToRecap();
    if (yearMonthFrom.isPresent() && yearMonthFrom.get().isAfter(lastMonthToCompute)) {
      // Nessun riepilogo da costruire (#710).
      return;
    }

    // Analisi della richiesta. Inferisco il primo mese da riepilogare.

    // Di default costruisco il primo mese da riepilogare del contratto.
    YearMonth yearMonthToCompute = firstContractMonthRecap.get();

    // Se ho specificato un mese in particolare
    // che necessita di un riepilogo precedente verifico che esso esista!
    if (yearMonthFrom.isPresent() && yearMonthFrom.get().isAfter(firstContractMonthRecap.get())) {

      yearMonthToCompute = yearMonthFrom.get();
      previousMonthRecap = contract.getContractMonthRecap(yearMonthFrom.get().minusMonths(1));
      if (!previousMonthRecap.isPresent()) {
        // Ho chiesto un mese specifico ma non ho il riepilogo precedente
        // per costruirlo. Soluzione: costruisco tutti i riepiloghi del contratto.
        // La ricostruzione completa arriva fino a lastMonthToCompute: proseguire
        // ricalcolerebbe yearMonthFrom senza riepilogo precedente, azzerando i residui.
        populateContractMonthRecap(contract, Optional.<YearMonth>absent(), timeVariationList);
        return;
      }
    } else if (contract.getValue().getSourceDateResidual() != null
        && yearMonthToCompute.isEqual(new YearMonth(contract.getValue().getSourceDateResidual()))) {

      // Il calcolo del riepilogo del mese che ricade nel sourceDateResidual
      // è particolare e va gestito con un metodo dedicato.

      previousMonthRecap =
          Optional.fromNullable(populateContractMonthFromSource(contract, yearMonthToCompute));
      yearMonthToCompute = yearMonthToCompute.plusMonths(1);
    }

    // Ciclo sui mesi successivi fino all'ultimo mese da costruire

    // Contiene il riepilogo da costruire.
    ContractMonthRecap currentMonthRecap;

    while (!yearMonthToCompute.isAfter(lastMonthToCompute)) {

      currentMonthRecap = buildContractMonthRecap(contract, yearMonthToCompute);

      LocalDate lastDayInYearMonth =
          new LocalDate(yearMonthToCompute.getYear(), yearMonthToCompute.getMonthOfYear(), 1)
              .dayOfMonth().withMaximumValue();
      
      // (2) RESIDUI
      List<Absence> otherCompensatoryRest = Lists.newArrayList();
      
      Optional<ContractMonthRecap> recap =
          contractMonthRecapManager.computeResidualModule(currentMonthRecap, previousMonthRecap,
              yearMonthToCompute, lastDayInYearMonth, otherCompensatoryRest, 
              Optional.fromNullable(timeVariationList));

      recap.get().save();
      contract.getValue().getContractMonthRecaps().add(recap.get());
      contract.getValue().save();

      previousMonthRecap = Optional.fromNullable(currentMonthRecap);
      yearMonthToCompute = yearMonthToCompute.plusMonths(1);
    }
  }

  /**
   * Costruzione del riepilogo mensile nel caso particolare di inzializzazione del contratto nel
   * mese<br> 1) Se l'inizializzazione è l'ultimo giorno del mese costruisce il riepilogo copiando
   * le informazioni in esso contenute. <br> 2) Se l'inizializzazione non è l'ultimo giorno del mese
   * combina le informazioni presenti in inizializzazione e quelle in database (a partire dal giorno
   * successivo alla inizializzazione). <br>
   */
  private ContractMonthRecap populateContractMonthFromSource(IWrapperContract contract,
      YearMonth yearMonthToCompute) {

    // Caso semplice ultimo giorno del mese
    LocalDate lastDayInSourceMonth =
        contract.getValue().getSourceDateResidual().dayOfMonth().withMaximumValue();

    if (lastDayInSourceMonth.isEqual(contract.getValue().getSourceDateResidual())) {
      ContractMonthRecap cmr = buildContractMonthRecap(contract, yearMonthToCompute);

      cmr.setRemainingMinutesCurrentYear(
          contract.getValue().getSourceRemainingMinutesCurrentYear());
      cmr.setRemainingMinutesLastYear(contract.getValue().getSourceRemainingMinutesLastYear());
      cmr.setRecoveryDayUsed(contract.getValue().getSourceRecoveryDayUsed());

      if (contract.getValue().getSourceDateMealTicket() != null 
          && contract.getValue().getSourceDateResidual()
          .isEqual(contract.getValue().getSourceDateMealTicket())) {
        cmr.setBuoniPastoDaInizializzazione(contract.getValue().getSourceRemainingMealTicket());
        cmr.setRemainingMealTickets(contract.getValue().getSourceRemainingMealTicket());
      } else {
        // Non hanno significato, il riepilogo dei residui dei buoni pasto
        // inizia successivamente.
        cmr.setBuoniPastoDaInizializzazione(0);
        cmr.setRemainingMealTickets(0);
      }
      cmr.save();
      contract.getValue().getContractMonthRecaps().add(cmr);
      contract.getValue().save();
      return cmr;
    }

    // Caso complesso, combinare inizializzazione e database.

    ContractMonthRecap cmr = buildContractMonthRecap(contract, yearMonthToCompute);

    contract.getValue().getContractMonthRecaps().add(cmr);
    cmr.save();

    // Informazioni relative ai residui
    List<Absence> otherCompensatoryRest = Lists.newArrayList();
    contractMonthRecapManager.computeResidualModule(cmr, Optional.<ContractMonthRecap>absent(),
        yearMonthToCompute, new LocalDate().minusDays(1), otherCompensatoryRest, Optional.absent());

    cmr.save();

    contract.getValue().save();
    return cmr;

  }

}