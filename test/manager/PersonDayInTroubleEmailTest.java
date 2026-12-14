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

import com.google.common.collect.ImmutableList;
import com.google.inject.Inject;
import common.injection.StaticInject;
import db.h2support.H2Examples;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import models.Person;
import models.PersonDay;
import models.PersonDayInTrouble;
import models.enumerate.Troubles;
import org.joda.time.LocalDate;
import org.junit.Test;
import play.db.jpa.JPA;
import play.test.UnitTest;

/**
 * L'invio delle mail sui giorni con problemi non deve tenere bloccate le segnalazioni fino alla
 * fine del job (issue #756): mentre la transazione del job è ancora aperta, un'altra
 * transazione deve vedere le segnalazioni già segnate come inviate e poterle cancellare.
 */
@StaticInject
public class PersonDayInTroubleEmailTest extends UnitTest {

  private static final LocalDate BEGIN = new LocalDate(2026, 1, 1);
  private static final LocalDate DAY = new LocalDate(2026, 10, 14);

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static PersonDayManager personDayManager;
  @Inject
  private static PersonDayInTroubleManager personDayInTroubleManager;

  @Test
  public void emailSentIsCommittedWithoutHoldingLocks() throws Exception {
    Person person = h2Examples.activeNormalEmployee(BEGIN);
    person.setEmail("trouble.email.test@example.org");
    person.save();
    final long fixedId = trouble(person, DAY);
    final long pendingId = trouble(person, DAY.plusDays(1));
    // Dati di partenza visibili alle altre transazioni.
    JPA.em().getTransaction().commit();
    JPA.em().getTransaction().begin();

    // La transazione corrente fa la parte del job, che resta aperta fino alla fine.
    personDayInTroubleManager.sendTroubleEmails(ImmutableList.of(person),
        BEGIN, DAY.plusDays(1), ImmutableList.of(Troubles.NO_ABS_NO_STAMP));

    ExecutorService executor = Executors.newSingleThreadExecutor();
    try {
      // Un utente corregge uno dei giorni mentre il job è ancora in corso.
      boolean[] sent = executor.submit(() -> {
        try {
          return JPA.withTransaction("default", false, () -> {
            PersonDayInTrouble fixed = PersonDayInTrouble.findById(fixedId);
            boolean fixedSent = fixed.isEmailSent();
            fixed.delete();
            PersonDayInTrouble pending = PersonDayInTrouble.findById(pendingId);
            return new boolean[] {fixedSent, pending.isEmailSent()};
          });
        } catch (Throwable e) {
          throw new Exception(e);
        }
      }).get(30, TimeUnit.SECONDS);
      assertTrue(sent[0]);
      assertTrue(sent[1]);
    } finally {
      executor.shutdownNow();
    }
  }

  private static long trouble(Person person, LocalDate date) {
    PersonDay pd = personDayManager.getOrCreateAndPersistPersonDay(person, date);
    PersonDayInTrouble trouble = new PersonDayInTrouble(pd, Troubles.NO_ABS_NO_STAMP);
    trouble.save();
    pd.getTroubles().add(trouble);
    return trouble.id;
  }
}
