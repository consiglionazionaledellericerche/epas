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

import common.injection.StaticInject;
import dao.CompetenceCodeDao;
import dao.CompetenceDao;
import db.h2support.H2Examples;
import javax.inject.Inject;
import models.Competence;
import models.CompetenceCode;
import models.Office;
import models.Person;
import models.PersonShift;
import models.PersonShiftDay;
import models.PersonShiftShiftType;
import models.ShiftCategories;
import models.ShiftTimeTable;
import models.ShiftType;
import models.ShiftTypeMonth;
import models.enumerate.CalculationType;
import models.enumerate.ShiftSlot;
import org.joda.time.LocalDate;
import org.joda.time.LocalTime;
import org.joda.time.YearMonth;
import org.junit.Before;
import org.junit.Test;
import play.db.jpa.JPA;
import play.test.UnitTest;

/**
 * Le competenze di turno nel mese di un trasferimento: ogni sede ha le ore dei propri servizi.
 */
@StaticInject
public class ShiftOfficeCompetencesTest extends UnitTest {

  private static final LocalDate BEGIN = new LocalDate(2026, 1, 1);
  private static final YearMonth MARCH = new YearMonth(2026, 3);

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static ShiftManager2 shiftManager2;
  @Inject
  private static CompetenceDao competenceDao;
  @Inject
  private static CompetenceCodeDao competenceCodeDao;

  private PersonShift personShift;
  private Person person;
  private ShiftType first;
  private ShiftType second;

  /**
   * Una persona con due turni feriali nella prima sede e uno nella seconda.
   */
  @Before
  public void createShifts() {
    person = h2Examples.activeNormalEmployee(BEGIN);
    personShift = new PersonShift();
    personShift.setPerson(person);
    personShift.setBeginDate(BEGIN);
    personShift.save();
    first = activity(person);
    second = activity(h2Examples.activeNormalEmployee(BEGIN));
    shift(first, new LocalDate(2026, 3, 10));
    shift(first, new LocalDate(2026, 3, 11));
    shift(second, new LocalDate(2026, 3, 17));
  }

  @Test
  public void eachOfficeGetsOnlyItsShifts() {
    final ShiftTypeMonth firstMonth = approve(first);
    final ShiftTypeMonth secondMonth = approve(second);
    shiftManager2.assignShiftCompetences(firstMonth);
    shiftManager2.assignShiftCompetences(secondMonth);
    // una nuova approvazione non aggiunge i turni dell'altra sede
    shiftManager2.assignShiftCompetences(firstMonth);

    final int firstMinutes = minutes(first);
    final int secondMinutes = minutes(second);
    assertTrue("minuti " + secondMinutes, secondMinutes > 0);
    assertEquals(2 * secondMinutes, firstMinutes);
  }

  @Test
  public void previousResidualIsCountedOnce() {
    final ShiftTypeMonth firstMonth = approve(first);
    final ShiftTypeMonth secondMonth = approve(second);
    shiftManager2.assignShiftCompetences(firstMonth);
    shiftManager2.assignShiftCompetences(secondMonth);
    final int firstMinutes = minutes(first);
    final int secondMinutes = minutes(second);

    final Competence february = new Competence(person, shiftCode(), 2026, 2);
    february.setOffice(officeOf(first));
    february.setExceededMins(20);
    february.save();
    JPA.em().flush();
    shiftManager2.assignShiftCompetences(firstMonth);
    shiftManager2.assignShiftCompetences(secondMonth);

    assertEquals(firstMinutes + 20, minutes(first));
    assertEquals(secondMinutes, minutes(second));
  }

  /**
   * Se la prima sede non approva il mese il residuo va all'altra; se poi lo approva passa a lei.
   */
  @Test
  public void residualFollowsTheApprovedOffice() {
    final Competence february = new Competence(person, shiftCode(), 2026, 2);
    february.setOffice(officeOf(first));
    february.setExceededMins(20);
    february.save();

    shiftManager2.assignShiftCompetences(approve(second));
    final int withResidual = minutes(second);

    shiftManager2.assignShiftCompetences(approve(first));
    assertEquals(withResidual - 20, minutes(second));
    assertEquals(2 * (withResidual - 20) + 20, minutes(first));
  }

  /**
   * Se la sede che ha il residuo toglie l'approvazione, e nessun'altra ha approvato, lo conserva;
   * se poi approva l'altra passa a lei, senza essere contato due volte.
   */
  @Test
  public void residualIsKeptAfterDisapproval() {
    residual();
    final ShiftTypeMonth secondMonth = approve(second);
    shiftManager2.assignShiftCompetences(secondMonth);

    disapprove(secondMonth);
    assertEquals(20, minutes(second));
    assertEquals(20, shiftManager2.getPersonResidualShiftCompetence(person, MARCH.plusMonths(1)));

    shiftManager2.assignShiftCompetences(approve(first));
    assertEquals(0, minutes(second));
    // due turni da 400 minuti più il residuo, contato una volta
    assertEquals(minutes(first) % 60,
        shiftManager2.getPersonResidualShiftCompetence(person, MARCH.plusMonths(1)));
  }

  @Test
  public void residualIsKeptAfterBothDisapprovals() {
    residual();
    final ShiftTypeMonth firstMonth = approve(first);
    shiftManager2.assignShiftCompetences(firstMonth);
    final ShiftTypeMonth secondMonth = approve(second);
    shiftManager2.assignShiftCompetences(secondMonth);

    disapprove(firstMonth);
    assertEquals(0, minutes(first));
    disapprove(secondMonth);
    assertEquals(20, minutes(first) + minutes(second));
  }

  /**
   * L'approvazione della seconda sede non cambia a chi spetta il residuo: le correzioni a mano
   * dell'altra restano. Se invece cambia, il ricalcolo è segnalato.
   */
  @Test
  public void otherOfficeIsRecomputedOnlyIfResidualMoves() {
    residual();
    final ShiftTypeMonth firstMonth = approve(first);
    assertTrue(shiftManager2.assignShiftCompetences(firstMonth).isEmpty());
    final Competence corrected = competenceDao.getCompetence(person, 2026, 3, shiftCode(),
        officeOf(first)).get();
    corrected.setValueApproved(1);
    corrected.save();

    assertTrue(shiftManager2.assignShiftCompetences(approve(second)).isEmpty());
    assertEquals(1, corrected.getValueApproved());

    firstMonth.setApproved(false);
    firstMonth.save();
    JPA.em().flush();
    assertEquals(1, shiftManager2.assignShiftCompetences(firstMonth).size());
  }

  private void residual() {
    final Competence february = new Competence(person, shiftCode(), 2026, 2);
    february.setOffice(officeOf(first));
    february.setExceededMins(20);
    february.save();
  }

  private void disapprove(ShiftTypeMonth month) {
    month.setApproved(false);
    month.save();
    JPA.em().flush();
    shiftManager2.assignShiftCompetences(month);
  }

  private int minutes(ShiftType activity) {
    JPA.em().flush();
    final Competence competence = competenceDao.getCompetence(person, 2026, 3, shiftCode(),
        officeOf(activity)).get();
    return competence.getValueApproved() * 60 + competence.getExceededMins();
  }

  private static CompetenceCode shiftCode() {
    return competenceCodeDao.getCompetenceCodeByCode("T1");
  }

  private static Office officeOf(ShiftType activity) {
    return activity.getShiftCategories().getOffice();
  }

  private ShiftType activity(Person supervisor) {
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
    timeTable.setPaidMinutesMorning(400);
    timeTable.setPaidMinutesAfternoon(400);
    timeTable.setCalculationType(CalculationType.standard_CNR);
    timeTable.setOffice(supervisor.getOffice());
    timeTable.save();

    final ShiftType activity = new ShiftType();
    activity.setType("Attività di test");
    activity.setDescription("Attività di test");
    activity.setShiftCategories(category);
    activity.setShiftTimeTable(timeTable);
    activity.save();

    final PersonShiftShiftType period = new PersonShiftShiftType();
    period.setPersonShift(personShift);
    period.setShiftType(activity);
    period.setBeginDate(BEGIN);
    period.save();
    activity.getPersonShiftShiftTypes().add(period);
    return activity;
  }

  private void shift(ShiftType activity, LocalDate date) {
    final PersonShiftDay shift = new PersonShiftDay();
    shift.setPersonShift(personShift);
    shift.setShiftType(activity);
    shift.setShiftSlot(ShiftSlot.MORNING);
    shift.setDate(date);
    shift.setExceededThresholds(0);
    shift.save();
  }

  private static ShiftTypeMonth approve(ShiftType activity) {
    final ShiftTypeMonth month = new ShiftTypeMonth();
    month.setShiftType(activity);
    month.setYearMonth(MARCH);
    month.setApproved(true);
    month.save();
    JPA.em().flush();
    return month;
  }
}
