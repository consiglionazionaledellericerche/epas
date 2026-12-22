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

import com.google.common.base.Optional;
import com.google.common.collect.ImmutableList;
import java.util.List;
import manager.PersonRecomputations.Request;
import manager.configurations.EpasParam.RecomputationType;
import models.Office;
import models.Person;
import models.PersonOffice;
import org.joda.time.LocalDate;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import play.test.UnitTest;

/**
 * Coda dei ricalcoli dei contratti eseguiti dopo il commit (#794).
 */
public class PersonRecomputationsQueueTest extends UnitTest {

  private static final LocalDate MARCH = new LocalDate(2020, 3, 1);
  private static final LocalDate JANUARY = new LocalDate(2020, 1, 1);

  @Before
  @After
  public void emptyQueues() {
    PersonRecomputations.clear();
  }

  /**
   * Le richieste sullo stesso contratto non ancora partite vengono unite: si parte dalla data più
   * vecchia, si cancellano i riepiloghi e si ricalcolano i giorni se lo chiede una delle due.
   */
  @Test
  public void requestsOnTheSameContractAreMerged() {
    assertTrue(PersonRecomputations.enqueue(request(1, 10, MARCH, true, true), 1));
    assertFalse(PersonRecomputations.enqueue(request(1, 10, JANUARY, false, false), 1));

    assertEquals(Optional.of(request(1, 10, JANUARY, false, false)),
        PersonRecomputations.next());
  }

  /**
   * Senza data il ricalcolo parte dall'inizio del contratto, che comprende ogni altra data.
   */
  @Test
  public void mergeWithoutDateStartsFromTheBeginning() {
    PersonRecomputations.enqueue(request(1, 10, MARCH, true, false), 1);
    PersonRecomputations.enqueue(request(1, 10, null, true, false), 1);

    assertEquals(Optional.of(request(1, 10, null, true, false)), PersonRecomputations.next());
  }

  /**
   * Una richiesta arrivata mentre il ricalcolo dello stesso contratto è in esecuzione non viene
   * unita a quello: il ricalcolo in corso può aver letto i dati prima della nuova modifica.
   */
  @Test
  public void requestsArrivedDuringTheRecomputationRunAgain() {
    final Request first = request(1, 10, MARCH, false, false);
    PersonRecomputations.enqueue(first, 1);
    assertEquals(Optional.of(first), PersonRecomputations.next());

    PersonRecomputations.enqueue(request(1, 10, MARCH, false, false), 1);
    PersonRecomputations.done(first);

    assertTrue(PersonRecomputations.isRecomputing(1));
    assertEquals(Optional.of(request(1, 10, MARCH, false, false)),
        PersonRecomputations.next());
  }

  /**
   * La stessa persona non ha mai due ricalcoli in esecuzione insieme, mentre un'altra persona
   * non aspetta.
   */
  @Test
  public void onePersonAtATime() {
    assertTrue(PersonRecomputations.enqueue(request(1, 10, MARCH, false, false), 2));
    assertTrue(PersonRecomputations.enqueue(request(1, 11, MARCH, false, false), 2));
    assertFalse(PersonRecomputations.enqueue(request(2, 20, MARCH, false, false), 2));

    final Optional<Request> first = PersonRecomputations.next();
    assertEquals(1, first.get().getPersonId());
    final Optional<Request> second = PersonRecomputations.next();
    assertEquals(2, second.get().getPersonId());
    // il contratto 11 della persona 1 aspetta il termine del contratto 10
    assertFalse(PersonRecomputations.next().isPresent());

    PersonRecomputations.done(second.get());
    assertFalse(PersonRecomputations.isRecomputing(2));
    PersonRecomputations.done(first.get());
    final Optional<Request> third = PersonRecomputations.next();
    assertEquals(11, third.get().getContractId());
    PersonRecomputations.done(third.get());
    assertFalse(PersonRecomputations.isRecomputing(1));
  }

  /**
   * I job attivi non superano il massimo: le richieste in più restano in coda e vengono eseguite
   * dai job attivi.
   */
  @Test
  public void runnersAreLimited() {
    assertTrue(PersonRecomputations.enqueue(request(1, 10, MARCH, false, false), 1));
    assertFalse(PersonRecomputations.enqueue(request(2, 20, MARCH, false, false), 1));

    final Request first = PersonRecomputations.next().get();
    PersonRecomputations.done(first);
    final Request second = PersonRecomputations.next().get();
    assertEquals(2, second.getPersonId());
    PersonRecomputations.done(second);

    // senza richieste il job termina e libera il posto
    assertFalse(PersonRecomputations.next().isPresent());
    assertTrue(PersonRecomputations.enqueue(request(3, 30, MARCH, false, false), 1));
  }

  /**
   * Un ricalcolo fallito resta segnalato finché non termina correttamente un ricalcolo che lo
   * comprende: stesso contratto, dalla stessa data o da prima, con almeno le stesse operazioni.
   */
  @Test
  public void failedRecomputationIsReportedUntilACoveringSuccess() {
    assertFalse(failed(1));

    PersonRecomputations.outcome(request(1, 10, MARCH, false, false), false);
    assertTrue(failed(1));

    // un altro contratto, una data successiva o meno operazioni non bastano
    PersonRecomputations.outcome(request(1, 11, null, false, false), true);
    PersonRecomputations.outcome(request(1, 10, MARCH.plusDays(1), false, false), true);
    PersonRecomputations.outcome(request(1, 10, MARCH, true, false), true);
    PersonRecomputations.outcome(request(1, 10, MARCH, false, true), true);
    assertTrue(failed(1));

    PersonRecomputations.outcome(request(1, 10, JANUARY, false, false), true);
    assertFalse(failed(1));
  }

  /**
   * Tutti i ricalcoli falliti della persona vanno coperti prima che la segnalazione sparisca.
   */
  @Test
  public void everyFailureMustBeCovered() {
    PersonRecomputations.outcome(request(1, 10, MARCH, false, false), false);
    PersonRecomputations.outcome(request(1, 11, MARCH, false, false), false);

    PersonRecomputations.outcome(request(1, 10, null, false, false), true);
    assertTrue(failed(1));
    PersonRecomputations.outcome(request(1, 11, null, false, false), true);
    assertFalse(failed(1));
  }

  /**
   * Le richieste di ricalcolo della situazione della persona, per esempio dopo due parametri della
   * sede salvati di seguito, vengono unite: giorni e riepiloghi se lo chiede una delle due.
   */
  @Test
  public void personSituationRequestsAreMerged() {
    final long person = PersonRecomputations.PERSON_SITUATION;
    PersonRecomputations.enqueue(request(1, person, MARCH, false, true), 1);
    PersonRecomputations.enqueue(request(1, person, JANUARY, false, false), 1);

    assertEquals(Optional.of(request(1, person, JANUARY, false, false)),
        PersonRecomputations.next());
  }

  /**
   * Un ricalcolo della situazione della persona riuscito copre i ricalcoli falliti della
   * situazione da una data successiva, non quelli di un contratto; un ricalcolo dei soli
   * riepiloghi non copre quello dei giorni.
   */
  @Test
  public void personSituationCoversOnlyPersonSituation() {
    final long person = PersonRecomputations.PERSON_SITUATION;
    PersonRecomputations.outcome(request(1, person, MARCH, false, false), false);
    PersonRecomputations.outcome(request(1, 10, MARCH, false, false), false);

    PersonRecomputations.outcome(request(1, person, JANUARY, false, true), true);
    assertEquals(2, PersonRecomputations.failedRequests(1).size());
    PersonRecomputations.outcome(request(1, person, JANUARY, false, false), true);
    assertEquals(1, PersonRecomputations.failedRequests(1).size());
    assertEquals(10, PersonRecomputations.failedRequests(1).get(0).getContractId());
  }

  /**
   * Le richieste di una sola persona passano prima di quelle del ricalcolo di una sede, anche se
   * arrivate dopo: un contratto salvato non aspetta il ricalcolo di centinaia di persone.
   */
  @Test
  public void singlePersonRequestsComeBeforeOfficeRecomputations() {
    final long situation = PersonRecomputations.PERSON_SITUATION;
    PersonRecomputations.enqueue(new Request(1, situation, MARCH, false, false, true), 1);
    PersonRecomputations.enqueue(new Request(2, situation, MARCH, false, false, true), 1);
    PersonRecomputations.enqueue(request(3, 30, MARCH, false, false), 1);
    // la persona 2 ha anche una richiesta sul contratto, dopo quella della sede
    PersonRecomputations.enqueue(request(2, 20, MARCH, false, false), 1);

    final Request first = PersonRecomputations.next().get();
    assertEquals(2, first.getPersonId());
    assertTrue(first.isBulk());
    PersonRecomputations.done(first);
    final Request second = PersonRecomputations.next().get();
    assertEquals(3, second.getPersonId());
    PersonRecomputations.done(second);
    final Request third = PersonRecomputations.next().get();
    assertEquals(2, third.getPersonId());
    assertEquals(20, third.getContractId());
    PersonRecomputations.done(third);
    assertEquals(1, PersonRecomputations.next().get().getPersonId());
  }

  /**
   * Una richiesta di sede unita a una della sola persona non è più di sede.
   */
  @Test
  public void mergedWithASinglePersonRequestIsNotBulk() {
    final long situation = PersonRecomputations.PERSON_SITUATION;
    PersonRecomputations.enqueue(new Request(1, situation, MARCH, false, false, true), 1);
    PersonRecomputations.enqueue(new Request(1, situation, MARCH, false, false, false), 1);

    assertFalse(PersonRecomputations.next().get().isBulk());
  }

  /**
   * Le richieste per un parametro seguono le regole di performRecomputation: niente senza tipi o
   * senza data, i soli riepiloghi senza DAYS, tutte le persone della sede come richieste di sede.
   */
  @Test
  public void personRequestsFollowTheRecomputationTypes() {
    final Office office = new Office();
    final Person first = person(1);
    affiliate(first, office, MARCH.minusYears(1), null);
    final Person second = person(2);
    affiliate(second, office, MARCH.minusYears(1), null);

    assertTrue(PersonRecomputations.personRequests(office, ImmutableList.of(), MARCH).isEmpty());
    assertTrue(PersonRecomputations.personRequests(office,
        ImmutableList.of(RecomputationType.DAYS), null).isEmpty());

    final List<Request> recaps = PersonRecomputations.personRequests(office,
        ImmutableList.of(RecomputationType.RESIDUAL_MEALTICKETS), MARCH);
    assertEquals(ImmutableList.of(
        new Request(1, PersonRecomputations.PERSON_SITUATION, MARCH, false, true, true),
        new Request(2, PersonRecomputations.PERSON_SITUATION, MARCH, false, true, true)),
        recaps);

    assertEquals(ImmutableList.of(
        new Request(2, PersonRecomputations.PERSON_SITUATION, MARCH, false, false, false)),
        PersonRecomputations.personRequests(second, ImmutableList.of(RecomputationType.DAYS,
            RecomputationType.RESIDUAL_HOURS), MARCH));
  }

  /**
   * Il ricalcolo di una sede comprende chi vi ha afferito dalla data del ricalcolo, anche se
   * poi è stato trasferito altrove, ma non chi l'aveva già lasciata prima.
   */
  @Test
  public void officeRequestsFollowTheAffiliationPeriods() {
    final Office office = new Office();
    affiliate(person(1), office, MARCH.minusYears(1), null);
    affiliate(person(2), office, MARCH.minusYears(1), MARCH.plusMonths(2));
    affiliate(person(3), office, MARCH.minusYears(1), MARCH.minusDays(1));

    final List<Request> requests = PersonRecomputations.personRequests(office,
        ImmutableList.of(RecomputationType.DAYS), MARCH);
    assertEquals(ImmutableList.of(
        new Request(1, PersonRecomputations.PERSON_SITUATION, MARCH, false, false, true),
        new Request(2, PersonRecomputations.PERSON_SITUATION, MARCH, false, false, true)),
        requests);
  }

  /**
   * Il ricalcolo di una sede occupa al più i posti liberi tra i job attivi.
   */
  @Test
  public void officeRequestsTakeAtMostTheFreeSlots() {
    final List<Request> requests = PersonRecomputations.personRequests(officeOf(3),
        ImmutableList.of(RecomputationType.DAYS), MARCH);
    assertEquals(2, PersonRecomputations.enqueueAll(requests, 2));
    // le stesse persone di nuovo: nessun posto libero, richieste unite a quelle in coda
    assertEquals(0, PersonRecomputations.enqueueAll(requests, 2));
    for (int i = 0; i < 3; i++) {
      PersonRecomputations.done(PersonRecomputations.next().get());
    }
    assertFalse(PersonRecomputations.next().isPresent());
  }

  /**
   * I posti restituiti da job che non partono o che si interrompono tornano disponibili.
   */
  @Test
  public void releasedSlotsCanBeTakenAgain() {
    assertTrue(PersonRecomputations.enqueue(request(1, 10, MARCH, false, false), 1));
    assertFalse(PersonRecomputations.enqueue(request(2, 20, MARCH, false, false), 1));
    PersonRecomputations.releaseSlots(1);
    assertTrue(PersonRecomputations.enqueue(request(3, 30, MARCH, false, false), 1));
  }

  private static Person person(long id) {
    final Person person = new Person();
    person.id = id;
    return person;
  }

  private static Office officeOf(int persons) {
    final Office office = new Office();
    for (long id = 1; id <= persons; id++) {
      affiliate(person(id), office, MARCH.minusYears(1), null);
    }
    return office;
  }

  /**
   * Afferenza della persona alla sede, registrata su entrambi i lati della relazione.
   */
  private static void affiliate(Person person, Office office, LocalDate begin, LocalDate end) {
    final PersonOffice personOffice = new PersonOffice();
    personOffice.setPerson(person);
    personOffice.setOffice(office);
    personOffice.setBeginDate(begin);
    personOffice.setEndDate(end);
    person.getPersonOffices().add(personOffice);
    office.getPersonOffices().add(personOffice);
  }

  private static boolean failed(long personId) {
    return !PersonRecomputations.failedRequests(personId).isEmpty();
  }

  private static Request request(long personId, long contractId, LocalDate from,
      boolean newContract, boolean onlyRecaps) {
    return new Request(personId, contractId, from, newContract, onlyRecaps);
  }
}
