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
import com.google.common.collect.ImmutableMap;
import common.injection.StaticInject;
import db.h2support.H2Examples;
import db.h2support.base.H2WorkingTimeTypeSupport;
import db.h2support.base.WorkingTimeTypeDefinitions.WorkingDefinition;
import java.util.List;
import java.util.stream.Collectors;
import javax.inject.Inject;
import manager.ContractManager;
import manager.services.absences.AbsenceService;
import models.Contract;
import models.ContractWorkingTimeType;
import models.MealTicket;
import models.Person;
import models.Role;
import models.User;
import models.enumerate.AccountRole;
import models.enumerate.BlockType;
import models.enumerate.ContractType;
import org.joda.time.LocalDate;
import org.junit.Before;
import org.junit.Test;
import play.db.jpa.JPA;
import play.mvc.Http.Response;
import play.mvc.Router;
import play.test.FunctionalTest;

/**
 * Fusione di un contratto col precedente (Contracts.mergeContract).
 */
@StaticInject
public class ContractsMergeTest extends FunctionalTest {

  private static final ContractType CONTRACT_TYPE = ContractType.structured_public_administration;

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static H2WorkingTimeTypeSupport h2WorkingTimeTypeSupport;
  @Inject
  private static ContractManager contractManager;
  @Inject
  private static AbsenceService absenceService;

  private Contract first;
  private Contract second;
  private Contract third;

  /**
   * Tre contratti consecutivi, ciascuno collegato al precedente: il secondo ha dei buoni pasto.
   */
  @Before
  public void contracts() {
    absenceService.enumInitializator();
    LocalDate begin = LocalDate.now().minusYears(2).withDayOfMonth(1);
    Person person = h2Examples.normalEmployee(begin, Optional.of(begin.plusMonths(6).minusDays(1)));
    first = person.getContracts().get(0);
    first.setContractType(CONTRACT_TYPE);
    first.save();
    second = contract(person, begin.plusMonths(6), begin.plusMonths(12).minusDays(1), first);
    third = contract(person, begin.plusMonths(12), null, second);
    mealTicket(second, 1);
    mealTicket(second, 2);
    // la fusione dei contratti non ha regole per i ruoli di sede: è riservata agli sviluppatori
    User user = h2Examples.userWithOfficeRole(person.getOffice(), Role.REGISTRY_MANAGER);
    user.getRoles().add(AccountRole.DEVELOPER);
    user.save();
    String username = user.getUsername();
    commit();
    POST("/login?username=" + username + "&password=" + H2Examples.DEFAULT_PASSWORD);
  }

  /**
   * Fusione di un contratto che non è l'ultimo: il contratto successivo, che lo aveva come
   * precedente, viene collegato al contratto che rimane (prima: constraint violation su
   * contracts_previous_contract_id_fkey).
   */
  @Test
  public void mergeOfMiddleContractRelinksNextContract() {
    assertStatus(302, merge(second, first));

    JPA.em().clear();
    assertNull(Contract.findById(second.id));
    Contract merged = Contract.findById(first.id);
    assertEquals(second.getEndDate(), merged.getEndDate());
    Contract next = Contract.findById(third.id);
    assertEquals(first.id, next.getPreviousContract().id);
  }

  /**
   * I buoni pasto del contratto fuso passano al contratto che rimane, invece di essere
   * cancellati insieme al contratto.
   */
  @Test
  public void mergeKeepsMealTickets() {
    assertStatus(302, merge(second, first));

    JPA.em().clear();
    List<MealTicket> mealTickets = MealTicket.find("contract.id = ?1", first.id).fetch();
    assertEquals(2, mealTickets.size());
  }

  /**
   * Gli orari di lavoro del contratto fuso passano al contratto che rimane, invece di essere
   * cancellati a cascata insieme al contratto.
   */
  @Test
  public void mergeKeepsWorkingTimeTypes() {
    List<ContractWorkingTimeType> moved =
        ContractWorkingTimeType.find("contract.id = ?1", third.id).fetch();
    List<Long> movedIds = moved.stream().map(cwtt -> cwtt.id).collect(Collectors.toList());
    assertFalse(movedIds.isEmpty());

    assertStatus(302, merge(third, second));

    JPA.em().clear();
    for (Long id : movedIds) {
      ContractWorkingTimeType cwtt = ContractWorkingTimeType.findById(id);
      assertNotNull("orario di lavoro del contratto fuso cancellato", cwtt);
      assertEquals(second.id, cwtt.getContract().id);
    }
    assertNull(Contract.<Contract>findById(second.id).getEndDate());
  }

  /**
   * Contratti non contigui: i giorni tra i due contratti, che entrano nel contratto prorogato,
   * restano coperti dall'ultimo orario di lavoro del contratto precedente.
   */
  @Test
  public void mergeWithGapLeavesNoDayWithoutWorkingTimeType() {
    LocalDate begin = LocalDate.now().minusYears(2).withDayOfMonth(1);
    Person person = h2Examples.normalEmployee(begin, Optional.of(begin.plusMonths(6).minusDays(1)));
    Contract before = person.getContracts().get(0);
    before.setContractType(CONTRACT_TYPE);
    before.save();
    Contract after = contract(person, begin.plusMonths(8), null, null);
    commit();

    assertStatus(302, merge(after, before));

    JPA.em().clear();
    List<ContractWorkingTimeType> cwtts = assertContiguousWorkingTimeTypes(before, begin);
    assertNull(cwtts.get(cwtts.size() - 1).getEndDate());
  }

  /**
   * Dati anomali: l'ultimo orario di lavoro del contratto precedente è senza fine. Dopo la
   * fusione non si sovrappone agli orari del contratto fuso.
   */
  @Test
  public void mergeWithOpenLastWorkingTimeTypeDoesNotOverlap() {
    for (ContractWorkingTimeType cwtt : first.getContractWorkingTimeType()) {
      cwtt.setEndDate(null);
      cwtt.save();
    }
    commit();

    assertStatus(302, merge(second, first));

    JPA.em().clear();
    assertContiguousWorkingTimeTypes(first, first.getBeginDate());
  }

  /**
   * Dati anomali: l'ultimo orario di lavoro del contratto precedente inizia dopo l'inizio del
   * contratto fuso. Non viene modificato e non finisce prima di iniziare.
   */
  @Test
  public void mergeWithLastWorkingTimeTypeAfterMergedBeginKeepsValidDates() {
    ContractWorkingTimeType existing = first.getContractWorkingTimeType().iterator().next();
    ContractWorkingTimeType late = new ContractWorkingTimeType();
    late.setContract(first);
    late.setWorkingTimeType(existing.getWorkingTimeType());
    late.setBeginDate(second.getBeginDate().plusDays(4));
    late.save();
    // il contratto fuso ha un secondo orario che inizia dopo quello anomalo: dopo la fusione
    // l'orario anomalo non è l'ultimo e la proroga del contratto non ne corregge la fine
    ContractWorkingTimeType secondCwtt = second.getContractWorkingTimeType().iterator().next();
    secondCwtt.setEndDate(second.getBeginDate().plusDays(9));
    secondCwtt.save();
    ContractWorkingTimeType secondLater = new ContractWorkingTimeType();
    secondLater.setContract(second);
    secondLater.setWorkingTimeType(secondCwtt.getWorkingTimeType());
    secondLater.setBeginDate(second.getBeginDate().plusDays(10));
    secondLater.setEndDate(second.getEndDate());
    secondLater.save();
    commit();

    assertStatus(302, merge(second, first));

    JPA.em().clear();
    ContractWorkingTimeType reloaded = ContractWorkingTimeType.findById(late.id);
    assertNotNull(reloaded);
    assertFalse("orario di lavoro che finisce prima di iniziare", reloaded.getEndDate() != null
        && reloaded.getEndDate().isBefore(reloaded.getBeginDate()));
  }

  /**
   * Gli orari di lavoro del contratto partono da begin e non hanno buchi né sovrapposizioni.
   *
   * @return gli orari di lavoro del contratto ordinati per data inizio
   */
  private List<ContractWorkingTimeType> assertContiguousWorkingTimeTypes(
      Contract contract, LocalDate begin) {
    List<ContractWorkingTimeType> cwtts =
        ContractWorkingTimeType.find("contract.id = ?1 order by beginDate", contract.id).fetch();
    assertEquals(begin, cwtts.get(0).getBeginDate());
    for (int i = 1; i < cwtts.size(); i++) {
      assertEquals("buchi o sovrapposizioni tra gli orari di lavoro",
          cwtts.get(i).getBeginDate().minusDays(1), cwtts.get(i - 1).getEndDate());
    }
    return cwtts;
  }

  /**
   * Il contratto precedente arriva dal form: se non è il precedente del contratto da fondere la
   * fusione viene rifiutata.
   */
  @Test
  public void mergeWithWrongPreviousContractIsRejected() {
    assertStatus(400, merge(third, first));

    JPA.em().clear();
    assertNotNull(Contract.findById(third.id));
    assertEquals(second.getEndDate(), Contract.<Contract>findById(second.id).getEndDate());
  }

  private Response merge(Contract contract, Contract previous) {
    return POST(Router.reverse("Contracts.mergeContract").url,
        ImmutableMap.of("contract.id", contract.id.toString(),
            "previousContract.id", previous.id.toString(),
            "attestatiSync", "false"));
  }

  private Contract contract(Person person, LocalDate begin, LocalDate end, Contract previous) {
    Contract contract = new Contract();
    contract.setPerson(person);
    contract.setBeginDate(begin);
    contract.setEndDate(end);
    contract.setContractType(CONTRACT_TYPE);
    contractManager.properContractCreate(contract, Optional.of(
        h2WorkingTimeTypeSupport.getWorkingTimeType(WorkingDefinition.Normal)), false);
    contract.setPreviousContract(previous);
    contract.save();
    person.refresh();
    return contract;
  }

  private void mealTicket(Contract contract, int number) {
    String block = "merge" + contract.id;
    MealTicket mealTicket = new MealTicket();
    mealTicket.setContract(contract);
    mealTicket.setBlock(block);
    mealTicket.setNumber(number);
    mealTicket.setCode(block + number);
    mealTicket.setBlockType(BlockType.papery);
    mealTicket.setDate(contract.getBeginDate());
    mealTicket.setExpireDate(contract.getBeginDate().plusYears(1));
    mealTicket.setOffice(contract.getPerson().getOffice());
    mealTicket.setAdmin(contract.getPerson());
    mealTicket.save();
  }

  /**
   * Rende visibili i dati preparati alle richieste HTTP, eseguite in un'altra transazione.
   */
  private void commit() {
    JPA.em().getTransaction().commit();
    JPA.em().getTransaction().begin();
  }
}
