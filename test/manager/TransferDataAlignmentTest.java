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
import models.Office;
import models.Person;
import models.PersonCompetenceCodes;
import models.PersonOffice;
import models.enumerate.LimitType;
import models.enumerate.LimitUnit;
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
