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
import dao.absences.AbsenceComponentDao;
import dao.wrapper.IWrapperFactory;
import db.h2support.H2Examples;
import manager.services.absences.AbsenceService;
import models.Contract;
import models.ContractMonthRecap;
import models.Person;
import models.PersonDay;
import models.TimeVariation;
import models.WorkingTimeType;
import models.absences.Absence;
import models.absences.JustifiedType.JustifiedTypeName;
import org.joda.time.LocalDate;
import org.joda.time.YearMonth;
import org.junit.Test;
import play.db.jpa.JPA;
import play.test.UnitTest;

/**
 * Ore recuperate per i riposi compensativi per chiusura ente (91CE) nei riepiloghi mensili
 * ricostruiti da un ricalcolo (#828).
 */
@StaticInject
public class ClosureCompensatoryRestRecapTest extends UnitTest {

  private static final int RECOVERED_MINUTES = 60;

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static AbsenceService absenceService;
  @Inject
  private static AbsenceComponentDao absenceComponentDao;
  @Inject
  private static PersonDayManager personDayManager;
  @Inject
  private static ContractManager contractManager;
  @Inject
  private static PeriodManager periodManager;
  @Inject
  private static IWrapperFactory wrapperFactory;

  private static LocalDate currentMonthBegin() {
    return LocalDate.now().dayOfMonth().withMinimumValue();
  }

  /**
   * Un ricalcolo che parte da un mese passato ricostruisce i riepiloghi fino al mese corrente:
   * anche quelli successivi al primo considerano le ore recuperate.
   */
  @Test
  public void recomputationFromPastMonthKeepsLaterMonthsRecovery() {
    absenceService.enumInitializator();
    Person person = h2Examples.activeNormalEmployee(currentMonthBegin().minusMonths(3));
    Contract contract = person.getContracts().get(0);
    recoveredClosure(person, currentMonthBegin().minusMonths(3).plusDays(14), LocalDate.now());

    contractManager.recomputeContract(contract,
        Optional.of(currentMonthBegin().minusMonths(2)), false, false);

    assertEquals(RECOVERED_MINUTES, recovered(contract, new YearMonth(LocalDate.now())));
  }

  /**
   * Con due contratti nello stesso mese le ore recuperate vanno solo al contratto in vigore nel
   * giorno della variazione.
   */
  @Test
  public void recoveryChargedOnlyToContractCoveringItsDate() {
    LocalDate previousMonthBegin = currentMonthBegin().minusMonths(1);
    Contract first = twoContractsSplitAt(previousMonthBegin.plusDays(15));
    Contract second = first.getPerson().getContracts().stream()
        .filter(c -> !c.id.equals(first.id)).findFirst().get();
    recoveredClosure(first.getPerson(), currentMonthBegin().minusMonths(3).plusDays(14),
        previousMonthBegin.plusDays(19));

    contractManager.recomputeContract(first, Optional.of(previousMonthBegin), false, false);

    YearMonth previousMonth = new YearMonth(previousMonthBegin);
    assertEquals(0, recovered(first, previousMonth));
    assertEquals(RECOVERED_MINUTES, recovered(second, previousMonth));
  }

  /**
   * Se il contratto in vigore nel giorno del recupero non ha il riepilogo di quel mese (per
   * esempio perché inizializzato dal mese successivo) il recupero va al contratto precedente.
   */
  @Test
  public void recoveryChargedToPreviousContractWhenCurrentHasNoRecap() {
    LocalDate previousMonthBegin = currentMonthBegin().minusMonths(1);
    Contract first = twoContractsSplitAt(previousMonthBegin.plusDays(15));
    Contract second = first.getPerson().getContracts().stream()
        .filter(c -> !c.id.equals(first.id)).findFirst().get();
    second.setSourceDateResidual(currentMonthBegin());
    second.setSourceRemainingMinutesLastYear(0);
    second.setSourceRemainingMinutesCurrentYear(0);
    second.setSourceRemainingMealTicket(0);
    second.save();
    recoveredClosure(first.getPerson(), currentMonthBegin().minusMonths(3).plusDays(14),
        previousMonthBegin.plusDays(19));

    contractManager.recomputeContract(first, Optional.of(previousMonthBegin), false, false);

    assertEquals(RECOVERED_MINUTES, recovered(first, new YearMonth(previousMonthBegin)));
  }

  /**
   * Nel mese di inizializzazione dei residui del contratto in vigore il riepilogo è costruito
   * dai dati iniziali: il recupero va al contratto precedente.
   */
  @Test
  public void recoveryInSuccessorInitializationMonthChargedToPreviousContract() {
    LocalDate previousMonthBegin = currentMonthBegin().minusMonths(1);
    Contract first = twoContractsSplitAt(previousMonthBegin.plusDays(15));
    Contract second = first.getPerson().getContracts().stream()
        .filter(c -> !c.id.equals(first.id)).findFirst().get();
    second.setSourceDateResidual(previousMonthBegin.plusDays(19));
    second.setSourceRemainingMinutesLastYear(0);
    second.setSourceRemainingMinutesCurrentYear(0);
    second.setSourceRemainingMealTicket(0);
    second.save();
    recoveredClosure(first.getPerson(), currentMonthBegin().minusMonths(3).plusDays(14),
        previousMonthBegin.plusDays(24));

    contractManager.recomputeContract(first, Optional.of(previousMonthBegin), false, false);

    assertEquals(RECOVERED_MINUTES, recovered(first, new YearMonth(previousMonthBegin)));
  }

  /**
   * Un recupero datato in un periodo senza contratto, prima dell'inizio di un contratto nello
   * stesso mese, va a quel contratto se il precedente non ha il riepilogo del mese.
   */
  @Test
  public void recoveryInGapChargedToContractStartingInMonth() {
    LocalDate previousMonthBegin = currentMonthBegin().minusMonths(1);
    Contract first = twoContractsSplitAt(previousMonthBegin.plusDays(15));
    first.setEndDate(previousMonthBegin.minusDays(1));
    first.save();
    periodManager.updatePropertiesInPeriodOwner(first);
    Contract second = first.getPerson().getContracts().stream()
        .filter(c -> !c.id.equals(first.id)).findFirst().get();
    recoveredClosure(first.getPerson(), currentMonthBegin().minusMonths(3).plusDays(14),
        previousMonthBegin.plusDays(4));

    contractManager.recomputeContract(second, Optional.of(previousMonthBegin), false, false);

    assertEquals(RECOVERED_MINUTES, recovered(second, new YearMonth(previousMonthBegin)));
  }

  /**
   * Un recupero datato dopo la fine dell'ultimo contratto, nel suo ultimo mese, resta addebitato
   * a quel contratto.
   */
  @Test
  public void recoveryAfterLastContractEndChargedToIt() {
    absenceService.enumInitializator();
    LocalDate previousMonthBegin = currentMonthBegin().minusMonths(1);
    Person person = h2Examples.activeNormalEmployee(currentMonthBegin().minusMonths(3));
    Contract contract = person.getContracts().get(0);
    contract.setEndDate(previousMonthBegin.plusDays(14));
    contract.save();
    periodManager.updatePropertiesInPeriodOwner(contract);
    recoveredClosure(person, currentMonthBegin().minusMonths(3).plusDays(14),
        previousMonthBegin.plusDays(19));

    contractManager.recomputeContract(contract, Optional.of(previousMonthBegin), false, false);

    assertEquals(RECOVERED_MINUTES, recovered(contract, new YearMonth(previousMonthBegin)));
  }

  /**
   * Un riepilogo già presente ricostruito due volte nella stessa transazione (il ricalcolo di un
   * contratto ricostruisce anche i riepiloghi degli altri contratti del dipendente) non somma due
   * volte le ore recuperate.
   */
  @Test
  public void repeatedRecomputationDoesNotAddRecoveryTwice() {
    LocalDate previousMonthBegin = currentMonthBegin().minusMonths(1);
    Contract first = twoContractsSplitAt(previousMonthBegin.plusDays(15));
    Contract second = first.getPerson().getContracts().stream()
        .filter(c -> !c.id.equals(first.id)).findFirst().get();
    recoveredClosure(first.getPerson(), currentMonthBegin().minusMonths(3).plusDays(14),
        LocalDate.now());

    YearMonth currentMonth = new YearMonth(LocalDate.now());
    contractManager.recomputeContract(first, Optional.of(previousMonthBegin), false, false);
    int balance = balance(second, currentMonth);
    contractManager.recomputeContract(first, Optional.of(previousMonthBegin), false, false);

    assertEquals(RECOVERED_MINUTES, recovered(second, currentMonth));
    assertEquals(balance, balance(second, currentMonth));
  }

  /**
   * Residuo del dipendente alla fine del mese, anno corrente e precedente.
   */
  private int balance(Contract contract, YearMonth yearMonth) {
    contract.refresh();
    ContractMonthRecap recap =
        wrapperFactory.create(contract).getContractMonthRecap(yearMonth).get();
    return recap.getRemainingMinutesCurrentYear() + recap.getRemainingMinutesLastYear();
  }

  /**
   * Dipendente con un contratto da tre mesi fa che finisce il giorno prima della data indicata
   * e un secondo contratto che inizia in quella data.
   *
   * @return il primo contratto.
   */
  private Contract twoContractsSplitAt(LocalDate secondBegin) {
    absenceService.enumInitializator();
    Person person = h2Examples.activeNormalEmployee(currentMonthBegin().minusMonths(3));
    Contract first = person.getContracts().get(0);
    WorkingTimeType wtt = first.getContractWorkingTimeType().iterator().next()
        .getWorkingTimeType();
    first.setEndDate(secondBegin.minusDays(1));
    first.save();
    periodManager.updatePropertiesInPeriodOwner(first);

    Contract second = new Contract();
    second.setPerson(person);
    second.setBeginDate(secondBegin);
    contractManager.properContractCreate(second, Optional.of(wtt), false);
    person.refresh();
    return first;
  }

  /**
   * 91CE nel giorno indicato, recuperato con una variazione oraria nel giorno indicato.
   */
  private void recoveredClosure(Person person, LocalDate absenceDate, LocalDate variationDate) {
    PersonDay personDay = personDayManager.getOrCreateAndPersistPersonDay(person, absenceDate);
    Absence absence = new Absence();
    absence.setPersonDay(personDay);
    absence.setAbsenceType(absenceComponentDao.absenceTypeByCode("91CE").get());
    absence.setJustifiedType(
        absenceComponentDao.getOrBuildJustifiedType(JustifiedTypeName.all_day));
    absence.save();
    personDay.getAbsences().add(absence);
    personDay.save();
    TimeVariation variation = new TimeVariation();
    variation.setAbsence(absence);
    variation.setDateVariation(variationDate);
    variation.setTimeVariation(RECOVERED_MINUTES);
    variation.save();
    absence.getTimeVariations().add(variation);
    absence.save();
    JPA.em().flush();
  }

  /**
   * Minuti recuperati per i 91CE nel riepilogo del mese, come mostrati all'utente.
   */
  private int recovered(Contract contract, YearMonth yearMonth) {
    contract.refresh();
    return wrapperFactory.create(contract).getContractMonthRecap(yearMonth).get()
        .getRiposiCompensativiChiusuraEnteMinutiPrint();
  }
}
