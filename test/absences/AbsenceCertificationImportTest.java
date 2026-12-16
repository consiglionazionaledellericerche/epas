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
import manager.services.absences.AbsenceCertificationService;
import manager.services.absences.AbsenceService;
import models.Person;
import models.absences.Absence;
import models.absences.AbsenceType;
import models.absences.definitions.DefaultAbsenceType;
import models.enumerate.MealTicketBehaviour;
import org.joda.time.LocalDate;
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
   * Il codice identico ha la precedenza sul codice attestati.
   */
  @Test
  public void sameCodeWins() {
    assertEquals(DefaultAbsenceType.A_39LA.getCode(),
        absenceCertificationService.absenceTypeForCertificationCode("39LA").get().getCode());
  }

  /**
   * Un codice attestati che corrisponde a più codici ePAS validi non viene importato.
   */
  @Test
  public void ambiguousCertificationCodeIsNotImported() {
    absenceType("ZZTEST1", "ZZ-TEST");
    absenceType("ZZTEST2", "ZZ-TEST");

    assertFalse(absenceCertificationService.absenceTypeForCertificationCode("ZZ-TEST")
        .isPresent());
  }

  private Person person() {
    return h2Examples.activeNormalEmployee(new LocalDate(year - 1, 1, 1));
  }

  private void absenceType(String code, String certificationCode) {
    AbsenceType absenceType = new AbsenceType();
    absenceType.setCode(code);
    absenceType.setCertificateCode(certificationCode);
    absenceType.setDescription(code);
    absenceType.setMealTicketBehaviour(MealTicketBehaviour.notAllowMealTicket);
    absenceType.save();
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
