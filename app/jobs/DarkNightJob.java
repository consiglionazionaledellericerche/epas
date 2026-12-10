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

package jobs;

import com.google.common.base.Optional;
import com.google.common.collect.ImmutableList;
import dao.PersonDao;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import manager.ConsistencyManager;
import manager.PersonDayInTroubleManager;
import manager.ShiftManager2;
import models.ShiftType;
import models.enumerate.Troubles;
import org.joda.time.DateTimeConstants;
import org.joda.time.LocalDate;
import play.Play;
import play.jobs.Job;
import play.libs.F.Promise;
import play.jobs.On;

/**
 * Job notturno per l'allineamento delle situazioni dei dipendenti.
 *
 * @author dario
 *
 */
@SuppressWarnings("rawtypes")
@Slf4j
@On("0 1 5 * * ?") // Ore 5:01
// @Every("30s") // ogni 30 secondi.
public class DarkNightJob extends Job {

  private static final List<Integer> weekEnd = ImmutableList
      .of(DateTimeConstants.SATURDAY, DateTimeConstants.SUNDAY);

  @Inject
  static ConsistencyManager consistencyManager;
  @Inject
  static PersonDao personDao;
  @Inject
  static PersonDayInTroubleManager personDayInTroubleManager;
  @Inject
  static ShiftManager2 shiftManager2;

  /**
   * Esecuzione Job.
   */
  @Override
  public void doJob() {

    //in modo da inibire l'esecuzione dei job in base alla configurazione
    if (!"true".equals(Play.configuration.getProperty(Bootstrap.JOBS_CONF))) {
      log.info("{} interrotto. Disattivato dalla configurazione.", getClass().getName());
      return;
    }

    log.info("Start DarkNightJob");


    try {
      // Si attende la fine dei ricalcoli delle persone: i controlli sui giorni di turno si
      // basano sulle segnalazioni dei singoli turni, aggiornate dai ricalcoli.
      consistencyManager.fixPersonSituation(Optional.absent(), Optional.absent(),
          LocalDate.now().minusMonths(1).dayOfMonth().withMinimumValue(), false).get();
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      log.error("DarkNightJob interrotto durante il ricalcolo delle persone", ex);
      return;
    } catch (ExecutionException ex) {
      log.error("Errore nel ricalcolo di almeno una persona", ex);
    }

    LocalDate begin = LocalDate.now().minusMonths(1).dayOfMonth().withMinimumValue();
    LocalDate end = LocalDate.now().minusDays(1);

    checkShiftDays(begin, end);

    if (!weekEnd.contains(LocalDate.now().getDayOfWeek())) {
      log.debug("Inizia la parte di invio email...");

      personDayInTroubleManager.sendTroubleEmails(personDao.eligiblesForSendingAlerts(),
          begin, end, ImmutableList.of(Troubles.UNCOUPLED_WORKING));
    }

    log.info("Concluso DarkNightJob");

  }

  /**
   * Ricontrolla i giorni di turno di tutte le attività nel periodo (copertura degli slot e
   * problemi sugli altri slot), dopo che il ricalcolo delle persone ha ricontrollato i singoli
   * turni. Ogni attività è elaborata in un job separato: i controlli di un'attività non
   * toccano i turni delle altre.
   */
  private void checkShiftDays(LocalDate begin, LocalDate end) {
    final List<Long> activityIds = new ArrayList<>();
    for (Object activity : ShiftType.findAll()) {
      activityIds.add(((ShiftType) activity).id);
    }
    final List<Promise<Void>> results = new ArrayList<>();
    for (Long activityId : activityIds) {
      results.add(new Job<Void>() {
        @Override
        public void doJob() {
          final ShiftType activity = ShiftType.findById(activityId);
          shiftManager2.checkShiftDaysInPeriod(activity, begin, end);
        }
      }.now());
    }
    try {
      Promise.waitAll(results).get();
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      log.error("Interrotto il ricontrollo dei giorni di turno", ex);
      return;
    } catch (ExecutionException ex) {
      log.error("Errore nel ricontrollo dei giorni di turno di almeno un'attività", ex);
    }
    log.info("Ricontrollati i giorni di turno di {} attività dal {} al {}",
        activityIds.size(), begin, end);
  }
}
