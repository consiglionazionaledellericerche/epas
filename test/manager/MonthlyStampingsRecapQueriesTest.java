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
import dao.AbsenceDao;
import db.h2support.H2Examples;
import db.h2support.base.H2AbsenceSupport;
import helpers.jpa.QueryStatsListener;
import manager.recaps.personstamping.PersonStampingDayRecap;
import manager.recaps.personstamping.PersonStampingDayRecapFactory;
import manager.recaps.personstamping.PersonStampingRecap;
import manager.recaps.personstamping.PersonStampingRecapFactory;
import manager.services.absences.AbsenceService;
import models.Contract;
import models.ContractMonthRecap;
import models.Person;
import models.PersonDay;
import models.Stamping;
import models.Stamping.WayType;
import models.absences.Absence;
import models.absences.JustifiedType.JustifiedTypeName;
import models.absences.definitions.DefaultAbsenceType;
import org.hibernate.Session;
import org.joda.time.LocalDate;
import org.junit.Before;
import org.junit.Test;
import play.db.jpa.JPA;
import play.test.UnitTest;

/**
 * Le query del cartellino mensile non crescono con il numero di assenze da recuperare (#714).
 */
@StaticInject
public class MonthlyStampingsRecapQueriesTest extends UnitTest {

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static H2AbsenceSupport h2AbsenceSupport;
  @Inject
  private static AbsenceService absenceService;
  @Inject
  private static PersonStampingRecapFactory recapFactory;
  @Inject
  private static PersonStampingDayRecapFactory dayRecapFactory;
  @Inject
  private static PersonDayManager personDayManager;
  @Inject
  private static AbsenceDao absenceDao;

  @Before
  public void codes() {
    absenceService.enumInitializator();
    JPA.em().flush();
    JPA.em().clear();
  }

  /**
   * Dipendente dal 2020 con tante assenze 91CE da recuperare, una al mese dal 2024.
   */
  private Long employeeWithAbsencesToRecover(int absences) {
    Person person = h2Examples.normalEmployee(new LocalDate(2020, 1, 1), Optional.absent());
    LocalDate day = new LocalDate(2024, 1, 10);
    for (int i = 0; i < absences; i++) {
      Absence absence = h2AbsenceSupport.absence(DefaultAbsenceType.A_91CE, day,
          Optional.of(JustifiedTypeName.recover_time), 0, person);
      absence.setTimeToRecover(120);
      absence.setExpireRecoverDate(day.plusMonths(6));
      absence.save();
      day = day.plusMonths(1);
    }
    JPA.em().flush();
    JPA.em().clear();
    return person.id;
  }

  /**
   * Statement eseguiti per costruire il cartellino del mese corrente, a contesto pulito.
   */
  private int recapStatements(Long personId, int expectedToRecover) {
    Person person = Person.findById(personId);
    QueryStatsListener stats = new QueryStatsListener();
    JPA.em().unwrap(Session.class).addEventListeners(stats);
    LocalDate today = LocalDate.now();
    PersonStampingRecap recap = recapFactory.create(person, today.getYear(),
        today.getMonthOfYear(), true);
    assertEquals(expectedToRecover, recap.absencesToRecoverList.size());
    final int prepared = stats.getPrepared();
    JPA.em().flush();
    JPA.em().clear();
    return prepared;
  }

  @Test
  public void absencesToRecoverDoNotAddQueries() {
    final int few = recapStatements(employeeWithAbsencesToRecover(2), 2);
    final int many = recapStatements(employeeWithAbsencesToRecover(12), 12);

    assertEquals("statement con 2 assenze: " + few + ", con 12: " + many, few, many);
  }

  /**
   * Il riepilogo del contratto nel mese è quello del mese, sia letto con la query mirata sia
   * preso dai riepiloghi già caricati del contratto.
   */
  @Test
  public void contractMonthRecapOfTheMonth() {
    Person person = h2Examples.normalEmployee(new LocalDate(2020, 1, 1), Optional.absent());
    Contract contract = person.getContracts().get(0);
    final LocalDate today = LocalDate.now();
    for (int i = 0; i < 3; i++) {
      LocalDate month = today.minusMonths(i);
      ContractMonthRecap cmr = new ContractMonthRecap();
      cmr.setContract(contract);
      cmr.setYear(month.getYear());
      cmr.setMonth(month.getMonthOfYear());
      cmr.setBuoniPastoDalMesePrecedente(10 + i);
      cmr.save();
    }
    JPA.em().flush();
    JPA.em().clear();

    // riepiloghi non caricati: query mirata
    person = Person.findById(person.id);
    PersonStampingRecap recap = recapFactory.create(person, today.getYear(),
        today.getMonthOfYear(), false);
    assertEquals(1, recap.contractMonths.size());
    assertEquals(10, recap.contractMonths.get(0).getValue().getBuoniPastoDalMesePrecedente());

    // riepiloghi già caricati
    person.getContracts().get(0).getContractMonthRecaps().size();
    LocalDate previousMonth = today.minusMonths(1);
    recap = recapFactory.create(person, previousMonth.getYear(),
        previousMonth.getMonthOfYear(), false);
    assertEquals(1, recap.contractMonths.size());
    assertEquals(11, recap.contractMonths.get(0).getValue().getBuoniPastoDalMesePrecedente());
  }

  /**
   * Il progressivo di oggi calcolato con il giorno precedente già noto è uguale a quello
   * calcolato rileggendo i giorni del mese.
   */
  @Test
  public void todayProgressiveWithKnownPreviousDay() {
    final LocalDate today = LocalDate.now();
    if (today.getDayOfMonth() == 1) {
      // il primo del mese non c'è un giorno precedente per il progressivo
      return;
    }
    Person person = h2Examples.normalEmployee(new LocalDate(2020, 1, 1), Optional.absent());
    PersonDay yesterday = personDayManager.getOrCreateAndPersistPersonDay(person,
        today.minusDays(1));
    yesterday.setProgressive(95);
    yesterday.save();
    PersonDay pd = personDayManager.getOrCreateAndPersistPersonDay(person, today);
    Stamping in = new Stamping(pd, today.toDateTimeAtStartOfDay().plusHours(8)
        .toLocalDateTime());
    in.setWay(WayType.in);
    in.save();
    pd.getStampings().add(in);
    JPA.em().flush();
    JPA.em().clear();

    pd = PersonDay.findById(pd.id);
    yesterday = PersonDay.findById(yesterday.id);
    PersonStampingDayRecap known = dayRecapFactory.create(pd, 2, true,
        Optional.of(pd.getPerson().getContracts()), yesterday);
    final int knownProgressive = known.personDay.getProgressive();
    final int knownDifference = known.personDay.getDifference();
    JPA.em().clear();

    pd = PersonDay.findById(pd.id);
    PersonStampingDayRecap read = dayRecapFactory.create(pd, 2, true,
        Optional.of(pd.getPerson().getContracts()));

    assertEquals(read.personDay.getDifference().intValue(), knownDifference);
    assertEquals(read.personDay.getProgressive().intValue(), knownProgressive);
    assertEquals(95 + knownDifference, knownProgressive);
  }

  /**
   * Senza tipo di giustificazione le assenze non vengono filtrate per tipo, come prima.
   */
  @Test
  public void absencesToRecoverWithoutJustifiedType() {
    Person person = Person.findById(employeeWithAbsencesToRecover(2));
    h2AbsenceSupport.absence(DefaultAbsenceType.A_31, new LocalDate(2024, 5, 6),
        Optional.absent(), 0, person);
    final LocalDate from = new LocalDate(2024, 1, 1);
    final LocalDate to = new LocalDate(2024, 12, 31);

    assertEquals(2, absenceDao.absencesWithTimeVariations(person, from, to,
        JustifiedTypeName.recover_time).size());
    assertEquals(3, absenceDao.absencesWithTimeVariations(person, from, to, null).size());
  }
}
