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
import db.h2support.H2Examples;
import models.Person;
import models.PersonDay;
import models.PersonShift;
import models.PersonShiftDay;
import models.PersonShiftDayInTrouble;
import models.PersonShiftShiftType;
import models.ShiftCategories;
import models.ShiftTimeTable;
import models.ShiftType;
import models.ShiftTypeMonth;
import models.Stamping;
import models.Stamping.WayType;
import models.enumerate.ShiftSlot;
import models.enumerate.ShiftTroubles;
import org.joda.time.LocalDate;
import org.joda.time.LocalTime;
import org.joda.time.YearMonth;
import org.junit.Test;
import play.db.jpa.JPA;
import play.test.UnitTest;

/**
 * Controlli sulle tolleranze dei turni dopo l'arrivo delle timbrature. Le timbrature arrivano
 * nel giorno stesso del turno, quando il turno è ancora segnato come giorno futuro e i
 * controlli non possono essere fatti: i ricalcoli successivi (compreso quello notturno, che
 * parte dal primo giorno del mese precedente) devono ricontrollare il turno.
 */
@StaticInject
public class ShiftToleranceRecheckTest extends UnitTest {

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static PersonDayManager personDayManager;
  @Inject
  private static ConsistencyManager consistencyManager;
  @Inject
  private static ShiftManager2 shiftManager2;

  private static final LocalDate YESTERDAY = LocalDate.now().minusDays(1);

  /**
   * Un ricalcolo che parte da un giorno precedente ricontrolla il turno di ieri, rimasto
   * segnato come giorno futuro, e rileva l'ingresso oltre la tolleranza minima.
   */
  @Test
  public void laterRecomputeChecksTolerances() {
    ShiftType activity = activity();
    PersonShiftDay shift = shiftWithStampings(activity, ShiftSlot.MORNING, 7, 30, 14, 0);

    consistencyManager.updatePersonSituation(personOf(shift).id, YESTERDAY.minusDays(3));

    PersonShiftDay checked = reload(shift);
    assertFalse(checked.hasError(ShiftTroubles.FUTURE_DAY));
    assertTrue(checked.hasError(ShiftTroubles.MIN_ENTRANCE_TOLERANCE_EXCEEDED));
    assertEquals(1, checked.getExceededThresholds());
  }

  /**
   * Un ingresso oltre la tolleranza massima rende il turno non valido.
   */
  @Test
  public void laterRecomputeInvalidatesShift() {
    ShiftType activity = activity();
    PersonShiftDay shift = shiftWithStampings(activity, ShiftSlot.MORNING, 9, 0, 14, 0);

    consistencyManager.updatePersonSituation(personOf(shift).id, YESTERDAY.minusDays(3));

    PersonShiftDay checked = reload(shift);
    assertFalse(checked.hasError(ShiftTroubles.FUTURE_DAY));
    assertTrue(checked.hasError(ShiftTroubles.MAX_ENTRANCE_TOLERANCE_EXCEEDED));
  }

  /**
   * I turni dei mesi già approvati non sono ricontrollati dai ricalcoli che partono da un
   * giorno precedente.
   */
  @Test
  public void approvedMonthIsNotRechecked() {
    ShiftType activity = activity();
    PersonShiftDay shift = shiftWithStampings(activity, ShiftSlot.MORNING, 7, 30, 14, 0);
    approve(activity, YESTERDAY);

    consistencyManager.updatePersonSituation(personOf(shift).id, YESTERDAY.minusDays(3));

    PersonShiftDay checked = reload(shift);
    assertTrue(checked.hasError(ShiftTroubles.FUTURE_DAY));
    assertFalse(checked.hasError(ShiftTroubles.MIN_ENTRANCE_TOLERANCE_EXCEEDED));
  }

  /**
   * Il turno del giorno da cui parte il ricalcolo è controllato anche se il mese è approvato,
   * come prima della correzione.
   */
  @Test
  public void recomputeDayIsAlwaysChecked() {
    ShiftType activity = activity();
    PersonShiftDay shift = shiftWithStampings(activity, ShiftSlot.MORNING, 7, 30, 14, 0);
    approve(activity, YESTERDAY);

    consistencyManager.updatePersonSituation(personOf(shift).id, YESTERDAY);

    PersonShiftDay checked = reload(shift);
    assertFalse(checked.hasError(ShiftTroubles.FUTURE_DAY));
    assertTrue(checked.hasError(ShiftTroubles.MIN_ENTRANCE_TOLERANCE_EXCEEDED));
  }

  /**
   * I ricalcoli che partono da molto indietro non ricontrollano i turni precedenti alla
   * finestra del ricalcolo notturno (dal primo giorno del mese precedente).
   */
  @Test
  public void shiftBeforeWindowIsNotRechecked() {
    ShiftType activity = activity();
    LocalDate oldDay = ConsistencyManager.shiftRecheckWindowStart().minusDays(5);
    PersonShiftDay shift =
        shiftWithStampings(activity, ShiftSlot.MORNING, oldDay, 7, 30, 14, 0);

    consistencyManager.updatePersonSituation(personOf(shift).id, oldDay.minusDays(3));

    PersonShiftDay checked = reload(shift);
    assertTrue(checked.hasError(ShiftTroubles.FUTURE_DAY));
    assertFalse(checked.hasError(ShiftTroubles.MIN_ENTRANCE_TOLERANCE_EXCEEDED));
  }

  /**
   * Il turno precedente alla finestra è controllato se il ricalcolo parte dal suo giorno.
   */
  @Test
  public void shiftBeforeWindowIsCheckedFromItsDay() {
    ShiftType activity = activity();
    LocalDate oldDay = ConsistencyManager.shiftRecheckWindowStart().minusDays(5);
    PersonShiftDay shift =
        shiftWithStampings(activity, ShiftSlot.MORNING, oldDay, 7, 30, 14, 0);

    consistencyManager.updatePersonSituation(personOf(shift).id, oldDay);

    PersonShiftDay checked = reload(shift);
    assertFalse(checked.hasError(ShiftTroubles.FUTURE_DAY));
    assertTrue(checked.hasError(ShiftTroubles.MIN_ENTRANCE_TOLERANCE_EXCEEDED));
  }

  /**
   * Il ricontrollo dei giorni di turno segnala sugli altri slot i problemi di un turno non
   * valido e li toglie quando il turno torna valido.
   */
  @Test
  public void shiftDaysRecheckPropagatesProblemsOnOtherSlot() {
    ShiftType activity = activity();
    PersonShiftDay morning = shiftWithStampings(activity, ShiftSlot.MORNING, 7, 0, 14, 0);
    PersonShiftDay afternoon = shiftWithStampings(activity, ShiftSlot.AFTERNOON, 16, 0, 20, 0);

    consistencyManager.updatePersonSituation(personOf(morning).id, YESTERDAY.minusDays(3));
    consistencyManager.updatePersonSituation(personOf(afternoon).id, YESTERDAY.minusDays(3));
    flushAndClear();
    shiftManager2.checkShiftDaysInPeriod(ShiftType.findById(activity.id),
        YESTERDAY.minusDays(3), YESTERDAY);

    flushAndClear();
    PersonShiftDay checkedMorning = PersonShiftDay.findById(morning.id);
    PersonShiftDay checkedAfternoon = PersonShiftDay.findById(afternoon.id);
    assertTrue(checkedAfternoon.hasError(ShiftTroubles.MAX_ENTRANCE_TOLERANCE_EXCEEDED));
    assertFalse(checkedAfternoon.hasError(ShiftTroubles.PROBLEMS_ON_OTHER_SLOT));
    assertTrue(checkedMorning.hasError(ShiftTroubles.PROBLEMS_ON_OTHER_SLOT));
  }

  /**
   * Attività con fascia mattutina 7-14 e pomeridiana 14-20, tolleranze di 10 minuti (60 la
   * massima) su ingresso e uscita, pausa di 30 minuti (60 la massima), una soglia superabile.
   */
  private ShiftType activity() {
    final Person supervisor = h2Examples.normalEmployee(LocalDate.now().minusMonths(3),
        Optional.absent());

    final ShiftCategories category = new ShiftCategories();
    category.setDescription("Servizio di test");
    category.setSupervisor(supervisor);
    category.setOffice(supervisor.getOffice());
    category.save();

    final ShiftTimeTable timeTable = new ShiftTimeTable();
    timeTable.setStartMorning(new LocalTime(7, 0));
    timeTable.setEndMorning(new LocalTime(14, 0));
    timeTable.setStartAfternoon(new LocalTime(14, 0));
    timeTable.setEndAfternoon(new LocalTime(20, 0));
    timeTable.setOffice(supervisor.getOffice());
    timeTable.save();

    final ShiftType activity = new ShiftType();
    activity.setType("Attività di test");
    activity.setDescription("Attività di test");
    activity.setShiftCategories(category);
    activity.setShiftTimeTable(timeTable);
    activity.setEntranceTolerance(10);
    activity.setEntranceMaxTolerance(60);
    activity.setExitTolerance(10);
    activity.setExitMaxTolerance(60);
    activity.setBreakInShift(30);
    activity.setBreakMaxInShift(60);
    activity.setMaxToleranceAllowed(1);
    activity.save();
    return activity;
  }

  /**
   * Turno di ieri per una nuova persona assegnata all'attività, con un'entrata e un'uscita
   * agli orari indicati. Come quando le timbrature arrivano nel giorno del turno, il turno è
   * segnato come giorno futuro e non ha altre segnalazioni.
   */
  private PersonShiftDay shiftWithStampings(ShiftType activity, ShiftSlot slot,
      int inHour, int inMinute, int outHour, int outMinute) {
    return shiftWithStampings(activity, slot, YESTERDAY, inHour, inMinute, outHour, outMinute);
  }

  /**
   * Come sopra, per un turno nel giorno indicato.
   */
  private PersonShiftDay shiftWithStampings(ShiftType activity, ShiftSlot slot, LocalDate date,
      int inHour, int inMinute, int outHour, int outMinute) {
    final Person person = h2Examples.activeNormalEmployee(LocalDate.now().minusMonths(3));

    final PersonShift personShift = new PersonShift();
    personShift.setPerson(person);
    personShift.setBeginDate(LocalDate.now().minusMonths(3));
    personShift.save();

    final PersonShiftShiftType period = new PersonShiftShiftType();
    period.setPersonShift(personShift);
    period.setShiftType(activity);
    period.setBeginDate(LocalDate.now().minusMonths(3));
    period.save();
    activity.getPersonShiftShiftTypes().add(period);

    final PersonDay personDay = personDayManager.getOrCreateAndPersistPersonDay(person, date);
    stamping(personDay, inHour, inMinute, WayType.in);
    stamping(personDay, outHour, outMinute, WayType.out);

    final PersonShiftDay shift = new PersonShiftDay();
    shift.setPersonShift(personShift);
    shift.setShiftType(activity);
    shift.setShiftSlot(slot);
    shift.setDate(date);
    shift.setExceededThresholds(0);
    shift.save();
    new PersonShiftDayInTrouble(shift, ShiftTroubles.FUTURE_DAY).save();

    flushAndClear();
    return shift;
  }

  private static void stamping(PersonDay personDay, int hour, int minute,
      WayType way) {
    final Stamping stamping = new Stamping(personDay,
        personDay.getDate().toLocalDateTime(new LocalTime(hour, minute)));
    stamping.setWay(way);
    stamping.save();
  }

  private static void approve(ShiftType activity, LocalDate date) {
    final ShiftTypeMonth month = new ShiftTypeMonth();
    month.setShiftType(ShiftType.findById(activity.id));
    month.setYearMonth(new YearMonth(date));
    month.setApproved(true);
    month.save();
    flushAndClear();
  }

  private static Person personOf(PersonShiftDay shift) {
    return ((PersonShiftDay) PersonShiftDay.findById(shift.id)).getPersonShift().getPerson();
  }

  private static PersonShiftDay reload(PersonShiftDay shift) {
    flushAndClear();
    return PersonShiftDay.findById(shift.id);
  }

  private static void flushAndClear() {
    JPA.em().flush();
    JPA.em().clear();
  }
}
