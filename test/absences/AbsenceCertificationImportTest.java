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

package absences;

import com.google.common.collect.ImmutableMap;
import com.google.inject.Inject;
import common.injection.StaticInject;
import db.h2support.H2Examples;
import java.util.List;
import manager.attestati.dto.internal.CruscottoDipendente;
import manager.attestati.dto.internal.CruscottoDipendente.SituazioneDipendenteAssenze;
import manager.attestati.dto.internal.CruscottoDipendente.SituazioneDipendenteAssenze.SituazioneCodiceAssenza;
import manager.attestati.dto.internal.CruscottoDipendente.SituazioneParametriControllo;
import manager.attestati.dto.internal.PeriodoDipendente.PeriodoDipendenteDettagli;
import manager.PersonDayManager;
import manager.services.absences.AbsenceCertificationService;
import manager.services.absences.AbsenceService;
import models.Person;
import models.PersonDay;
import models.Stamping;
import models.Stamping.WayType;
import models.absences.Absence;
import models.absences.AbsenceType;
import models.absences.definitions.DefaultAbsenceType;
import models.enumerate.MealTicketBehaviour;
import org.joda.time.LocalDate;
import org.joda.time.LocalTime;
import org.junit.Before;
import org.junit.Test;
import play.cache.Cache;
import play.test.UnitTest;

/**
 * Import delle assenze da Attestati (AbsenceCertificationService.absencesToPersist): il cruscotto
 * di Attestati viene messo nella cache da cui il servizio lo legge.
 */
@StaticInject
public class AbsenceCertificationImportTest extends UnitTest {

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static AbsenceService absenceService;
  @Inject
  private static AbsenceCertificationService absenceCertificationService;
  @Inject
  private static PersonDayManager personDayManager;

  private final int year = LocalDate.now().getYear();

  @Before
  public void initAbsenceTypes() {
    absenceService.enumInitializator();
  }

  /**
   * Il lavoro agile L-AGILE di Attestati viene importato come LAGILEBP.
   */
  @Test
  public void agileWorkIsImportedAsLagilebp() {
    LocalDate date = new LocalDate(year, 3, 10);
    Person person = person();
    cruscotto(person, "L-AGILE", date);

    List<Absence> absences = absenceCertificationService.absencesToPersist(person, year);

    assertEquals(1, absences.size());
    assertEquals(DefaultAbsenceType.A_LAGILEBP.getCode(),
        absences.get(0).getAbsenceType().getCode());
    assertEquals(date, absences.get(0).getAbsenceDate());
  }

  /**
   * Un codice di Attestati senza un codice ePAS identico viene importato col codice ePAS che ha
   * quel codice attestati (245 → 245PROV).
   */
  @Test
  public void codeIsImportedByCertificationCode() {
    LocalDate date = new LocalDate(year, 3, 11);
    Person person = person();
    cruscotto(person, DefaultAbsenceType.A_245PROV.certificationCode, date);

    List<Absence> absences = absenceCertificationService.absencesToPersist(person, year);

    assertEquals(1, absences.size());
    assertEquals(DefaultAbsenceType.A_245PROV.getCode(),
        absences.get(0).getAbsenceType().getCode());
  }

  /**
   * I completamenti della Legge 104 vengono importati come codice in ore e minuti, con le ore del
   * completamento, per tutti i gruppi.
   */
  @Test
  public void hourly104ComplationsAreImportedAsHoursAndMinutes() {
    assertImportedAsHours("18H6", DefaultAbsenceType.A_18M, 360);
    assertImportedAsHours("182H6", DefaultAbsenceType.A_182M, 360);
    assertImportedAsHours("183H6", DefaultAbsenceType.A_183M, 360);
    assertImportedAsHours("184H6", DefaultAbsenceType.A_184M, 360);
    assertImportedAsHours("19H6", DefaultAbsenceType.A_19M, 360);
    assertImportedAsHours("183H1", DefaultAbsenceType.A_183M, 60);
    assertImportedAsHours("184H9", DefaultAbsenceType.A_184M, 540);
  }

  private void assertImportedAsHours(String code, DefaultAbsenceType expected, int minutes) {
    Person person = person();
    cruscotto(person, code, new LocalDate(year, 3, 10));

    List<Absence> absences = absenceCertificationService.absencesToPersist(person, year);

    assertEquals(code, 1, absences.size());
    assertEquals(code, expected.getCode(), absences.get(0).getAbsenceType().getCode());
    assertEquals(code, Integer.valueOf(minutes), absences.get(0).getJustifiedMinutes());
  }

  /**
   * Il lavoro agile non viene importato in un giorno in cui in ePAS ci sono già timbrature:
   * assegnando l'intera giornata le annullerebbe.
   */
  @Test
  public void agileWorkIsNotImportedOnDayWithStampings() {
    LocalDate date = new LocalDate(year, 3, 12);
    Person person = person();
    PersonDay personDay = personDayManager.getOrCreateAndPersistPersonDay(person, date);
    Stamping stamping = new Stamping(personDay, date.toLocalDateTime(new LocalTime(9, 0)));
    stamping.setWay(WayType.in);
    stamping.save();
    cruscotto(person, "L-AGILE", date);

    assertTrue(absenceCertificationService.absencesToPersist(person, year).isEmpty());
  }

  /**
   * Il codice identico ha la precedenza sul codice attestati.
   */
  @Test
  public void sameCodeWins() {
    assertEquals(DefaultAbsenceType.A_92.getCode(), absenceCertificationService
        .absenceTypeForCertificationCode("92", LocalDate.now()).get().getCode());
  }

  /**
   * 39LA si importa come 39LABP da quando questo è valido (2 luglio 2026), prima come 39LA.
   */
  @Test
  public void thirtyNineLaIsImportedWithMealTicketWhenValid() {
    assertEquals(DefaultAbsenceType.A_39LA.getCode(), absenceCertificationService
        .absenceTypeForCertificationCode("39LA", new LocalDate(2026, 7, 1)).get().getCode());
    assertEquals(DefaultAbsenceType.A_39LABP.getCode(), absenceCertificationService
        .absenceTypeForCertificationCode("39LA", new LocalDate(2026, 7, 2)).get().getCode());
  }

  /**
   * Per codice attestati si usa solo un tipo valido alla data dell'assenza: 245PROV è valido dal
   * 2024.
   */
  @Test
  public void certificationCodeRespectsValidityAtDate() {
    String code = DefaultAbsenceType.A_245PROV.certificationCode;
    assertFalse(absenceCertificationService
        .absenceTypeForCertificationCode(code, new LocalDate(2023, 6, 1)).isPresent());
    assertEquals(DefaultAbsenceType.A_245PROV.getCode(), absenceCertificationService
        .absenceTypeForCertificationCode(code, new LocalDate(2024, 6, 3)).get().getCode());
  }

  /**
   * Un codice attestati che corrisponde a più codici ePAS validi non viene importato.
   */
  @Test
  public void ambiguousCertificationCodeIsNotImported() {
    absenceType("ZZTEST1", "ZZ-TEST");
    absenceType("ZZTEST2", "ZZ-TEST");

    assertFalse(absenceCertificationService
        .absenceTypeForCertificationCode("ZZ-TEST", LocalDate.now()).isPresent());
  }

  /**
   * Un codice scaduto alla data senza un sostituto valido si importa come prima con il tipo con
   * lo stesso codice.
   */
  @Test
  public void expiredCodeWithoutSubstituteIsStillImported() {
    AbsenceType expired = absenceType("ZZOLD", "ZZOLD");
    expired.setValidTo(new LocalDate(2020, 12, 31));
    expired.save();

    assertEquals("ZZOLD", absenceCertificationService
        .absenceTypeForCertificationCode("ZZOLD", new LocalDate(2021, 3, 1)).get().getCode());
  }

  private Person person() {
    return h2Examples.activeNormalEmployee(new LocalDate(year - 1, 1, 1));
  }

  private AbsenceType absenceType(String code, String certificationCode) {
    AbsenceType absenceType = new AbsenceType();
    absenceType.setCode(code);
    absenceType.setCertificateCode(certificationCode);
    absenceType.setDescription(code);
    absenceType.setMealTicketBehaviour(MealTicketBehaviour.notAllowMealTicket);
    absenceType.save();
    return absenceType;
  }

  /**
   * Cruscotto di Attestati con una sola assenza (codice e data) nell'anno, e anno precedente vuoto.
   */
  private void cruscotto(Person person, String code, LocalDate date) {
    SituazioneCodiceAssenza codice = new SituazioneCodiceAssenza();
    codice.codice = code;
    SituazioneDipendenteAssenze sda = new SituazioneDipendenteAssenze();
    sda.anno = year;
    sda.codice = codice;
    sda.giorniConsolidatiMap = ImmutableMap.of(
        date.toDateTimeAtStartOfDay().toString("yyyy-MM-dd'T'HH:mm:ss.SSSZ"), 1);

    CruscottoDipendente current = emptyCruscotto(person, year);
    current.situazioneDipendenteAssenze = new SituazioneDipendenteAssenze[] {sda};
    Cache.set("cruscotto-" + "-" + person.id + "-" + year, current);
    Cache.set("cruscotto-" + "-" + person.id + "-" + (year - 1), emptyCruscotto(person, year - 1));
  }

  private CruscottoDipendente emptyCruscotto(Person person, int year) {
    PeriodoDipendenteDettagli dipendente = new PeriodoDipendenteDettagli();
    dipendente.dataAssunzione = new LocalDate(year - 1, 1, 1).toDate().getTime();
    CruscottoDipendente cruscotto = new CruscottoDipendente();
    cruscotto.annoSituazione = year;
    cruscotto.dipendente = dipendente;
    cruscotto.situazioneDipendenteAssenze = new SituazioneDipendenteAssenze[0];
    cruscotto.situazioneParametriControllo = new SituazioneParametriControllo[0];
    return cruscotto;
  }
}
