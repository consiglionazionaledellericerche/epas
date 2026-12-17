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
import com.google.common.collect.ImmutableSet;
import common.injection.StaticInject;
import dao.absences.AbsenceComponentDao;
import db.h2support.H2Examples;
import db.h2support.base.H2AbsenceSupport;
import java.util.List;
import javax.inject.Inject;
import javax.persistence.EntityTransaction;
import models.Contract;
import models.ContractMandatoryTimeSlot;
import models.Person;
import models.PersonDay;
import models.Stamping;
import models.Stamping.WayType;
import models.TimeSlot;
import models.absences.Absence;
import models.absences.JustifiedType.JustifiedTypeName;
import models.absences.definitions.DefaultAbsenceType;
import models.enumerate.MealTicketBehaviour;
import org.joda.time.LocalDate;
import org.joda.time.LocalTime;
import org.junit.After;
import org.junit.Test;
import play.db.jpa.JPA;
import play.jobs.JobsPlugin;
import play.test.UnitTest;

/**
 * Permesso breve della fascia obbligatoria (issue #647): più controlli sullo stesso person day
 * non inseriscono più di un permesso breve, e i permessi brevi doppi già presenti vengono
 * rimossi.
 */
@StaticInject
public class MandatoryTimeSlotShortPermissionTest extends UnitTest {

  private static final LocalDate BEGIN = new LocalDate(2026, 1, 1);
  // mercoledì non festivo
  private static final LocalDate DAY = new LocalDate(2026, 12, 2);
  // fascia 9-13, timbrature 10-14: manca un'ora
  private static final int MISSING_MINUTES = 60;
  private static final int CONCURRENT_CHECKS = 5;
  private static final long WAIT_MILLIS = 10_000;

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static H2AbsenceSupport h2AbsenceSupport;
  @Inject
  private static PersonDayManager personDayManager;
  @Inject
  private static AbsenceComponentDao absenceComponentDao;

  /**
   * Il runner dei test chiude la transazione corrente: se un test l'ha chiusa, ne riapre una.
   */
  @After
  public void restoreTransaction() {
    EntityTransaction tx = JPA.em().getTransaction();
    if (!tx.isActive()) {
      tx.begin();
    }
  }

  /**
   * Più controlli avviati nella stessa transazione partono insieme al commit: il permesso
   * breve viene inserito una volta sola.
   */
  @Test
  public void concurrentChecksInsertOneShortPermission() throws InterruptedException {
    PersonDay personDay = personDayWithMissingHour();
    commit();

    long completed = JobsPlugin.executor.getCompletedTaskCount();
    for (int i = 0; i < CONCURRENT_CHECKS; i++) {
      personDayManager.checkAndManageMandatoryTimeSlot(personDay);
    }
    commit();
    waitForJobs(completed + CONCURRENT_CHECKS, personDay.id);

    assertOneShortPermission(personDay.id);
  }

  /**
   * I permessi brevi doppi già presenti nel giorno vengono rimossi: ne resta uno, con i minuti
   * mancanti nella fascia.
   */
  @Test
  public void duplicateShortPermissionsAreRemoved() throws InterruptedException {
    PersonDay personDay = personDayWithMissingHour();
    Person person = personDay.getPerson();
    h2AbsenceSupport.absence(DefaultAbsenceType.A_PB, DAY,
        Optional.of(JustifiedTypeName.specified_minutes_limit), 30, person);
    h2AbsenceSupport.absence(DefaultAbsenceType.A_PB, DAY,
        Optional.of(JustifiedTypeName.specified_minutes_limit), 30, person);
    commit();
    assertEquals(2, shortPermissions(personDay.id).size());

    long completed = JobsPlugin.executor.getCompletedTaskCount();
    personDayManager.checkAndManageMandatoryTimeSlot(personDay);
    commit();
    waitForJobs(completed + 1, personDay.id);

    assertOneShortPermission(personDay.id);
  }

  private PersonDay personDayWithMissingHour() {
    if (!absenceComponentDao.absenceTypeByCode("PB").isPresent()) {
      absenceComponentDao.buildOrEditAbsenceType("PB", "Permesso breve", 0,
          ImmutableSet.of(absenceComponentDao
              .getOrBuildJustifiedType(JustifiedTypeName.specified_minutes_limit)),
          null, 0, true, false, MealTicketBehaviour.notAllowMealTicket, "PB", null);
    }
    Person person = h2Examples.activeNormalEmployee(BEGIN);
    Contract contract = person.getContracts().get(0);

    TimeSlot timeSlot = new TimeSlot();
    timeSlot.setOffice(person.getOffice());
    timeSlot.setDescription("Fascia 9-13");
    timeSlot.setBeginSlot(new LocalTime(9, 0));
    timeSlot.setEndSlot(new LocalTime(13, 0));
    timeSlot.save();

    ContractMandatoryTimeSlot mandatoryTimeSlot = new ContractMandatoryTimeSlot();
    mandatoryTimeSlot.setContract(contract);
    mandatoryTimeSlot.setTimeSlot(timeSlot);
    mandatoryTimeSlot.setBeginDate(BEGIN);
    mandatoryTimeSlot.save();

    PersonDay personDay = h2AbsenceSupport.getPersonDay(person, DAY);
    stamping(personDay, new LocalTime(10, 0), WayType.in);
    stamping(personDay, new LocalTime(14, 0), WayType.out);
    return personDay;
  }

  private static void stamping(PersonDay personDay, LocalTime time, WayType way) {
    Stamping stamping = new Stamping(personDay, DAY.toLocalDateTime(time));
    stamping.setWay(way);
    stamping.save();
  }

  private static void assertOneShortPermission(Long personDayId) {
    List<Absence> shortPermissions = shortPermissions(personDayId);
    assertEquals("un solo permesso breve", 1, shortPermissions.size());
    assertEquals(Integer.valueOf(MISSING_MINUTES), shortPermissions.get(0).getJustifiedMinutes());
  }

  private static boolean hasOneShortPermission(Long personDayId) {
    List<Absence> shortPermissions = shortPermissions(personDayId);
    return shortPermissions.size() == 1
        && Integer.valueOf(MISSING_MINUTES).equals(shortPermissions.get(0).getJustifiedMinutes());
  }

  private static List<Absence> shortPermissions(Long personDayId) {
    JPA.em().clear();
    return Absence.find("personDay.id = ?1 and absenceType.code = ?2", personDayId, "PB")
        .fetch();
  }

  /**
   * Aspetta, al massimo {@link #WAIT_MILLIS}, che il giorno abbia il permesso breve atteso e
   * che il pool dei job abbia completato almeno il numero di task indicato.
   *
   * <p>Il contatore del pool conta anche job estranei al test: da solo potrebbe far uscire
   * dall'attesa prima del commit dei controlli. La condizione sul permesso breve da sola non
   * aspetterebbe i controlli successivi al primo, che sono quelli che inseriscono i doppioni.
   * Se la scadenza passa senza le due condizioni, l'asserzione successiva dice cosa manca.</p>
   */
  private static void waitForJobs(long completedTasks, Long personDayId)
      throws InterruptedException {
    long deadline = System.currentTimeMillis() + WAIT_MILLIS;
    while (System.currentTimeMillis() < deadline
        && (JobsPlugin.executor.getCompletedTaskCount() < completedTasks
            || !hasOneShortPermission(personDayId))) {
      Thread.sleep(50);
    }
  }

  private static void commit() {
    JPA.em().getTransaction().commit();
    JPA.em().getTransaction().begin();
  }
}
