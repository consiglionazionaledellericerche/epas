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

package controllers;

import com.google.common.base.Optional;
import common.injection.StaticInject;
import dao.CompetenceCodeDao;
import dao.absences.AbsenceComponentDao;
import db.h2support.H2Examples;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.inject.Inject;
import manager.MonthsRecapManager;
import manager.PersonOfficeManager;
import manager.recaps.OfficeMonthRecap;
import manager.services.absences.AbsenceService;
import models.Competence;
import models.Contract;
import models.ContractMonthRecap;
import models.Office;
import models.Person;
import models.PersonDay;
import models.Role;
import models.absences.Absence;
import models.absences.JustifiedType.JustifiedTypeName;
import org.joda.time.LocalDate;
import org.joda.time.YearMonth;
import org.junit.Before;
import org.junit.Test;
import play.db.jpa.JPA;
import play.mvc.Http.Response;
import play.mvc.Router;
import play.test.FunctionalTest;

/**
 * Il riepilogo mensile nel mese di un trasferimento: ogni sede vede i totali dei soli giorni in
 * cui la persona le afferiva, senza i residui del contratto.
 */
@StaticInject
public class MonthRecapsOfficeDaysTest extends FunctionalTest {

  private static final LocalDate BEGIN_2026 = new LocalDate(2026, 1, 1);
  private static final YearMonth MARCH = new YearMonth(2026, 3);
  private static final LocalDate TRANSFER = new LocalDate(2026, 3, 16);

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static MonthsRecapManager monthsRecapManager;
  @Inject
  private static PersonOfficeManager personOfficeManager;
  @Inject
  private static CompetenceCodeDao competenceCodeDao;
  @Inject
  private static AbsenceComponentDao absenceComponentDao;
  @Inject
  private static AbsenceService absenceService;

  private Person person;
  private Office source;
  private Office destination;

  /**
   * Una persona con due giorni lavorati, un riposo e uno straordinario prima e dopo il 16 marzo.
   */
  @Before
  public void createPerson() {
    absenceService.enumInitializator();
    person = h2Examples.normalEmployee(BEGIN_2026, Optional.absent());
    source = person.getOffice();
    destination = h2Examples.normalEmployee(BEGIN_2026, Optional.absent()).getOffice();
    // nomi brevi: compaiono insieme nella notifica del trasferimento
    source.setName("Sede A " + source.id);
    source.setCodeId("A-" + source.id);
    source.save();
    destination.setName("Sede B " + destination.id);
    destination.setCodeId("B-" + destination.id);
    destination.save();
    person.setName("Nome");
    person.setSurname("Cognome" + person.id);
    person.save();

    day(new LocalDate(2026, 3, 10), 490, 58);
    day(new LocalDate(2026, 3, 13), 400, -32);
    rest(day(new LocalDate(2026, 3, 12), 0, 0));
    day(new LocalDate(2026, 3, 16), 442, 10);
    day(new LocalDate(2026, 3, 20), 450, 18);
    rest(day(new LocalDate(2026, 3, 25), 0, 0));
    rest(day(new LocalDate(2026, 3, 26), 0, 0));

    final Contract contract = person.getContracts().get(0);
    final ContractMonthRecap cmr = new ContractMonthRecap();
    cmr.setContract(contract);
    cmr.setYear(2026);
    cmr.setMonth(3);
    cmr.setProgressivoFinaleMese(54);
    cmr.setOreLavorate(1782);
    cmr.setRecoveryDayUsed(3);
    cmr.setStraordinariMinutiS1Print(300);
    cmr.setRemainingMinutesCurrentYear(7777);
    cmr.save();
    contract.getContractMonthRecaps().add(cmr);
    JPA.em().flush();
  }

  @Test
  public void eachOfficeSeesTotalsOfItsOwnDays() {
    transfer(TRANSFER);
    overtime(source, 3);
    overtime(destination, 2);

    final OfficeMonthRecap inSource = onlyRecap(source);
    assertTrue(inSource.isPartial());
    assertEquals(26, inSource.getProgressivo());
    assertEquals(890, inSource.getOreLavorate());
    assertEquals(1, inSource.getRecoveryDayUsed());
    assertEquals(180, inSource.getStraordinarioMinuti());

    final OfficeMonthRecap inDestination = onlyRecap(destination);
    assertTrue(inDestination.isPartial());
    assertEquals(28, inDestination.getProgressivo());
    assertEquals(892, inDestination.getOreLavorate());
    assertEquals(2, inDestination.getRecoveryDayUsed());
    assertEquals(120, inDestination.getStraordinarioMinuti());
  }

  @Test
  public void withoutTransferInMonthTotalsAreThoseOfTheContract() {
    transfer(new LocalDate(2026, 4, 1));

    final OfficeMonthRecap recap = onlyRecap(source);
    assertFalse(recap.isPartial());
    assertEquals(54, recap.getProgressivo());
    assertEquals(1782, recap.getOreLavorate());
    assertEquals(3, recap.getRecoveryDayUsed());
    assertEquals(300, recap.getStraordinarioMinuti());
    assertTrue(monthsRecapManager.officeRecaps(person, MARCH, destination).isEmpty());
  }

  @Test
  public void pagesShowPartialTotalsWithoutResiduals() {
    // sede senza trasferimento nel mese: residui visibili
    final String sourceAdmin =
        h2Examples.userWithOfficeRole(source, Role.PERSONNEL_ADMIN).getUsername();
    final String destinationAdmin =
        h2Examples.userWithOfficeRole(destination, Role.PERSONNEL_ADMIN).getUsername();
    commit();
    login(sourceAdmin);
    assertTrue(content("showRecaps", source).contains("data-order=\"7777\""));

    transfer(TRANSFER);
    commit();
    final String inSource = content("showRecaps", source);
    assertFalse(inSource.contains("data-order=\"7777\""));
    assertTrue(inSource.contains("data-order=\"890\""));
    assertFalse(inSource.contains("data-order=\"1782\""));

    login(destinationAdmin);
    final String inDestination = content("showRecaps", destination);
    assertFalse(inDestination.contains("data-order=\"7777\""));
    assertTrue(inDestination.contains("data-order=\"892\""));
    assertFalse(content("customRecap", destination).contains("data-order=\"7777\""));
    assertIsOk(GET(url("generateSmartWorkingMonthlyRecap", destination)));
  }

  private OfficeMonthRecap onlyRecap(Office office) {
    final List<OfficeMonthRecap> recaps = monthsRecapManager.officeRecaps(person, MARCH, office);
    assertEquals(1, recaps.size());
    return recaps.get(0);
  }

  private void transfer(LocalDate date) {
    personOfficeManager.changeOffice(person, destination, date);
    JPA.em().flush();
  }

  private PersonDay day(LocalDate date, int timeAtWork, int difference) {
    final PersonDay personDay = new PersonDay(person, date, timeAtWork, difference, 0);
    personDay.save();
    return personDay;
  }

  private void rest(PersonDay personDay) {
    final Absence absence = new Absence();
    absence.setPersonDay(personDay);
    absence.setAbsenceType(absenceComponentDao.absenceTypeByCode("91").get());
    absence.setJustifiedType(absenceComponentDao
        .getOrBuildJustifiedType(JustifiedTypeName.all_day));
    absence.save();
    personDay.getAbsences().add(absence);
  }

  private void overtime(Office office, int hours) {
    final Competence competence = new Competence(person,
        competenceCodeDao.getCompetenceCodeByCode("S1"), 2026, 3, hours, "test");
    competence.setOffice(office);
    competence.save();
    JPA.em().flush();
  }

  private String content(String action, Office office) {
    final Response response = GET(url(action, office));
    assertIsOk(response);
    return getContent(response);
  }

  private String url(String action, Office office) {
    final Map<String, Object> args = new HashMap<>();
    args.put("year", 2026);
    args.put("month", 3);
    args.put("officeId", office.id);
    return Router.reverse("MonthRecaps." + action, args).url;
  }

  private void commit() {
    JPA.em().getTransaction().commit();
    JPA.em().getTransaction().begin();
  }

  private void login(String username) {
    POST("/login?username=" + username + "&password=" + H2Examples.DEFAULT_PASSWORD);
  }
}
