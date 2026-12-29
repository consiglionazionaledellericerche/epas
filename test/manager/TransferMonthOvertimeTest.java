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
import common.injection.StaticInject;
import dao.CompetenceCodeDao;
import dao.wrapper.IWrapperFactory;
import db.h2support.H2Examples;
import javax.inject.Inject;
import models.Competence;
import models.Contract;
import models.ContractMonthRecap;
import models.Office;
import models.Person;
import org.joda.time.LocalDate;
import org.joda.time.YearMonth;
import org.junit.Test;
import play.db.jpa.JPA;
import play.test.UnitTest;

/**
 * Nel mese di un trasferimento gli straordinari approvati dalle due sedi vengono tolti entrambi
 * dal residuo del contratto.
 */
@StaticInject
public class TransferMonthOvertimeTest extends UnitTest {

  private static final YearMonth MARCH = new YearMonth(2026, 3);

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static ConsistencyManager consistencyManager;
  @Inject
  private static IWrapperFactory wrapperFactory;
  @Inject
  private static CompetenceCodeDao competenceCodeDao;

  @Test
  public void overtimeOfBothOfficesIsSummed() {
    final LocalDate begin = new LocalDate(2026, 1, 1);
    final Person person = h2Examples.normalEmployee(begin, Optional.absent());
    final Office source = person.getOffice();
    final Office destination = h2Examples.normalEmployee(begin, Optional.absent()).getOffice();
    overtime(person, source, "S1", 3);
    overtime(person, destination, "S1", 2);
    overtime(person, source, "S2", 1);
    overtime(person, destination, "S2", 4);
    overtime(person, source, "S3", 6);
    overtime(person, destination, "S3", 1);

    consistencyManager.updatePersonRecaps(person.id, begin);
    assertOvertime(recap(person));

    // un nuovo calcolo non accumula i valori di quello precedente
    consistencyManager.updatePersonRecaps(person.id, begin);
    assertOvertime(recap(person));
  }

  private void assertOvertime(ContractMonthRecap recap) {
    assertEquals(300, recap.getStraordinariMinutiS1Print());
    assertEquals(300, recap.getStraordinariMinutiS2Print());
    assertEquals(420, recap.getStraordinariMinutiS3Print());
    assertEquals(1020, recap.getStraordinarioMinuti());
  }

  private ContractMonthRecap recap(Person person) {
    final Contract contract = person.getContracts().get(0);
    contract.refresh();
    return wrapperFactory.create(contract).getContractMonthRecap(MARCH).get();
  }

  private void overtime(Person person, Office office, String code, int hours) {
    final Competence competence = new Competence(person,
        competenceCodeDao.getCompetenceCodeByCode(code), 2026, 3, hours, "test");
    competence.setOffice(office);
    competence.save();
    JPA.em().flush();
  }
}
