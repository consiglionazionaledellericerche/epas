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
import com.google.common.collect.Lists;
import common.injection.StaticInject;
import dao.CompetenceCodeDao;
import db.h2support.H2Examples;
import java.util.List;
import java.util.stream.Collectors;
import javax.inject.Inject;
import manager.attestati.dto.show.SeatCertification;
import manager.attestati.service.CertificationsComunication;
import models.Competence;
import models.CompetenceCode;
import models.CompetenceCodeGroup;
import models.Contract;
import models.Notification;
import models.Office;
import models.Person;
import models.PersonCompetenceCodes;
import models.PersonOffice;
import models.Role;
import models.UsersRolesOffices;
import models.enumerate.LimitType;
import models.enumerate.LimitUnit;
import models.enumerate.NotificationSubject;
import org.apache.commons.io.IOUtils;
import org.joda.time.LocalDate;
import org.junit.Before;
import org.junit.Test;
import play.db.jpa.JPA;
import play.test.UnitTest;

/**
 * Dati già presenti (afferenze, contratti, competenze, attestati) quando la persona cambia sede.
 */
@StaticInject
public class TransferDataAlignmentTest extends UnitTest {

  private static final LocalDate BEGIN = new LocalDate(2026, 1, 1);

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static PersonOfficeManager personOfficeManager;
  @Inject
  private static ContractManager contractManager;
  @Inject
  private static CompetenceManager competenceManager;
  @Inject
  private static CompetenceCodeDao competenceCodeDao;

  private Person person;
  private Office source;
  private Office destination;

  /**
   * Una persona nella sede A, che può passare alla sede B.
   */
  @Before
  public void createPerson() {
    person = h2Examples.normalEmployee(BEGIN, Optional.absent());
    source = rename(person.getOffice(), "A");
    destination = rename(h2Examples.normalEmployee(BEGIN, Optional.absent()).getOffice(), "B");
    // nomi brevi: compaiono insieme nella notifica del trasferimento
    person.setName("Nome");
    person.setSurname("Cognome" + person.id);
    person.save();
  }

  /**
   * Un trasferimento inserito prima di uno già previsto finisce il giorno precedente.
   */
  @Test
  public void transferBeforeAnotherOneDoesNotOverlap() {
    final Office third =
        rename(h2Examples.normalEmployee(BEGIN, Optional.absent()).getOffice(), "C");
    transfer(third, new LocalDate(2026, 6, 1));
    final PersonOffice middle = transfer(destination, new LocalDate(2026, 3, 1)).getPersonOffice();

    assertEquals(new LocalDate(2026, 5, 31), middle.getEndDate());
    assertTrue(personOfficeManager.validate(person).isEmpty());
    assertEquals(source, person.getOfficeAt(new LocalDate(2026, 2, 28)));
    assertEquals(destination, person.getOfficeAt(new LocalDate(2026, 4, 1)));
    assertEquals(third, person.getOfficeAt(new LocalDate(2026, 6, 1)));
  }

  /**
   * Un trasferimento verso la stessa sede di quello già previsto lo anticipa.
   */
  @Test
  public void transferToTheSameNextOfficeAnticipatesIt() {
    transfer(destination, new LocalDate(2026, 6, 1));
    transfer(destination, new LocalDate(2026, 3, 1));

    assertEquals(2, person.getPersonOffices().size());
    assertTrue(personOfficeManager.validate(person).isEmpty());
    assertEquals(source, person.getOfficeAt(new LocalDate(2026, 2, 28)));
    assertEquals(destination, person.getOfficeAt(new LocalDate(2026, 3, 1)));
  }

  /**
   * I giorni di un contratto che inizia prima della prima afferenza hanno una sede.
   */
  @Test
  public void contractBeforeFirstOfficeAnticipatesIt() {
    final PersonOffice first = person.getPersonOffices().iterator().next();
    first.setBeginDate(new LocalDate(2026, 6, 1));
    first.save();
    final Contract contract = person.getContracts().get(0);
    assertNull(person.getOfficeAt(BEGIN));

    contractManager.properContractUpdate(contract, BEGIN, true);

    assertEquals(BEGIN, first.getBeginDate());
    assertEquals(source, person.getOfficeAt(BEGIN));
  }

  /**
   * Con un trasferimento retroattivo le competenze dei mesi passati per intero alla nuova sede la
   * seguono; quelle del mese diviso tra le sedi restano dove sono e sono segnalate.
   */
  @Test
  public void pastTransferMovesCompetencesOfWholeMonths() {
    final Competence february = competence(source, 2, "S1", 1);
    final Competence march = competence(source, 3, "S1", 2);
    final Competence april = competence(source, 4, "S1", 3);

    final List<String> messages = transfer(destination, new LocalDate(2026, 3, 16)).getMessages();

    assertEquals(source, february.getOffice());
    assertEquals(source, march.getOffice());
    assertEquals(destination, april.getOffice());
    assertEquals(3, april.getValueApproved());
    assertTrue(messages.toString(),
        messages.stream().anyMatch(m -> m.contains("03/2026") && m.contains("verificare")));
    assertTrue(messages.toString(),
        messages.stream().anyMatch(m -> m.contains("04/2026") && m.contains("passata")));
  }

  /**
   * Gli avvisi sono raggruppati: uno per codice, con l'elenco dei mesi.
   */
  @Test
  public void messagesAreGroupedByMonth() {
    for (int month = 4; month <= 9; month++) {
      competence(source, month, "S1", 1);
      competence(source, month, "S2", 1);
    }

    final List<String> moved = transfer(destination, new LocalDate(2026, 4, 1)).getMessages()
        .stream().filter(m -> m.contains("passata")).collect(Collectors.toList());

    assertEquals(2, moved.size());
    assertTrue(moved.toString(), moved.get(0).contains("04/2026") && moved.get(0).contains("09/2026"));
  }

  /**
   * Se la persona torna poi alla stessa sede i ruoli restano e l'avviso lo dice.
   */
  @Test
  public void keptRolesAreReported() {
    transfer(destination, new LocalDate(2026, 3, 1));
    transfer(source, new LocalDate(2026, 9, 1));

    // un nuovo periodo in un'altra sede prima del rientro
    final Office third =
        rename(h2Examples.normalEmployee(BEGIN, Optional.absent()).getOffice(), "C");
    final List<String> messages = transfer(third, new LocalDate(2026, 2, 1)).getMessages();

    assertTrue(messages.toString(), messages.stream()
        .anyMatch(m -> m.contains("torna poi alla sede") && m.contains("restano attivi")));
  }

  /**
   * Un trasferimento non applicato la notte della decorrenza è recuperato, una volta sola.
   */
  @Test
  public void missedTransferIsAppliedOnce() {
    final UsersRolesOffices employee = role(source, Role.EMPLOYEE);
    final UsersRolesOffices admin = role(source, Role.PERSONNEL_ADMIN);
    // come un trasferimento inserito in anticipo e non ancora applicato
    final PersonOffice missed = person.changeOffice(destination, LocalDate.now().minusDays(2));
    person.getPersonOffices().forEach(PersonOffice::save);
    missed.setApplied(false);
    missed.save();
    JPA.em().flush();

    assertTrue(personOfficeManager.applyStartedTransfers() >= 1);
    JPA.em().flush();
    JPA.em().clear();

    assertNull(UsersRolesOffices.findById(employee.id));
    assertNull(UsersRolesOffices.findById(admin.id));
    assertEquals(1, UsersRolesOffices.count("user.id = ?1 and office.id = ?2 and role.name = ?3",
        person.getUser().id, destination.id, Role.EMPLOYEE));
    final String notified = "subject = ?1 and message like ?2";
    final long notifications = Notification.count(notified,
        NotificationSubject.PERSON_HAS_CHANGED_OFFICE, "%" + person.getSurname() + "%");

    personOfficeManager.applyStartedTransfers();
    assertEquals(notifications, Notification.count(notified,
        NotificationSubject.PERSON_HAS_CHANGED_OFFICE, "%" + person.getSurname() + "%"));
  }

  /**
   * I ruoli su un'altra sede, anche di dipendente, non fanno pensare a un trasferimento in
   * sospeso.
   */
  @Test
  public void rolesOnOtherOfficesAreKept() {
    transfer(destination, LocalDate.now().minusDays(10));
    final UsersRolesOffices employee = role(source, Role.EMPLOYEE);
    final UsersRolesOffices admin = role(source, Role.PERSONNEL_ADMIN);
    JPA.em().flush();

    personOfficeManager.applyStartedTransfers();
    JPA.em().flush();

    assertNotNull(UsersRolesOffices.findById(employee.id));
    assertNotNull(UsersRolesOffices.findById(admin.id));
  }

  /**
   * Un trasferimento futuro è da applicare; se è anticipato ad oggi è applicato subito.
   */
  @Test
  public void futureTransferMovedToTodayIsApplied() {
    final UsersRolesOffices admin = role(source, Role.PERSONNEL_ADMIN);
    final PersonOffice future =
        transfer(destination, LocalDate.now().plusDays(20)).getPersonOffice();
    assertFalse(future.isApplied());
    JPA.em().flush();
    final PersonOffice first = person.getPersonOffices().stream()
        .filter(po -> po.getOffice().equals(source)).findFirst().get();
    final List<String> messages = Lists.newArrayList();
    assertTrue(personOfficeManager.update(first, source, first.getBeginDate(),
        LocalDate.now().minusDays(1), messages).isEmpty());
    assertTrue(personOfficeManager.update(future, destination, LocalDate.now(), null, messages)
        .isEmpty());
    JPA.em().flush();

    assertTrue(future.isApplied());
    assertNull(UsersRolesOffices.findById(admin.id));
  }

  private UsersRolesOffices role(Office office, String roleName) {
    Role role = Role.find("byName", roleName).first();
    if (role == null) {
      role = new Role();
      role.setName(roleName);
      role.save();
    }
    final UsersRolesOffices uro = new UsersRolesOffices();
    uro.setUser(person.getUser());
    uro.setOffice(office);
    uro.setRole(role);
    uro.save();
    person.getUser().getUsersRolesOffices().add(uro);
    return uro;
  }

  /**
   * Se la nuova sede ha già la stessa competenza i valori si sommano in una sola riga.
   */
  @Test
  public void movedCompetenceIsSummedToTheExistingOne() {
    final Competence old = competence(source, 4, "S1", 3);
    final Competence existing = competence(destination, 4, "S1", 2);

    transfer(destination, new LocalDate(2026, 4, 1));
    JPA.em().flush();

    assertEquals(5, existing.getValueApproved());
    assertNull(Competence.findById(old.id));
  }

  /**
   * Lo stesso codice assegnato dalle due sedi è mostrato una volta, con la somma.
   */
  @Test
  public void sameCodeOfTwoOfficesIsSummed() {
    final List<Competence> competences = Lists.newArrayList(
        competence(source, 3, "S1", 3), competence(destination, 3, "S1", 2));

    assertTrue(competenceManager.createMapForCompetences(competences)
        .get(code("S1")).startsWith("5"));
  }

  /**
   * Il limite mensile vale per la persona, non per ogni sede.
   */
  @Test
  public void monthlyLimitCountsBothOffices() {
    final CompetenceCode code = enabledCode();
    transfer(destination, new LocalDate(2026, 3, 16));
    save(new Competence(person, code, 2026, 3), source, 7);
    final Competence other = save(new Competence(person, code, 2026, 3), destination, 0);
    JPA.em().flush();

    assertEquals("", competenceManager.canAddCompetence(other, 3));
    assertFalse(competenceManager.canAddCompetence(other, 4).isEmpty());
  }

  /**
   * L'esportazione di una sede contiene solo le competenze attribuite a quella sede.
   */
  @Test
  public void exportContainsOnlyCompetencesOfTheOffice() throws Exception {
    transfer(destination, new LocalDate(2026, 3, 16));
    final CompetenceCode code = enabledCode();
    save(new Competence(person, code, 2026, 3), source, 31);
    save(new Competence(person, code, 2026, 3), destination, 42);
    JPA.em().flush();

    final String csv = IOUtils.toString(competenceManager.getCompetenceGroupInYearMonth(2026, 3,
        Lists.newArrayList(person), code.getCompetenceCodeGroup(), source), "UTF-8");
    assertTrue(csv, csv.contains(",31"));
    assertFalse(csv, csv.contains(",42"));
  }

  /**
   * Nel mese di un trasferimento l'attestato è validato solo se lo è per tutte le sedi.
   */
  @Test
  public void monthIsValidatedOnlyIfAllOfficesAre() throws Exception {
    transfer(destination, new LocalDate(2026, 3, 16));

    assertFalse(validatedIn(destination).getPersonMonthValidated(person, 2026, 3).get());
    assertFalse(validatedIn(source).getPersonMonthValidated(person, 2026, 3).get());
    assertTrue(validatedIn(source, destination).getPersonMonthValidated(person, 2026, 3).get());
    // gli altri mesi dipendono dalla sola sede del mese
    assertTrue(validatedIn(source).getPersonMonthValidated(person, 2026, 2).get());
    assertTrue(validatedIn(destination).getPersonMonthValidated(person, 2026, 4).get());
  }

  /** Attestati risponde "validato" solo per le sedi indicate. */
  private static CertificationManager validatedIn(Office... offices) {
    return new CertificationManager(null, null, null, new CertificationsComunication() {
      @Override
      public Optional<SeatCertification> getPersonSeatCertification(Person person, Office office,
          int month, int year) {
        final SeatCertification.PersonCertification certification =
            new SeatCertification.PersonCertification();
        certification.validato = Lists.newArrayList(offices).contains(office);
        final SeatCertification seat = new SeatCertification();
        seat.dipendenti.add(certification);
        return Optional.of(seat);
      }
    });
  }

  private PersonOfficeManager.TransferResult transfer(Office office, LocalDate date) {
    JPA.em().flush();
    return personOfficeManager.changeOffice(person, office, date);
  }

  private Competence competence(Office office, int month, String code, int value) {
    return save(new Competence(person, code(code), 2026, month), office, value);
  }

  /** Un nuovo codice mensile, con limite 10, abilitato per la persona. */
  private CompetenceCode enabledCode() {
    final CompetenceCodeGroup group = new CompetenceCodeGroup();
    group.setLabel("Gruppo di test " + person.id);
    group.setLimitType(LimitType.monthly);
    group.setLimitValue(100);
    group.setLimitUnit(LimitUnit.hours);
    group.save();
    final CompetenceCode code = new CompetenceCode();
    code.setCode("Z" + person.id);
    code.setDescription("Codice di test");
    code.setLimitType(LimitType.monthly);
    code.setLimitValue(10);
    code.setLimitUnit(LimitUnit.hours);
    code.setCompetenceCodeGroup(group);
    code.save();
    group.getCompetenceCodes().add(code);
    final PersonCompetenceCodes enabled = new PersonCompetenceCodes();
    enabled.setPerson(person);
    enabled.setCompetenceCode(code);
    enabled.setBeginDate(BEGIN);
    enabled.save();
    person.getPersonCompetenceCodes().add(enabled);
    return code;
  }

  private static Competence save(Competence competence, Office office, int value) {
    competence.setOffice(office);
    competence.setValueApproved(value);
    competence.save();
    return competence;
  }

  private static CompetenceCode code(String code) {
    return competenceCodeDao.getCompetenceCodeByCode(code);
  }

  private static Office rename(Office office, String name) {
    office.setName("Sede " + name + " " + office.id);
    office.setCodeId(name + "-" + office.id);
    office.save();
    return office;
  }
}
