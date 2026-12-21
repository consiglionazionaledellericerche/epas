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
import manager.ContractRecomputations.Request;
import models.Person;
import org.joda.time.LocalDate;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import play.test.UnitTest;

/**
 * Coda dei ricalcoli dei contratti eseguiti dopo il commit (#794).
 */
public class ContractRecomputationsQueueTest extends UnitTest {

  private static final LocalDate MARCH = new LocalDate(2020, 3, 1);
  private static final LocalDate JANUARY = new LocalDate(2020, 1, 1);

  @Before
  @After
  public void emptyQueues() {
    ContractRecomputations.clear();
  }

  /**
   * Le richieste sullo stesso contratto non ancora partite vengono unite: si parte dalla data più
   * vecchia, si cancellano i riepiloghi e si ricalcolano i giorni se lo chiede una delle due.
   */
  @Test
  public void requestsOnTheSameContractAreMerged() {
    assertTrue(ContractRecomputations.enqueue(request(1, 10, MARCH, true, true), 1));
    assertFalse(ContractRecomputations.enqueue(request(1, 10, JANUARY, false, false), 1));

    assertEquals(Optional.of(request(1, 10, JANUARY, false, false)),
        ContractRecomputations.next());
  }

  /**
   * Senza data il ricalcolo parte dall'inizio del contratto, che comprende ogni altra data.
   */
  @Test
  public void mergeWithoutDateStartsFromTheBeginning() {
    ContractRecomputations.enqueue(request(1, 10, MARCH, true, false), 1);
    ContractRecomputations.enqueue(request(1, 10, null, true, false), 1);

    assertEquals(Optional.of(request(1, 10, null, true, false)), ContractRecomputations.next());
  }

  /**
   * Una richiesta arrivata mentre il ricalcolo dello stesso contratto è in esecuzione non viene
   * unita a quello: il ricalcolo in corso può aver letto i dati prima della nuova modifica.
   */
  @Test
  public void requestsArrivedDuringTheRecomputationRunAgain() {
    final Request first = request(1, 10, MARCH, false, false);
    ContractRecomputations.enqueue(first, 1);
    assertEquals(Optional.of(first), ContractRecomputations.next());

    ContractRecomputations.enqueue(request(1, 10, MARCH, false, false), 1);
    ContractRecomputations.done(first);

    assertTrue(ContractRecomputations.isRecomputing(1));
    assertEquals(Optional.of(request(1, 10, MARCH, false, false)),
        ContractRecomputations.next());
  }

  /**
   * La stessa persona non ha mai due ricalcoli in esecuzione insieme, mentre un'altra persona
   * non aspetta.
   */
  @Test
  public void onePersonAtATime() {
    assertTrue(ContractRecomputations.enqueue(request(1, 10, MARCH, false, false), 2));
    assertTrue(ContractRecomputations.enqueue(request(1, 11, MARCH, false, false), 2));
    assertFalse(ContractRecomputations.enqueue(request(2, 20, MARCH, false, false), 2));

    final Optional<Request> first = ContractRecomputations.next();
    assertEquals(1, first.get().getPersonId());
    final Optional<Request> second = ContractRecomputations.next();
    assertEquals(2, second.get().getPersonId());
    // il contratto 11 della persona 1 aspetta il termine del contratto 10
    assertFalse(ContractRecomputations.next().isPresent());

    ContractRecomputations.done(second.get());
    assertFalse(ContractRecomputations.isRecomputing(2));
    ContractRecomputations.done(first.get());
    final Optional<Request> third = ContractRecomputations.next();
    assertEquals(11, third.get().getContractId());
    ContractRecomputations.done(third.get());
    assertFalse(ContractRecomputations.isRecomputing(1));
  }

  /**
   * I job attivi non superano il massimo: le richieste in più restano in coda e vengono eseguite
   * dai job attivi.
   */
  @Test
  public void runnersAreLimited() {
    assertTrue(ContractRecomputations.enqueue(request(1, 10, MARCH, false, false), 1));
    assertFalse(ContractRecomputations.enqueue(request(2, 20, MARCH, false, false), 1));

    final Request first = ContractRecomputations.next().get();
    ContractRecomputations.done(first);
    final Request second = ContractRecomputations.next().get();
    assertEquals(2, second.getPersonId());
    ContractRecomputations.done(second);

    // senza richieste il job termina e libera il posto
    assertFalse(ContractRecomputations.next().isPresent());
    assertTrue(ContractRecomputations.enqueue(request(3, 30, MARCH, false, false), 1));
  }

  /**
   * Un ricalcolo fallito resta segnalato finché non termina correttamente un ricalcolo che lo
   * comprende: stesso contratto, dalla stessa data o da prima, con almeno le stesse operazioni.
   */
  @Test
  public void failedRecomputationIsReportedUntilACoveringSuccess() {
    final Person person = new Person();
    person.id = 1L;
    assertFalse(ContractRecomputations.hasFailed(person));

    ContractRecomputations.outcome(request(1, 10, MARCH, false, false), false);
    assertTrue(ContractRecomputations.hasFailed(person));

    // un altro contratto, una data successiva o meno operazioni non bastano
    ContractRecomputations.outcome(request(1, 11, null, false, false), true);
    ContractRecomputations.outcome(request(1, 10, MARCH.plusDays(1), false, false), true);
    ContractRecomputations.outcome(request(1, 10, MARCH, true, false), true);
    ContractRecomputations.outcome(request(1, 10, MARCH, false, true), true);
    assertTrue(ContractRecomputations.hasFailed(person));

    ContractRecomputations.outcome(request(1, 10, JANUARY, false, false), true);
    assertFalse(ContractRecomputations.hasFailed(person));
  }

  /**
   * Tutti i ricalcoli falliti della persona vanno coperti prima che la segnalazione sparisca.
   */
  @Test
  public void everyFailureMustBeCovered() {
    final Person person = new Person();
    person.id = 1L;
    ContractRecomputations.outcome(request(1, 10, MARCH, false, false), false);
    ContractRecomputations.outcome(request(1, 11, MARCH, false, false), false);

    ContractRecomputations.outcome(request(1, 10, null, false, false), true);
    assertTrue(ContractRecomputations.hasFailed(person));
    ContractRecomputations.outcome(request(1, 11, null, false, false), true);
    assertFalse(ContractRecomputations.hasFailed(person));
  }

  private static Request request(long personId, long contractId, LocalDate from,
      boolean newContract, boolean onlyRecaps) {
    return new Request(personId, contractId, from, newContract, onlyRecaps);
  }
}
