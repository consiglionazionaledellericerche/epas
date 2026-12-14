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

import com.google.common.collect.Sets;
import com.google.inject.Inject;
import common.injection.StaticInject;
import dao.absences.AbsenceComponentDao;
import db.h2support.H2Examples;
import db.h2support.base.H2AbsenceSupport;
import java.util.Set;
import manager.services.absences.AbsenceService;
import manager.services.absences.AbsenceService.InsertReport;
import models.Person;
import models.PersonChildren;
import models.absences.JustifiedType.JustifiedTypeName;
import models.absences.definitions.DefaultAbsenceType;
import models.absences.definitions.DefaultGroup;
import org.joda.time.LocalDate;
import org.junit.Test;
import play.test.UnitTest;

/**
 * Catena dei congedi parentali 23 → 25 → 25A: i periodi dei tre gruppi hanno le stesse date.
 * Con la scelta automatica del codice, se il 23 è esaurito e l'assenza diventa un 25, il report
 * di inserimento deve contenere solo la riga del 25 e non anche quella del 23 fallito (#809).
 */
@StaticInject
public class ParentalLeaveChainReportTest extends UnitTest {

  public static final LocalDate BEGIN_CONTRACT = new LocalDate(2020, 1, 1);
  public static final LocalDate CHILD_BIRTH = new LocalDate(2024, 1, 10);

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static H2AbsenceSupport h2AbsenceSupport;
  @Inject
  private static AbsenceService absenceService;
  @Inject
  private static AbsenceComponentDao absenceComponentDao;

  @Test
  public void reportContainsOnlyTheSuccessfulGroup() {
    absenceService.enumInitializator();
    Person person = h2Examples.activeNormalEmployee(BEGIN_CONTRACT);
    PersonChildren child = new PersonChildren();
    child.setPerson(person);
    child.setName("Figlio");
    child.setSurname("Di " + person.getSurname());
    child.setBornDate(CHILD_BIRTH);
    child.save();

    // 30 giorni di 23: il limite del gruppo è raggiunto
    Set<LocalDate> dates = Sets.newHashSet();
    LocalDate from = new LocalDate(2025, 3, 3);
    for (int i = 0; i < 30; i++) {
      dates.add(from.plusDays(i));
    }
    h2AbsenceSupport.multipleAllDayInstances(person, DefaultAbsenceType.A_23, dates);

    InsertReport report = absenceService.insert(person,
        absenceComponentDao.groupAbsenceTypeByName(DefaultGroup.G_23.name()).get(),
        new LocalDate(2025, 6, 3), null, null,
        absenceComponentDao.getOrBuildJustifiedType(JustifiedTypeName.all_day),
        null, null, false, null);

    assertEquals(report.toString(), 1, report.absencesToPersist.size());
    assertEquals(report.toString(), "25",
        report.absencesToPersist.get(0).getAbsenceType().getCode());
    assertEquals(report.toString(), 0, report.howManyError());
    assertEquals(report.toString(), 1, report.howManySuccess());
  }
}
