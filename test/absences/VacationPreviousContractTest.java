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

import com.google.common.base.Optional;
import com.google.inject.Inject;
import common.injection.StaticInject;
import dao.ContractDao;
import dao.absences.AbsenceComponentDao;
import db.h2support.H2Examples;
import db.h2support.base.H2AbsenceSupport;
import db.h2support.base.H2WorkingTimeTypeSupport;
import db.h2support.base.WorkingTimeTypeDefinitions.WorkingDefinition;
import java.util.List;
import manager.ContractManager;
import manager.services.absences.AbsenceService;
import manager.services.absences.AbsenceService.InsertReport;
import manager.services.absences.model.VacationSituation;
import models.Contract;
import models.Person;
import models.VacationPeriod;
import models.absences.AbsenceType;
import models.absences.GroupAbsenceType;
import models.absences.JustifiedType;
import models.absences.JustifiedType.JustifiedTypeName;
import models.absences.definitions.DefaultAbsenceType;
import models.absences.definitions.DefaultGroup;
import models.enumerate.VacationCode;
import org.joda.time.LocalDate;
import org.junit.Test;
import play.cache.Cache;
import play.test.UnitTest;

/**
 * Ferie di un contratto collegato al precedente, quando i piani ferie del contratto precedente
 * vanno oltre la sua data di fine (contratto creato a tempo indeterminato e poi chiuso senza
 * accorciare i piani ferie). Prima della correzione l'inserimento falliva con l'errore
 * critico TwoPeriods.
 */
@StaticInject
public class VacationPreviousContractTest extends UnitTest {

  private static final LocalDate PREVIOUS_BEGIN = new LocalDate(2023, 9, 18);
  private static final LocalDate PREVIOUS_END = new LocalDate(2024, 9, 17);
  private static final LocalDate CURRENT_BEGIN = new LocalDate(2024, 9, 18);
  private static final LocalDate CURRENT_END = new LocalDate(2027, 1, 31);

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static H2WorkingTimeTypeSupport h2WorkingTimeTypeSupport;
  @Inject
  private static ContractManager contractManager;
  @Inject
  private static AbsenceService absenceService;
  @Inject
  private static AbsenceComponentDao absenceComponentDao;
  @Inject
  private static ContractDao contractDao;
  @Inject
  private static H2AbsenceSupport h2AbsenceSupport;

  /**
   * Crea il contratto precedente a tempo indeterminato (piani ferie 26+4 per tre anni e 28+4
   * senza fine), lo chiude senza toccare i piani ferie e crea il contratto attuale collegato.
   */
  private Contract buildCurrentContract() {
    Contract current = buildUnlinkedCurrentContract();
    current.setPreviousContract(contractDao.getPreviousContract(current).get());
    current.save();
    current.getPerson().refresh();
    return current;
  }

  /**
   * Come {@link #buildCurrentContract()} ma senza collegare il contratto attuale al precedente.
   */
  private Contract buildUnlinkedCurrentContract() {
    Person person = h2Examples.normalEmployee(PREVIOUS_BEGIN, Optional.absent());
    Contract previous = person.getContracts().get(0);
    previous.setEndDate(PREVIOUS_END);
    previous.save();

    Contract current = new Contract();
    current.setPerson(person);
    current.setBeginDate(CURRENT_BEGIN);
    current.setEndDate(CURRENT_END);
    assertTrue(contractManager.properContractCreate(current,
        Optional.of(h2WorkingTimeTypeSupport.getWorkingTimeType(WorkingDefinition.Normal)),
        false));
    person.refresh();
    return current;
  }

  @Test
  public void extendedVacationPeriodsAreTrimmedToPreviousContractEnd() {
    Contract current = buildCurrentContract();

    List<VacationPeriod> extended = current.getExtendedVacationPeriods();
    for (VacationPeriod vp : extended) {
      if (vp.getContract().equals(current.getPreviousContract())) {
        assertFalse(vp.getBeginDate().isAfter(PREVIOUS_END));
        assertNotNull(vp.getEndDate());
        assertFalse(vp.getEndDate().isAfter(PREVIOUS_END));
      }
    }
    // 26+4 del contratto attuale + 26+4 del precedente (il 28+4 del precedente è scartato)
    assertEquals(2, extended.size());

    // i piani ferie persistiti del contratto precedente non vengono modificati
    boolean openEnded28 = false;
    for (VacationPeriod vp : current.getPreviousContract().getVacationPeriods()) {
      if (vp.getVacationCode() == VacationCode.CODE_28_4 && vp.getEndDate() == null) {
        openEnded28 = true;
      }
    }
    assertTrue(openEnded28);
  }

  /**
   * I piani ferie estesi sono in ordine cronologico anche se quelli del contratto precedente
   * vengono aggiunti dopo quelli del contratto attuale: il calcolo delle ferie maturate e
   * l'inizializzazione presuppongono l'ordine per data di inizio.
   */
  @Test
  public void extendedVacationPeriodsAreSortedByBeginDate() {
    Contract current = buildCurrentContract();

    List<VacationPeriod> extended = current.getExtendedVacationPeriods();
    assertEquals(2, extended.size());
    assertEquals(current.getPreviousContract(), extended.get(0).getContract());
    assertEquals(current, extended.get(1).getContract());
    for (int i = 1; i < extended.size(); i++) {
      assertFalse(extended.get(i).getBeginDate()
          .isBefore(extended.get(i - 1).getBeginDate()));
    }
  }

  @Test
  public void vacationInsertWithDirtyPreviousContractPeriods() {
    absenceService.enumInitializator();
    Contract current = buildCurrentContract();

    GroupAbsenceType vacationGroup = absenceComponentDao
        .groupAbsenceTypeByName(DefaultGroup.FERIE_CNR.name()).get();
    JustifiedType allDay = absenceComponentDao
        .getOrBuildJustifiedType(JustifiedTypeName.all_day);
    AbsenceType absenceType = absenceComponentDao
        .absenceTypeByCode(DefaultAbsenceType.A_32.getCode()).get();

    InsertReport insertReport = absenceService.insert(current.getPerson(), vacationGroup,
        new LocalDate(2026, 12, 10), null, absenceType, allDay, null, null, false, null);

    assertTrue(insertReport.criticalErrors.isEmpty());
    assertEquals(1, insertReport.howManySuccess());
  }

  @Test
  public void mergeVacationPeriodsIgnoresPeriodsAfterPreviousContractEnd() {
    Contract current = buildUnlinkedCurrentContract();

    assertTrue(contractManager.applyPreviousContractLink(current, true));
    current = contractDao.getContractById(current.getId());
    current.refresh();

    // il 28+4 parte dopo tre anni dall'inizio del 26+4 del contratto precedente, non dal primo
    // giorno del contratto attuale (il 28+4 del precedente inizia dopo la sua fine)
    LocalDate expected28 = PREVIOUS_BEGIN.plusYears(3);
    VacationPeriod twentysix = null;
    VacationPeriod twentyeight = null;
    for (VacationPeriod vp : current.getVacationPeriods()) {
      if (vp.getVacationCode() == VacationCode.CODE_26_4) {
        twentysix = vp;
      } else if (vp.getVacationCode() == VacationCode.CODE_28_4) {
        twentyeight = vp;
      }
    }
    assertNotNull(twentysix);
    assertEquals(CURRENT_BEGIN, twentysix.getBeginDate());
    assertEquals(expected28.minusDays(1), twentysix.getEndDate());
    assertNotNull(twentyeight);
    assertEquals(expected28, twentyeight.getBeginDate());
    assertEquals(CURRENT_END, twentyeight.getEndDate());
  }

  @Test
  public void fixVacationPeriodsAfterContractEnd() {
    Contract current = buildCurrentContract();
    Contract previous = current.getPreviousContract();
    assertTrue(contractDao.getContractsWithVacationPeriodsAfterEnd().contains(previous));

    assertTrue(contractManager.fixVacationPeriodsAfterContractEnd() >= 1);

    previous.refresh();
    assertEquals(1, previous.getVacationPeriods().size());
    VacationPeriod vp = previous.getVacationPeriods().get(0);
    assertEquals(VacationCode.CODE_26_4, vp.getVacationCode());
    assertEquals(PREVIOUS_BEGIN, vp.getBeginDate());
    assertEquals(PREVIOUS_END, vp.getEndDate());

    // eseguito di nuovo non trova più il contratto
    assertFalse(contractDao.getContractsWithVacationPeriodsAfterEnd().contains(previous));
  }

  /**
   * Crea un contratto dal begin all'end, collegato al contratto precedente della persona
   * (che termina a previousEnd), con i piani ferie uniti se i contratti sono contigui.
   */
  private Contract buildLinkedContract(LocalDate previousBegin, LocalDate previousEnd,
      LocalDate begin, LocalDate end) {
    Person person = h2Examples.normalEmployee(previousBegin, Optional.absent());
    Contract previous = person.getContracts().get(0);
    previous.setEndDate(previousEnd);
    previous.save();

    Contract current = new Contract();
    current.setPerson(person);
    current.setBeginDate(begin);
    current.setEndDate(end);
    assertTrue(contractManager.properContractCreate(current,
        Optional.of(h2WorkingTimeTypeSupport.getWorkingTimeType(WorkingDefinition.Normal)),
        false));
    person.refresh();
    assertTrue(contractManager.applyPreviousContractLink(current, true));
    current.save();
    current = contractDao.getContractById(current.getId());
    current.refresh();
    return current;
  }

  /**
   * Rinnovo contiguo collegato al precedente con inizializzazione alla data di inizio del nuovo
   * contratto (issue #804): le ferie del contratto precedente sono quelle dichiarate
   * nell'inizializzazione, non si sommano alle assenze, e le maturate comprendono il periodo
   * del contratto precedente.
   */
  @Test
  public void initializationOnLinkedContractDoesNotCountPreviousAbsencesTwice() {
    absenceService.enumInitializator();
    Contract current = buildLinkedContract(new LocalDate(2026, 1, 21),
        new LocalDate(2026, 11, 30), new LocalDate(2026, 12, 1), new LocalDate(2028, 11, 30));
    Person person = current.getPerson();
    h2AbsenceSupport.absence(DefaultAbsenceType.A_32, new LocalDate(2026, 5, 11),
        Optional.absent(), 0, person);
    h2AbsenceSupport.absence(DefaultAbsenceType.A_32, new LocalDate(2026, 8, 10),
        Optional.absent(), 0, person);
    h2AbsenceSupport.absence(DefaultAbsenceType.A_32, new LocalDate(2026, 10, 19),
        Optional.absent(), 0, person);

    current.setSourceDateVacation(new LocalDate(2026, 12, 1));
    current.setSourceVacationLastYearUsed(0);
    current.setSourceVacationCurrentYearUsed(3);
    current.setSourcePermissionUsed(0);

    GroupAbsenceType vacationGroup = absenceComponentDao
        .groupAbsenceTypeByName(DefaultGroup.FERIE_CNR.name()).get();
    VacationSituation situation = absenceService.buildVacationSituation(current, 2026,
        vacationGroup, Optional.of(new LocalDate(2026, 12, 3)), false);

    assertEquals(3, situation.currentYear.used());
    assertTrue(situation.currentYear.accrued() > 0);
    assertEquals(situation.currentYear.accrued() - 3, situation.currentYear.usable());
  }

  /**
   * Contratto collegato a un precedente non contiguo: i mesi tra i due contratti non maturano
   * ferie, quindi nell'anno non va garantito il minimo annuale del piano ferie.
   */
  @Test
  public void linkedNotContiguousContractDoesNotAccrueTheGap() {
    absenceService.enumInitializator();
    Contract current = buildLinkedContract(new LocalDate(2020, 1, 1),
        new LocalDate(2026, 4, 30), new LocalDate(2026, 10, 1), new LocalDate(2028, 9, 30));
    assertNotNull(current.getPreviousContract());

    GroupAbsenceType vacationGroup = absenceComponentDao
        .groupAbsenceTypeByName(DefaultGroup.FERIE_CNR.name()).get();
    VacationSituation situation = absenceService.buildVacationSituation(current, 2026,
        vacationGroup, Optional.of(new LocalDate(2026, 12, 31)), false);

    // gennaio-aprile e ottobre-dicembre: meno del minimo annuale di 26 giorni
    assertTrue(situation.currentYear.total() > 0);
    assertTrue(situation.currentYear.total() < 26);
  }

  /**
   * Collegando o scollegando il contratto precedente la cache dei riepiloghi ferie del contratto
   * viene svuotata per intero (issue #711).
   */
  @Test
  public void previousContractLinkEmptiesVacationCache() {
    Contract current = buildUnlinkedCurrentContract();
    final String key = AbsenceService.vacationCacheKey(current, CURRENT_BEGIN.getYear());
    try {
      Cache.set(key, "cached");
      assertTrue(contractManager.applyPreviousContractLink(current, true));
      assertNull(Cache.get(key));

      current = contractDao.getContractById(current.getId());
      Cache.set(key, "cached");
      assertTrue(contractManager.applyPreviousContractLink(current, false));
      assertNull(Cache.get(key));
    } finally {
      Cache.delete(key);
    }
  }
}
