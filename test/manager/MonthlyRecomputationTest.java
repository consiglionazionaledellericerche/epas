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
import com.google.inject.Inject;
import common.injection.StaticInject;
import dao.PersonDayDao;
import db.h2support.H2Examples;
import java.util.List;
import models.Person;
import models.PersonDay;
import models.Stamping;
import models.Stamping.WayType;
import org.hibernate.proxy.HibernateProxy;
import org.joda.time.Days;
import org.joda.time.LocalDate;
import org.joda.time.LocalTime;
import org.junit.Test;
import play.db.jpa.JPA;
import play.test.UnitTest;

/**
 * Ricalcolo della situazione della persona con i person day caricati un mese alla volta e
 * tolti dal contesto di persistenza dopo il ricalcolo del mese (#794): i valori restano
 * corretti anche a cavallo dei mesi e le entità che il chiamante aveva già nel contesto
 * restano gestite.
 */
@StaticInject
public class MonthlyRecomputationTest extends UnitTest {

  private static final LocalDate BEGIN = new LocalDate(2026, 1, 1);
  private static final LocalDate FROM = new LocalDate(2026, 9, 1);
  // giorni lavorativi a cavallo dei mesi: martedì, mercoledì, giovedì, venerdì, lunedì
  private static final LocalDate[] WORKED_DAYS = {
    new LocalDate(2026, 9, 29), new LocalDate(2026, 9, 30), new LocalDate(2026, 10, 1),
    new LocalDate(2026, 10, 2), new LocalDate(2026, 11, 2)};
  // timbrature 9-12
  private static final int TIME_AT_WORK = 180;

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static PersonDayDao personDayDao;
  @Inject
  private static PersonDayManager personDayManager;
  @Inject
  private static ConsistencyManager consistencyManager;

  /**
   * Il ricalcolo su più mesi calcola il tempo a lavoro dei giorni timbrati e il progressivo di
   * tutti i giorni, che riparte a ogni inizio mese.
   */
  @Test
  public void recomputationAcrossMonths() {
    Person person = employeeWithStampings();

    consistencyManager.updatePersonSituation(person.id, FROM);
    JPA.em().flush();
    JPA.em().clear();

    for (LocalDate day : WORKED_DAYS) {
      PersonDay personDay = personDayDao.getPersonDay(person, day).get();
      assertEquals("tempo a lavoro del " + day, TIME_AT_WORK,
          personDay.getTimeAtWork().intValue());
    }
    List<PersonDay> personDays =
        personDayDao.getPersonDayInPeriod(person, FROM, Optional.of(LocalDate.now()));
    assertEquals("un person day per ogni giorno ricalcolato",
        Days.daysBetween(FROM, LocalDate.now()).getDays() + 1, personDays.size());
    PersonDay previous = null;
    for (PersonDay personDay : personDays) {
      int expected = personDay.getDate().getDayOfMonth() == 1 || previous == null
          ? personDay.getDifference()
          : personDay.getDifference() + previous.getProgressive();
      assertEquals("progressivo del " + personDay.getDate(), expected,
          personDay.getProgressive().intValue());
      previous = personDay;
    }
  }

  /**
   * Il person day e la timbratura che il chiamante ha nel contesto prima del ricalcolo restano
   * gestiti: le modifiche fatte dopo il ricalcolo vengono salvate.
   */
  @Test
  public void callerEntitiesStayManaged() {
    Person person = employeeWithStampings();
    PersonDay callerDay = personDayDao.getPersonDay(person, WORKED_DAYS[2]).get();
    Stamping callerStamping = callerDay.getStampings().get(0);

    consistencyManager.updatePersonSituation(person.id, FROM);

    assertTrue("person day del chiamante gestito", JPA.em().contains(callerDay));
    assertTrue("timbratura del chiamante gestita", JPA.em().contains(callerStamping));
    // Play salva solo le entità su cui si chiama save(), che su un'entità staccata dal contesto
    // fallirebbe (persist di un'entità detached)
    callerDay.setNote("nota dopo il ricalcolo");
    callerDay.save();
    callerStamping.setNote("nota dopo il ricalcolo");
    callerStamping.save();
    JPA.em().flush();
    JPA.em().clear();

    assertEquals("nota dopo il ricalcolo",
        personDayDao.getPersonDayById(callerDay.id).getNote());
    assertEquals("nota dopo il ricalcolo",
        ((Stamping) Stamping.findById(callerStamping.id)).getNote());
  }

  /**
   * Il person day che il chiamante raggiunge da una sua timbratura è un proxy (relazione LAZY):
   * anche così resta gestito e le modifiche fatte dopo il ricalcolo vengono salvate.
   */
  @Test
  public void callerProxyStaysManaged() {
    Person person = employeeWithStampings();
    Long stampingId = personDayDao.getPersonDay(person, WORKED_DAYS[2]).get()
        .getStampings().get(0).id;
    JPA.em().clear();
    Stamping callerStamping = Stamping.findById(stampingId);
    PersonDay callerDay = callerStamping.getPersonDay();
    assertTrue("il chiamante ha un proxy", callerDay instanceof HibernateProxy);

    consistencyManager.updatePersonSituation(person.id, FROM);

    assertTrue("person day del chiamante gestito", JPA.em().contains(callerDay));
    callerDay.setNote("nota dopo il ricalcolo");
    callerDay.save();
    JPA.em().flush();
    JPA.em().clear();

    // su un proxy il campo id non è valorizzato: serve il getter
    assertEquals("nota dopo il ricalcolo",
        personDayDao.getPersonDayById(callerDay.getId()).getNote());
  }

  /**
   * Dipendente con timbrature 9-12 nei giorni di {@link #WORKED_DAYS}, in un contesto pulito.
   */
  private Person employeeWithStampings() {
    JPA.em().clear();
    Person person = h2Examples.activeNormalEmployee(BEGIN);
    for (LocalDate day : WORKED_DAYS) {
      PersonDay personDay = personDayManager.getOrCreateAndPersistPersonDay(person, day);
      stamping(personDay, 9, WayType.in);
      stamping(personDay, 12, WayType.out);
      personDay.save();
    }
    JPA.em().flush();
    JPA.em().clear();
    return Person.findById(person.id);
  }

  private static void stamping(PersonDay personDay, int hour, WayType way) {
    Stamping stamping = new Stamping(personDay, personDay.getDate().toLocalDateTime(
        new LocalTime(hour, 0)));
    stamping.setWay(way);
    stamping.save();
  }
}
