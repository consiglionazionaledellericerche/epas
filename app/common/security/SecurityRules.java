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

package common.security;

import com.google.common.base.Optional;
import com.google.common.collect.Lists;
import com.google.common.collect.Sets;
import com.google.inject.Provider;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import models.Office;
import models.Person;
import models.PersonOffice;
import models.User;
import org.joda.time.LocalDate;
import org.kie.api.KieBase;
import org.kie.api.command.Command;
import org.kie.api.event.rule.AfterMatchFiredEvent;
import org.kie.api.event.rule.DefaultAgendaEventListener;
import org.kie.api.runtime.StatelessKieSession;
import org.kie.internal.command.CommandFactory;
import play.Play;
import play.mvc.results.Forbidden;

/**
 * Metodi per il controllo della security.
 *
 * @author Marco Andreini
 */
@Singleton
@Slf4j
public class SecurityRules {

  private static final String CURRENT_OPERATOR_IDENTIFIER = "currentOperator";

  /**
   * Contiene in cache i risultati dei controlli sui permessi sulla richiesta corrente. <b>Nota:</b>
   * i controlli sono considerati per l'utente corrente.
   */
  private final Provider<Optional<User>> currentUser;
  private final Provider<String> currentAction;
  private final Provider<KieBase> knowledge;
  private final Provider<Map<PermissionCheckKey, Boolean>> checks;
  /**
   * Esiti dei controlli senza target condivisi tra le richieste dello stesso utente.
   */
  private final SharedChecksCache sharedChecks;

  @Inject
  SecurityRules(Provider<Optional<User>> user,
      @Named("request.action") Provider<String> action,
      Provider<KieBase> knowledgeBase,
      @Named(SecurityModule.REQUESTS_CHECKS)
          Provider<Map<PermissionCheckKey, Boolean>> checks) {
    currentUser = user;
    currentAction = action;
    knowledge = knowledgeBase;
    this.checks = checks;
    this.sharedChecks = new SharedChecksCache(SharedChecksCache.ttlSeconds(
        Play.configuration.getProperty(SharedChecksCache.TTL_SECONDS)));
  }

  /**
   * Controlla se è possibile eseguire il metodo corrente sull'oggetto instance, e in caso negativo
   * riporta un accesso negato.
   */
  public void checkIfPermitted(Object instance) {
    if (!check(instance)) {
      // TODO: aggiungere messaggio più chiaro con permesso e operatore.
      throw new Forbidden("Access forbidden");
    }
  }

  /**
   * Corrisponde alla secure.check implicitamente eseguita su tutti i metodi.
   */
  public void checkIfPermitted() {
    if (!checkAction()) {
      // TODO: aggiungere messaggio più chiaro con permesso e operatore.
      throw new Forbidden("Access forbidden");
    }
  }

  /**
   * Controlla che l'azione corrente sia ammessa sull'instanza indicata.
   *
   * @return true se l'azione corrente è permessa sull'istanza fornita, false altrimenti.
   */
  public boolean check(Object instance) {
    return check(currentAction.get(), instance);
  }

  /**
   * Controlla se l'azione fornita è ammessa sull'instanza indicata.
   *
   * @return true se l'azione fornita è permessa sull'istanza fornita, false altrimenti.
   */
  public boolean check(String action, Object instance) {
    final PermissionCheck check = new PermissionCheck(instance, action);
    return doCheck(check);
  }

  /**
   * Controlla se l'azione fornita è ammessa sulla persona considerando la sede a cui la
   * persona afferiva alla data indicata (ogni sede gestisce i giorni di propria afferenza).
   */
  public boolean check(String action, Person person, LocalDate date) {
    return doCheck(new PermissionCheck(person, action, date));
  }

  /**
   * Come {@link #check(String, Person, LocalDate)} per l'azione corrente, riportando un accesso
   * negato se non permessa.
   */
  public void checkIfPermitted(Person person, LocalDate date) {
    if (!check(currentAction.get(), person, date)) {
      throw new Forbidden("Access forbidden");
    }
  }

  /**
   * Controlla se l'azione corrente è ammessa sulla persona considerando la sede a cui afferiva
   * alla data indicata.
   */
  public boolean check(Person person, LocalDate date) {
    return check(currentAction.get(), person, date);
  }

  /**
   * Controlla se l'azione corrente è ammessa sulla sede a cui la persona afferiva alla data
   * indicata o, se in quella data non afferiva a nessuna sede, sulla sede corrente. È il controllo
   * delle azioni REST, che hanno come target la sede.
   */
  public boolean checkOfficeAt(Person person, LocalDate date) {
    return check(person.getOfficeAtOrCurrent(date));
  }

  /**
   * Come {@link #checkOfficeAt(Person, LocalDate)}, riportando un accesso negato se non permessa.
   */
  public void checkIfPermittedOnOfficeAt(Person person, LocalDate date) {
    checkIfPermitted(person.getOfficeAtOrCurrent(date));
  }

  /**
   * Verifica che l'azione corrente sia ammessa su tutte le sedi a cui la persona afferiva
   * nell'intervallo [from, to], riportando un accesso negato altrimenti: per le modifiche.
   */
  public void checkIfPermittedOnAllOffices(Person person, LocalDate from, LocalDate to) {
    officesInPeriod(person, from, to).forEach(this::checkIfPermitted);
  }

  /**
   * Verifica che l'azione corrente sia ammessa su almeno una delle sedi a cui la persona afferiva
   * nell'intervallo [from, to], riportando un accesso negato altrimenti: per le letture, che poi
   * vanno limitate ai giorni per cui vale {@link #checkOfficeAt(Person, LocalDate)}.
   */
  public void checkIfPermittedOnAnyOffice(Person person, LocalDate from, LocalDate to) {
    if (officesInPeriod(person, from, to).stream().noneMatch(this::check)) {
      throw new Forbidden("Access forbidden");
    }
  }

  private List<Office> officesInPeriod(Person person, LocalDate from, LocalDate to) {
    final List<Office> offices =
        person.getOfficesInPeriod(from, to != null && to.isBefore(from) ? from : to);
    return offices.isEmpty() ? Lists.newArrayList(person.getOffice()) : offices;
  }

  /**
   * Verifica che l'azione corrente sia ammessa sulla persona per tutti i giorni dell'intervallo
   * [from, to], riportando un accesso negato altrimenti.
   */
  public void checkIfPermitted(Person person, LocalDate from, LocalDate to) {
    final LocalDate end = to == null || to.isBefore(from) ? from : to;
    final Set<LocalDate> days = permittedDays(currentAction.get(), person, from, end);
    for (LocalDate day = from; !day.isAfter(end); day = day.plusDays(1)) {
      if (!days.contains(day)) {
        throw new Forbidden("Access forbidden");
      }
    }
  }

  /**
   * I giorni dell'intervallo [begin, end] per cui l'azione fornita è ammessa sulla persona,
   * valutando i permessi sulla sede di afferenza di ciascun periodo.
   */
  public Set<LocalDate> permittedDays(String action, Person person, LocalDate begin,
      LocalDate end) {
    final Set<LocalDate> days = Sets.newHashSet();
    for (PersonOffice po : person.getPersonOfficesInPeriod(begin, end)) {
      final LocalDate from = po.getBeginDate().isAfter(begin) ? po.getBeginDate() : begin;
      final LocalDate to = po.getEndDate() != null && po.getEndDate().isBefore(end)
          ? po.getEndDate() : end;
      if (check(action, person, from)) {
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
          days.add(day);
        }
      }
    }
    if (days.isEmpty() && person.getPersonOfficesInPeriod(begin, end).isEmpty()
        && check(action, person)) {
      // persona senza afferenze nel periodo: vale il permesso sulla sede corrente
      for (LocalDate day = begin; !day.isAfter(end); day = day.plusDays(1)) {
        days.add(day);
      }
    }
    return days;
  }

  /**
   * I giorni dell'intervallo [begin, end] in cui la persona afferiva ad una sede su cui l'azione
   * corrente è permessa (controllo con la sede come target).
   */
  public Set<LocalDate> permittedDaysByOffice(Person person, LocalDate begin, LocalDate end) {
    final Set<LocalDate> days = Sets.newHashSet();
    final List<PersonOffice> personOffices = person.getPersonOfficesInPeriod(begin, end);
    if (personOffices.isEmpty() && check(person.getOffice())) {
      for (LocalDate day = begin; !day.isAfter(end); day = day.plusDays(1)) {
        days.add(day);
      }
    }
    for (PersonOffice po : personOffices) {
      if (!check(po.getOffice())) {
        continue;
      }
      final LocalDate from = po.getBeginDate().isAfter(begin) ? po.getBeginDate() : begin;
      final LocalDate to = po.getEndDate() != null && po.getEndDate().isBefore(end)
          ? po.getEndDate() : end;
      for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
        days.add(day);
      }
    }
    return days;
  }

  /**
   * Come {@link #permittedDaysByOffice(Person, LocalDate, LocalDate)}, riportando un accesso
   * negato se nell'intervallo non c'è nessun giorno visibile.
   */
  public Set<LocalDate> checkIfPermittedOnDays(Person person, LocalDate begin, LocalDate end) {
    final Set<LocalDate> days = permittedDaysByOffice(person, begin, end);
    if (days.isEmpty()) {
      throw new Forbidden("Access forbidden");
    }
    return days;
  }

  /**
   * Controlla se l'azione corrente è permessa.
   *
   * @return true se l'azione corrente è permessa, false altrimenti.
   */
  public boolean checkAction() {
    return checkAction(currentAction.get());
  }

  /**
   * Controlla se l'azione fornita è permessa.
   *
   * @return true se l'azione fornita è permessa, false altrimenti.
   */
  public boolean checkAction(String action) {
    final PermissionCheck check = new PermissionCheck(null, action);
    return doCheck(check);
  }

  /**
   * Se il check fornito è già stato verificato, viene restituito il precedente già valorizzato,
   * altrimenti viene creato e valorizzato il nuovo check, salvandolo per le successive iterazioni.
   *
   * <p>Il risultato della verifica è valido per la richiesta in corso (ThreadLocal). Gli esiti
   * dei controlli senza target sono anche condivisi tra le richieste dello stesso utente per un
   * tempo limitato, vedi {@link SharedChecksCache}.</p>
   *
   * <p>Questa funzione ha l'effetto collaterale di impostare il check.granted.</p>
   *
   * @return true se il check fornito è permesso per lo user fornito.
   */
  private boolean doCheck(final PermissionCheck check) {
    if (checks.get().containsKey(check.getKey())) {
      return checks.get().get(check.getKey());
    }

    final User user = currentUser.get().orNull();
    if (user == null) {
      // senza utente (es. disattivato con la sessione ancora aperta) le regole non si possono
      // valutare: tutte usano currentOperator. Il permesso è negato.
      log.debug("SecurityRules: nessun utente corrente, {} negato", check.getAction());
      checks.get().put(check.getKey(), false);
      return false;
    }
    // chi ha modificato dati letti dalle regole non usa e non condivide esiti fino al commit
    final boolean shareable =
        check.getTarget() == null && !SharedChecksCache.hasPendingChanges();
    // letta all'inizio della richiesta, prima che carichi i dati: un esito calcolato con dati
    // poi modificati resta nella generazione precedente e non viene riusato.
    final long generation = SharedChecksCache.invocationGeneration();
    final Boolean shared =
        shareable ? sharedChecks.get(generation, user, check.getAction()) : null;
    if (shared != null) {
      if (shared) {
        check.grant();
      }
    } else {
      doCheck(check, user);
      // gli esiti calcolati con dati modificati in memoria e non salvati restano della richiesta
      if (shareable && sharedChecks.isEnabled()
          && !PermissionsDataListener.hasUnsavedChanges()) {
        sharedChecks.put(generation, user, check.getAction(), check.isGranted());
      }
    }
    // salviamo il risultato per le iterazioni successive.
    // Nota bene: il risultato viene salvato per l'utente corrente.
    checks.get().put(check.getKey(), check.isGranted());
    return check.isGranted();
  }

  private void doCheck(final PermissionCheck check, final User user) {

    final StatelessKieSession session = knowledge.get().newStatelessKieSession();
    session.addEventListener(new AgendaLogger());

    log.debug("SecurityRules: currentUser = " + user);

    session.setGlobal(CURRENT_OPERATOR_IDENTIFIER, user);

    final List<Command<?>> commands = Lists.newArrayList();
    commands.add(CommandFactory.newInsert(check));
    commands.add(CommandFactory.newInsert(check.getTarget()));
    commands.add(CommandFactory.newInsert(user));
    commands.add(CommandFactory.newInsertElements(user.getRoles()));
    commands.add(CommandFactory.newInsertElements(user.getUsersRolesOffices()));
    session.execute(CommandFactory.newBatchExecution(commands));


    log.debug("{}", check);
  }

  private static class AgendaLogger extends DefaultAgendaEventListener {
    @Override
    public void afterMatchFired(AfterMatchFiredEvent event) {
      log.debug("RULE {} {}",
          event.getMatch().getRule().getName(), event.getMatch().getFactHandles());
    }
  }
}
