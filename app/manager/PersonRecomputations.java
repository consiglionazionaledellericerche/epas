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

package manager;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.base.Optional;
import com.google.common.base.Stopwatch;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.Lists;
import dao.wrapper.IWrapperFactory;
import helpers.jpa.AfterCommitJobs;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import javax.inject.Inject;
import javax.inject.Provider;
import javax.inject.Singleton;
import javax.persistence.OptimisticLockException;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import manager.configurations.EpasParam.RecomputationType;
import models.Contract;
import models.Office;
import models.Person;
import models.base.IPropertiesInPeriodOwner;
import org.hibernate.StaleStateException;
import org.joda.time.LocalDate;
import play.Play;
import play.db.jpa.JPA;
import play.db.jpa.NoTransaction;
import play.jobs.Job;

/**
 * Ricalcoli delle persone eseguiti dopo il commit della richiesta, fuori dalla richiesta HTTP:
 * quelli di un contratto dopo le sue modifiche (#794) e quelli della situazione delle persone dopo
 * la modifica di un parametro della sede o della persona (#732).
 *
 * <p>Un ricalcolo che parte da molto nel passato può durare a lungo, e quello di una sede ripete
 * il ricalcolo per tutte le sue persone: eseguito nella richiesta occupa il thread e la
 * connessione e tiene bloccate le righe dei giorni fino al commit, e i salvataggi concorrenti
 * falliscono o aspettano. Qui ogni ricalcolo di una persona parte dopo il commit della richiesta
 * che lo chiede, in un job con una propria transazione.</p>
 *
 * <p>Per ogni persona c'è al più un ricalcolo in esecuzione: le richieste successive aspettano in
 * coda e quelle consecutive sullo stesso contratto (o sulla situazione della persona), non ancora
 * partite, vengono unite. I job di
 * ricalcolo contemporanei sono al più {@value #DEFAULT_RUNNERS}, o quanti indicati da
 * {@value #MAX_RUNNERS_PROPERTY}. Se il ricalcolo fallisce per un conflitto con un salvataggio
 * concorrente viene ripetuto una volta. Se fallisce, il cartellino della persona lo segnala finché
 * un ricalcolo successivo non termina correttamente.</p>
 *
 * <p>Lo stato è nella memoria dell'applicazione: con più istanze dell'applicazione i ricalcoli
 * della stessa persona sono serializzati solo all'interno di ciascuna istanza, e quelli in coda
 * si perdono se l'applicazione viene riavviata.</p>
 */
@Slf4j
@Singleton
public class PersonRecomputations {

  private static final int MAX_ATTEMPTS = 2;

  /**
   * Il numero massimo di job di ricalcolo contemporanei: gli altri ricalcoli aspettano, per non
   * occupare tutti i thread dei job di Play e le connessioni al database.
   */
  static final String MAX_RUNNERS_PROPERTY = "recomputation.jobs";
  private static final int DEFAULT_RUNNERS = 2;

  /**
   * Le richieste di ricalcolo in coda per persona, nell'ordine di arrivo delle persone. Una
   * persona è presente finché ha un ricalcolo in coda o in esecuzione. Fa anche da lock per
   * {@link #RUNNING} e {@link #runners}.
   */
  private static final Map<Long, Deque<Request>> QUEUES = new LinkedHashMap<>();

  /**
   * Le persone con un ricalcolo in esecuzione.
   */
  private static final Set<Long> RUNNING = new HashSet<>();

  /**
   * I job di ricalcolo attivi.
   */
  private static int runners = 0;

  /**
   * Le richieste fallite per persona, finché un ricalcolo successivo che le comprende non termina
   * correttamente (vedi {@link Request#covers(Request)}): il cartellino lo segnala, perché i dati
   * non sono stati ricalcolati.
   */
  private static final Map<Long, List<Request>> FAILED = new HashMap<>();

  private final Provider<ContractManager> contractManager;
  private final Provider<ConsistencyManager> consistencyManager;
  private final Provider<IWrapperFactory> wrapperFactory;

  @Inject
  PersonRecomputations(Provider<ContractManager> contractManager,
      Provider<ConsistencyManager> consistencyManager, Provider<IWrapperFactory> wrapperFactory) {
    this.contractManager = contractManager;
    this.consistencyManager = consistencyManager;
    this.wrapperFactory = wrapperFactory;
  }

  /**
   * Il contractId delle richieste di ricalcolo della situazione della persona, per tutti i suoi
   * contratti (vedi {@link ConsistencyManager#updatePersonSituation}).
   */
  static final long PERSON_SITUATION = 0;

  /**
   * Una richiesta di ricalcolo del contratto, con gli stessi parametri di
   * {@link ContractManager#recomputeContract}, oppure della situazione della persona
   * (contractId {@link #PERSON_SITUATION}): dei giorni e dei riepiloghi, o dei soli riepiloghi se
   * onlyRecaps.
   */
  @Getter
  @ToString
  @EqualsAndHashCode
  public static final class Request {
    private final long personId;
    private final long contractId;
    private final LocalDate from;
    private final boolean newContract;
    private final boolean onlyRecaps;
    /**
     * Se la richiesta fa parte del ricalcolo di tutte le persone di una sede: le altre richieste,
     * che riguardano una sola persona, passano prima (vedi {@link PersonRecomputations#next()}).
     */
    private final boolean bulk;

    Request(long personId, long contractId, LocalDate from, boolean newContract,
        boolean onlyRecaps) {
      this(personId, contractId, from, newContract, onlyRecaps, false);
    }

    Request(long personId, long contractId, LocalDate from, boolean newContract,
        boolean onlyRecaps, boolean bulk) {
      this.bulk = bulk;
      this.personId = personId;
      this.contractId = contractId;
      this.from = from;
      this.newContract = newContract;
      this.onlyRecaps = onlyRecaps;
    }

    /**
     * La richiesta che equivale a questa seguita da other, sullo stesso contratto: parte dalla
     * data più vecchia (nessuna data vuol dire dall'inizio del contratto), cancella i riepiloghi
     * se lo chiede una delle due e ricalcola i giorni se lo chiede una delle due.
     */
    Request merge(Request other) {
      final LocalDate mergedFrom;
      if (from == null || other.from == null) {
        mergedFrom = null;
      } else {
        mergedFrom = from.isBefore(other.from) ? from : other.from;
      }
      return new Request(personId, contractId, mergedFrom, newContract && other.newContract,
          onlyRecaps && other.onlyRecaps, bulk && other.bulk);
    }

    /**
     * Se eseguire questa richiesta fa anche il lavoro di other: stesso contratto, data di
     * partenza non successiva (nessuna data vuol dire dall'inizio del contratto), riepiloghi
     * cancellati e giorni ricalcolati se other lo chiedeva.
     */
    boolean covers(Request other) {
      if (contractId != other.contractId) {
        return false;
      }
      final boolean fromCovers = from == null
          || other.from != null && !from.isAfter(other.from);
      return fromCovers && (!newContract || other.newContract)
          && (!onlyRecaps || other.onlyRecaps);
    }
  }

  /**
   * Accoda il ricalcolo del contratto, che parte dopo il commit della transazione corrente.
   *
   * @param contract il contratto, già salvato
   * @param from la data da cui ricalcolare, se assente dall'inizio del contratto
   * @param newContract se il contratto è nuovo (non ci sono riepiloghi da cancellare)
   * @param onlyRecaps se ricalcolare solo i riepiloghi mensili
   */
  public void recomputeContract(Contract contract, Optional<LocalDate> from, boolean newContract,
      boolean onlyRecaps) {
    recomputeContract(contract, from, newContract, onlyRecaps, false);
  }

  /**
   * Accoda il ricalcolo del contratto, che parte dopo il commit della transazione corrente.
   *
   * @param contract il contratto, già salvato
   * @param from la data da cui ricalcolare, se assente dall'inizio del contratto
   * @param newContract se il contratto è nuovo (non ci sono riepiloghi da cancellare)
   * @param onlyRecaps se ricalcolare solo i riepiloghi mensili
   * @param bulk se il ricalcolo fa parte di un'operazione su tutta una sede, che passa dopo le
   *     richieste di una sola persona
   */
  public void recomputeContract(Contract contract, Optional<LocalDate> from, boolean newContract,
      boolean onlyRecaps, boolean bulk) {
    // senza data il ricalcolo parte dall'inizio del contratto nel database, come in
    // ContractManager.recomputeContract: la data esplicita permette di confrontare la richiesta
    // con quelle successive, che hanno sempre una data (vedi Request#covers).
    final LocalDate effectiveFrom = from.or(wrapperFactory.get().create(contract)
        .getContractDatabaseInterval().getBegin());
    final Request request = new Request(contract.getPerson().id, contract.id, effectiveFrom,
        newContract, onlyRecaps, bulk);
    // accodata solo dopo il commit: se la transazione viene annullata non resta niente in coda
    AfterCommitJobs.schedule(new RecomputationJob(ImmutableList.of(request), false));
  }

  /**
   * Accoda il ricalcolo della situazione delle persone dopo la modifica di un parametro, con le
   * stesse regole di {@link ConsistencyManager#performRecomputation}: le persone della sede o la
   * persona, i giorni e i riepiloghi se il parametro cambia i giorni, altrimenti i soli riepiloghi.
   * Il ricalcolo parte dopo il commit della transazione corrente, una persona alla volta.
   *
   * @param target la sede o la persona
   * @param recomputationTypes cosa va ricalcolato
   * @param recomputeFrom la data da cui ricalcolare, se null niente
   * @return il numero di persone di cui è stato accodato il ricalcolo
   */
  public int recomputePersons(IPropertiesInPeriodOwner target,
      List<RecomputationType> recomputationTypes, LocalDate recomputeFrom) {
    final List<Request> requests = personRequests(target, recomputationTypes, recomputeFrom);
    if (!requests.isEmpty()) {
      AfterCommitJobs.schedule(new RecomputationJob(requests, false));
    }
    return requests.size();
  }

  /**
   * Le richieste di ricalcolo della situazione delle persone, con le regole di
   * {@link ConsistencyManager#performRecomputation}.
   */
  @VisibleForTesting
  static List<Request> personRequests(IPropertiesInPeriodOwner target,
      List<RecomputationType> recomputationTypes, LocalDate recomputeFrom) {
    if (recomputationTypes.isEmpty() || recomputeFrom == null) {
      return ImmutableList.of();
    }
    final boolean days = recomputationTypes.contains(RecomputationType.DAYS);
    if (!days && !recomputationTypes.contains(RecomputationType.RESIDUAL_HOURS)
        && !recomputationTypes.contains(RecomputationType.RESIDUAL_MEALTICKETS)) {
      return ImmutableList.of();
    }
    final List<Person> persons;
    if (target instanceof Office) {
      // la relazione con le persone è periodicizzata: anche quelle trasferite altrove dopo
      // recomputeFrom (vedi ConsistencyManager.performRecomputation)
      persons = ((Office) target).getPersonsSince(recomputeFrom);
    } else if (target instanceof Person) {
      persons = ImmutableList.of((Person) target);
    } else {
      return ImmutableList.of();
    }
    return persons.stream()
        .map(person -> new Request(person.id, PERSON_SITUATION, recomputeFrom, false, !days,
            target instanceof Office))
        .collect(Collectors.toList());
  }

  /**
   * Il numero di persone tra quelle indicate con un ricalcolo in coda o in esecuzione.
   *
   * @param persons le persone, per esempio quelle di una sede
   * @return quante hanno un ricalcolo non ancora terminato
   */
  public static long recomputingCount(Collection<Person> persons) {
    synchronized (QUEUES) {
      return persons.stream().filter(person -> QUEUES.containsKey(person.id)).count();
    }
  }

  /**
   * Se la persona ha un ricalcolo in coda o in esecuzione.
   *
   * @param person la persona
   * @return true se il ricalcolo non è ancora terminato
   */
  public static boolean isRecomputing(Person person) {
    return person != null && person.id != null && isRecomputing(person.id);
  }

  /**
   * Se la persona ha un ricalcolo in coda o in esecuzione.
   *
   * @param personId l'id della persona
   * @return true se il ricalcolo non è ancora terminato
   */
  public static boolean isRecomputing(long personId) {
    synchronized (QUEUES) {
      return QUEUES.containsKey(personId);
    }
  }

  /**
   * Se un ricalcolo della persona è fallito, e da allora nessun ricalcolo che lo
   * comprende è terminato correttamente. I ricalcoli falliti di contratti che non esistono più,
   * per esempio cancellati o uniti al precedente, vengono dimenticati.
   *
   * @param person la persona
   * @return true se i dati della persona potrebbero non essere ricalcolati
   */
  public static boolean hasFailed(Person person) {
    if (person == null || person.id == null) {
      return false;
    }
    for (Request failed : failedRequests(person.id)) {
      if (failed.getContractId() != PERSON_SITUATION
          && Contract.findById(failed.getContractId()) == null) {
        forgetContract(failed);
      } else {
        return true;
      }
    }
    return false;
  }

  /**
   * Le richieste fallite della persona, non ancora coperte da un ricalcolo riuscito.
   */
  @VisibleForTesting
  static List<Request> failedRequests(long personId) {
    synchronized (QUEUES) {
      final List<Request> failed = FAILED.get(personId);
      return failed == null ? Lists.newArrayList() : Lists.newArrayList(failed);
    }
  }

  /**
   * Registra l'esito della richiesta eseguita: una richiesta riuscita toglie le richieste fallite
   * della persona che comprende.
   */
  @VisibleForTesting
  static void outcome(Request request, boolean succeeded) {
    synchronized (QUEUES) {
      final List<Request> failed = FAILED.get(request.getPersonId());
      if (succeeded) {
        if (failed != null) {
          failed.removeIf(request::covers);
          if (failed.isEmpty()) {
            FAILED.remove(request.getPersonId());
          }
        }
      } else if (failed == null) {
        FAILED.put(request.getPersonId(), Lists.newArrayList(request));
      } else {
        failed.add(request);
      }
    }
  }

  /**
   * Dimentica i ricalcoli falliti di un contratto che non esiste più.
   */
  private static void forgetContract(Request request) {
    synchronized (QUEUES) {
      final List<Request> failed = FAILED.get(request.getPersonId());
      if (failed != null) {
        failed.removeIf(other -> other.getContractId() == request.getContractId());
        if (failed.isEmpty()) {
          FAILED.remove(request.getPersonId());
        }
      }
    }
  }

  private static int maxRunners() {
    return Math.max(1, Integer.parseInt(
        Play.configuration.getProperty(MAX_RUNNERS_PROPERTY, String.valueOf(DEFAULT_RUNNERS))));
  }

  /**
   * Aggiunge la richiesta alla coda della persona. Se l'ultima richiesta in coda riguarda lo
   * stesso contratto e non è in esecuzione, le due vengono unite: una richiesta già in esecuzione
   * potrebbe aver letto i dati prima della modifica che ha chiesto la nuova.
   *
   * @param maxRunners il numero massimo di job contemporanei
   * @return true se va avviato un nuovo job
   */
  @VisibleForTesting
  static boolean enqueue(Request request, int maxRunners) {
    synchronized (QUEUES) {
      Deque<Request> queue = QUEUES.get(request.getPersonId());
      if (queue == null) {
        queue = new ArrayDeque<>();
        QUEUES.put(request.getPersonId(), queue);
      }
      final Request last = queue.peekLast();
      final boolean lastRunning = queue.size() == 1 && RUNNING.contains(request.getPersonId());
      if (last != null && !lastRunning && last.getContractId() == request.getContractId()) {
        queue.pollLast();
        queue.addLast(last.merge(request));
      } else {
        queue.addLast(request);
      }
      if (runners < maxRunners) {
        runners++;
        return true;
      }
      return false;
    }
  }

  /**
   * Restituisce i posti tra i job attivi di job che non eseguono più richieste.
   */
  @VisibleForTesting
  static void releaseSlots(int slots) {
    synchronized (QUEUES) {
      runners = Math.max(0, runners - slots);
    }
  }

  /**
   * Accoda le richieste.
   *
   * @param maxRunners il numero massimo di job contemporanei
   * @return il numero di nuovi posti tra i job attivi concessi alle richieste
   */
  @VisibleForTesting
  static int enqueueAll(List<Request> requests, int maxRunners) {
    int slots = 0;
    for (Request request : requests) {
      log.info("Ricalcolo accodato: {}", request);
      if (enqueue(request, maxRunners)) {
        slots++;
      }
    }
    return slots;
  }

  /**
   * La prossima richiesta da eseguire: la prima della persona in attesa da più tempo che non ha
   * già un ricalcolo in esecuzione, dando la precedenza alle richieste che non fanno parte del
   * ricalcolo di una sede. La richiesta resta in coda, così che la persona risulti in
   * ricalcolo, finché non viene chiamato {@link #done(Request)}. Se non ci sono richieste il job
   * termina.
   */
  @VisibleForTesting
  static Optional<Request> next() {
    synchronized (QUEUES) {
      // prima le richieste di una sola persona (un contratto, un parametro della persona), poi
      // quelle del ricalcolo di una sede, che possono essere centinaia
      for (boolean bulk : new boolean[] {false, true}) {
        for (Map.Entry<Long, Deque<Request>> entry : QUEUES.entrySet()) {
          // una persona con anche una sola richiesta non di sede passa prima: le sue richieste
          // vanno comunque eseguite in ordine
          if (!RUNNING.contains(entry.getKey())
              && entry.getValue().stream().allMatch(Request::isBulk) == bulk) {
            RUNNING.add(entry.getKey());
            return Optional.of(entry.getValue().peekFirst());
          }
        }
      }
      runners--;
      return Optional.absent();
    }
  }

  /**
   * Toglie dalla coda la richiesta terminata. Se la persona ha altre richieste, passa in fondo
   * alla coda delle persone, così che le altre persone non aspettino che finisca.
   */
  @VisibleForTesting
  static void done(Request executed) {
    synchronized (QUEUES) {
      final long personId = executed.getPersonId();
      RUNNING.remove(personId);
      final Deque<Request> queue = QUEUES.remove(personId);
      if (queue == null) {
        return;
      }
      queue.pollFirst();
      if (!queue.isEmpty()) {
        QUEUES.put(personId, queue);
      }
    }
  }

  /**
   * Svuota le code, per i test.
   */
  @VisibleForTesting
  static void clear() {
    synchronized (QUEUES) {
      QUEUES.clear();
      RUNNING.clear();
      FAILED.clear();
      runners = 0;
    }
  }

  /**
   * Esegue la richiesta nella transazione corrente. Dopo il ricalcolo azzera i giorni successivi
   * alla fine del contratto, letta adesso: un ricalcolo partito prima che il contratto venisse
   * accorciato può aver risalvato i giorni azzerati dalla richiesta che lo ha accorciato.
   */
  @VisibleForTesting
  void recompute(Request request) {
    if (request.getContractId() == PERSON_SITUATION) {
      if (Person.findById(request.getPersonId()) == null) {
        log.info("Ricalcolo non eseguito, la persona {} non esiste più", request.getPersonId());
        return;
      }
      if (request.isOnlyRecaps()) {
        consistencyManager.get().updatePersonRecaps(request.getPersonId(), request.getFrom());
      } else {
        consistencyManager.get().updatePersonSituation(request.getPersonId(), request.getFrom());
      }
      return;
    }
    final Contract contract = Contract.findById(request.getContractId());
    if (contract == null) {
      log.info("Ricalcolo non eseguito, il contratto {} non esiste più", request.getContractId());
      forgetContract(request);
      return;
    }
    contractManager.get().recomputeContract(contract, Optional.fromNullable(request.getFrom()),
        request.isNewContract(), request.isOnlyRecaps());
    if (contract.calculatedEnd() != null) {
      consistencyManager.get().resetPersonDaysOutOfContract(contract.getPerson(),
          contract.calculatedEnd().plusDays(1));
    }
  }

  /**
   * Accoda le richieste e, se non ci sono già abbastanza job attivi, esegue le richieste in coda
   * una dopo l'altra, ciascuna nella propria transazione, finché ce ne sono. Se le richieste
   * accodate liberano più posti, avvia un job per ciascuno.
   */
  @NoTransaction
  private class RecomputationJob extends Job<Void> {

    private final List<Request> requested;
    private final boolean runner;

    /**
     * Il job.
     *
     * @param requested le richieste da accodare
     * @param runner se il job ha già un posto tra i job attivi
     */
    RecomputationJob(List<Request> requested, boolean runner) {
      this.requested = requested;
      this.runner = runner;
    }

    @Override
    public void doJob() {
      final int slots = enqueueAll(requested, maxRunners()) + (runner ? 1 : 0);
      if (slots == 0) {
        // le richieste verranno eseguite dai job già attivi
        return;
      }
      // un posto per questo job, gli altri per nuovi job: i posti dei job che non partono
      // vengono restituiti, altrimenti resterebbero occupati fino al riavvio
      int started = 1;
      try {
        for (; started < slots; started++) {
          new RecomputationJob(ImmutableList.of(), true).now();
        }
      } catch (RuntimeException ex) {
        log.error("Job di ricalcolo non avviati: {}", slots - started, ex);
        releaseSlots(slots - started);
      }
      boolean released = false;
      try {
        Optional<Request> request = next();
        while (request.isPresent()) {
          boolean succeeded = false;
          try {
            succeeded = run(request.get());
          } finally {
            outcome(request.get(), succeeded);
            done(request.get());
          }
          request = next();
        }
        // next() senza richieste ha già restituito il posto
        released = true;
      } finally {
        if (!released) {
          releaseSlots(1);
        }
      }
    }

    /**
     * Esegue la richiesta, con un nuovo tentativo in caso di conflitto.
     *
     * @return true se il ricalcolo è terminato correttamente
     */
    private boolean run(Request request) {
      for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
        final Stopwatch stopwatch = Stopwatch.createStarted();
        try {
          JPA.withTransaction(JPA.DEFAULT, false, () -> {
            recompute(request);
            return null;
          });
          log.info("Ricalcolo terminato in {} s: {}",
              stopwatch.elapsed(TimeUnit.SECONDS), request);
          return true;
        } catch (Throwable ex) {
          if (attempt < MAX_ATTEMPTS && isConflict(ex)) {
            log.warn("Ricalcolo in conflitto con un salvataggio concorrente, "
                + "si riprova: {}", request);
            continue;
          }
          log.error("Ricalcolo fallito dopo {} s: {}",
              stopwatch.elapsed(TimeUnit.SECONDS), request, ex);
          return false;
        }
      }
      return false;
    }
  }

  private static boolean isConflict(Throwable ex) {
    for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
      if (cause instanceof OptimisticLockException || cause instanceof StaleStateException) {
        return true;
      }
    }
    return false;
  }
}
