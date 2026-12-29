/*
 * Copyright (C) 2021  Consiglio Nazionale delle Ricerche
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
import com.google.common.base.Verify;
import com.google.common.collect.Lists;
import dao.ContractDao;
import dao.WorkingTimeTypeDao;
import dao.wrapper.IWrapperContract;
import dao.wrapper.IWrapperFactory;
import it.cnr.iit.epas.DateInterval;
import it.cnr.iit.epas.DateUtility;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.inject.Inject;

import lombok.val;
import lombok.extern.slf4j.Slf4j;
import manager.recaps.recomputation.RecomputeRecap;
import manager.services.absences.AbsenceService;
import models.Contract;
import models.ContractMandatoryTimeSlot;
import models.ContractMonthRecap;
import models.ContractStampProfile;
import models.ContractWorkingTimeType;
import models.VacationPeriod;
import models.WorkingTimeType;
import models.base.IPropertyInPeriod;
import models.enumerate.VacationCode;
import org.joda.time.LocalDate;
import org.joda.time.YearMonth;

import play.data.validation.Validation;
import play.db.jpa.JPA;


/**
 * Manager per Contract.
 *
 * @author alessandro
 */
@Slf4j
public class ContractManager {

  private final ConsistencyManager consistencyManager;
  private final IWrapperFactory wrapperFactory;
  private final PeriodManager periodManager;
  private final PersonDayInTroubleManager personDayInTroubleManager;
  private final WorkingTimeTypeDao workingTimeTypeDao;
  private final ContractDao contractDao;
  private final AbsenceService absenceService;
  private final PersonRecomputations personRecomputations;

  /**
   * Constructor.
   *
   * @param consistencyManager          {@link manager.ConsistencyManager}
   * @param periodManager               {@link manager.PeriodManager}
   * @param personDayInTroubleManager   {@link manager.PersonDayInTroubleManager}
   * @param wrapperFactory              {@link IWrapperFactory}
   * @param absenceService              {@link AbsenceService}
   */
  @Inject
  public ContractManager(
      final ConsistencyManager consistencyManager,
      final PeriodManager periodManager, final PersonDayInTroubleManager personDayInTroubleManager, 
      final WorkingTimeTypeDao workingTimeTypeDao,
      final IWrapperFactory wrapperFactory, final ContractDao contractDao,
      final AbsenceService absenceService, final PersonRecomputations personRecomputations) {

    this.consistencyManager = consistencyManager;
    this.periodManager = periodManager;
    this.personDayInTroubleManager = personDayInTroubleManager;
    this.workingTimeTypeDao = workingTimeTypeDao;
    this.wrapperFactory = wrapperFactory;
    this.contractDao = contractDao;
    this.absenceService = absenceService;
    this.personRecomputations = personRecomputations;
  }

  /**
   * Check di contratto valido con gli altri contratti della persona.
   *
   * @param contract contract
   * @return esito
   */
  public final boolean isContractNotOverlapping(final Contract contract) {

    DateInterval contractInterval = wrapperFactory.create(contract).getContractDateInterval();
    for (Contract c : contract.getPerson().getContracts()) {

      if (contract.id != null && c.id.equals(contract.id)) {
        continue;
      }

      if (DateUtility.intervalIntersection(contractInterval,
          wrapperFactory.create(c).getContractDateInterval()) != null) {
        log.debug("Il contratto {} si sovrappone con il contratto {}", contract, c);
        return false;
      }
    }
    return true;
  }

  /**
   * Check di date valide singolo contratto.
   *
   * @param contract contract
   * @return esito
   */
  public final boolean isContractCrossFieldValidationPassed(final Contract contract) {

    if (contract.getEndDate() != null
        && contract.getEndDate().isBefore(contract.getBeginDate())) {
      return false;
    }

    if (contract.getEndContract() != null 
        && contract.getEndContract().isBefore(contract.getBeginDate())) {
      return false;
    }

    if (contract.getEndDate() != null && contract.getEndContract() != null
        && contract.getEndDate().isBefore(contract.getEndContract())) {
      return false;
    }

    if (!isContractNotOverlapping(contract)) {
      return false;
    }

    return true;
  }

  /**
   * Costruisce il contratto in modo sicuro e effettua il calcolo.
   *
   * @param contract contract
   * @param wtt      il tipo orari
   * @param recomputation      se effettuare subito il ricalcolo della persona.
   * @return esito costruzione
   */
  public final boolean properContractCreate(final Contract contract, 
      Optional<WorkingTimeType> wtt, 
      boolean recomputation) {

    if (contract.getBeginDate() == null) {
      log.debug("Impossibile creare il contratto, beginDate è null");
      return false;
    }

    if (!isContractCrossFieldValidationPassed(contract)) {
      log.debug("Impossibile creare il contratto, crossData validation fallita");
      return false;
    }

    if (!isContractNotOverlapping(contract)) {
      log.debug("Impossibile creare il contratto, il contratto si sovrappone con altri contratti "
          + "preesistenti");
      return false;
    }

    contract.save();
    coverWithOffice(contract);

    contract.getVacationPeriods().addAll(contractVacationPeriods(contract));
    for (VacationPeriod vacationPeriod : contract.getVacationPeriods()) {
      vacationPeriod.save();
    }

    if (!wtt.isPresent()) {
      wtt = Optional.fromNullable(workingTimeTypeDao
          .workingTypeTypeByDescription("Normale", Optional.absent()));
      if (!wtt.isPresent()) {
        throw new IllegalStateException();
      }
    }

    ContractWorkingTimeType cwtt = new ContractWorkingTimeType();
    cwtt.setBeginDate(contract.getBeginDate());
    cwtt.setEndDate(contract.calculatedEnd());
    cwtt.setWorkingTimeType(wtt.get());
    cwtt.setContract(contract);
    cwtt.save();
    contract.getContractWorkingTimeType().add(cwtt);

    ContractStampProfile csp = new ContractStampProfile();
    csp.setContract(contract);
    csp.setBeginDate(contract.getBeginDate());
    csp.setEndDate(contract.calculatedEnd());
    csp.setFixedworkingtime(false);
    csp.save();
    contract.getContractStampProfile().add(csp);

    contract.setSourceDateResidual(null);
    contract.save();

    // FIXME: comando JPA per aggiornare la person
    contract.getPerson().getContracts().add(contract);

    if (recomputation) {
      recomputeContract(contract, Optional.<LocalDate>absent(), true, false);
    }

    return true;

  }

  /**
   * Anticipa la prima afferenza della persona all'inizio del contratto, se il contratto inizia
   * prima: altrimenti in quei giorni la persona non sarebbe di nessuna sede.
   */
  private void coverWithOffice(Contract contract) {
    contract.getPerson().extendFirstOffice(contract.getBeginDate()).ifPresent(personOffice -> {
      if (personOffice.isPersistent()) {
        personOffice.save();
      }
      log.info("Anticipata al {} l'afferenza di {} alla sede {}, per l'inizio del contratto",
          contract.getBeginDate(), contract.getPerson().getFullname(),
          personOffice.getOffice().getName());
    });
  }

  /**
   * Aggiorna il contratto in modo sicuro ed effettua il ricalcolo.
   *
   * @param contract   contract
   * @param from       da quando effettuare il ricalcolo.
   * @param onlyRecaps ricalcolare solo i riepiloghi mensili.
   */
  public final boolean properContractUpdate(final Contract contract, final LocalDate from,
      final boolean onlyRecaps) {
    return properContractUpdate(contract, from, onlyRecaps, false);
  }

  /**
   * Aggiorna il contratto in modo sicuro ed effettua il ricalcolo, nella richiesta o dopo il
   * commit (vedi {@link PersonRecomputations}).
   *
   * @param contract   contract
   * @param from       da quando effettuare il ricalcolo.
   * @param onlyRecaps ricalcolare solo i riepiloghi mensili.
   * @param afterCommit se ricalcolare dopo il commit, fuori dalla richiesta
   */
  public final boolean properContractUpdate(final Contract contract, final LocalDate from,
      final boolean onlyRecaps, final boolean afterCommit) {

    if (!isContractCrossFieldValidationPassed(contract)) {
      return false;
    }

    if (!isContractNotOverlapping(contract)) {
      return false;
    }

    contract.save();
    coverWithOffice(contract);
    periodManager.updatePropertiesInPeriodOwner(contract);
    personDayInTroubleManager.cleanPersonDayInTrouble(contract.getPerson());

    if (afterCommit) {
      recomputeContractAfterCommit(contract, Optional.fromNullable(from), false, onlyRecaps);
    } else {
      recomputeContract(contract, Optional.fromNullable(from), false, onlyRecaps);
    }

    // I giorni successivi alla fine del contratto non vengono ricalcolati: se il contratto è
    // stato chiuso o accorciato vanno azzerati, altrimenti continuano a maturare residuo.
    if (contract.calculatedEnd() != null) {
      consistencyManager.resetPersonDaysOutOfContract(contract.getPerson(),
          contract.calculatedEnd().plusDays(1));
    }

    return true;
  }

  /**
   * Ricalcolo del contratto a partire dalla data from, eseguito dopo il commit della transazione
   * corrente, fuori dalla richiesta (vedi {@link PersonRecomputations}).
   *
   * @param contract    contract, già salvato
   * @param dateFrom    dateFrom
   * @param newContract se il contratto è nuovo (non ho strutture da ripulire)
   * @param onlyRecaps  ricalcolare solo i riepiloghi mensili.
   */
  public final void recomputeContractAfterCommit(final Contract contract,
      final Optional<LocalDate> dateFrom, final boolean newContract, final boolean onlyRecaps) {
    personRecomputations.recomputeContract(contract, dateFrom, newContract, onlyRecaps);
  }

  /**
   * Ricalcolo del contratto dopo il commit per un'operazione su tutti i contratti di una sede:
   * passa dopo i ricalcoli di una sola persona (vedi {@link PersonRecomputations}).
   *
   * @param contract    contract, già salvato
   * @param dateFrom    dateFrom
   */
  public final void recomputeOfficeContractAfterCommit(final Contract contract,
      final Optional<LocalDate> dateFrom) {
    personRecomputations.recomputeContract(contract, dateFrom, false, false, true);
  }

  /**
   * Ricalcolo del contratto a partire dalla data from.
   *
   * @param contract    contract
   * @param dateFrom    dateFrom
   * @param newContract se il contratto è nuovo (non ho strutture da ripulire)
   * @param onlyRecaps  ricalcolare solo i riepiloghi mensili.
   */
  public final void recomputeContract(final Contract contract, final Optional<LocalDate> dateFrom,
      final boolean newContract, final boolean onlyRecaps) {

    IWrapperContract wrContract = wrapperFactory.create(contract);

    LocalDate startDate = dateFrom
        .or(wrContract.getContractDatabaseInterval().getBegin());

    if (!newContract) {

      YearMonth yearMonthFrom = new YearMonth(startDate);

      // Distruggere i riepiloghi esistenti da yearMonthFrom.
      // TODO: anche quelli sulle ferie quando ci saranno
      for (ContractMonthRecap cmr : contract.getContractMonthRecaps()) {
        if (!yearMonthFrom.isAfter(new YearMonth(cmr.getYear(), cmr.getMonth()))) {
          if (cmr.isPersistent()) {
            cmr.delete();
          }
        }
      }

      JPA.em().flush();
      contract.refresh();   //per aggiornare la lista contract.contractMonthRecaps
    }

    consistencyManager.updateContractSituation(contract, startDate);
  }


  /**
   * Builder dell'oggetto vacationPeriod.
   *
   * @param contract contratto
   * @param vacationCode vacationCode
   * @param beginFrom da
   * @param endTo a
   * @return il vacationPeriod
   */
  private static VacationPeriod buildVacationPeriod(final Contract contract, 
      final VacationCode vacationCode, final LocalDate beginFrom, final LocalDate endTo) {

    VacationPeriod vacationPeriod = new VacationPeriod();
    vacationPeriod.setContract(contract);
    vacationPeriod.setBeginDate(beginFrom);
    vacationPeriod.setEndDate(endTo);
    vacationPeriod.setVacationCode(vacationCode);
    return vacationPeriod;
  }

  /**
   * Ritorna i vacation period di default per il contratto applicando la normativa
   * vigente.
   *
   * @param contract contract
   * @return i vacation period
   */
  public List<VacationPeriod> contractVacationPeriods(Contract contract)  {

    List<VacationPeriod> vacationPeriods = Lists.newArrayList();

    VacationCode v26 = VacationCode.CODE_26_4;
    VacationCode v28 = VacationCode.CODE_28_4;

    if (contract.getEndDate() == null) {

      // Tempo indeterminato, creo due vacation 3 anni più infinito
      vacationPeriods.add(buildVacationPeriod(contract, v26, contract.getBeginDate(),
          contract.getBeginDate().plusYears(3).minusDays(1)));
      vacationPeriods.add(
          buildVacationPeriod(contract, v28, contract.getBeginDate().plusYears(3), null));

    } else {

      if (contract.getEndDate().isAfter(contract.getBeginDate().plusYears(3).minusDays(1))) {

        // Tempo determinato più lungo di 3 anni
        vacationPeriods.add(buildVacationPeriod(contract, v26, contract.getBeginDate(),
            contract.getBeginDate().plusYears(3).minusDays(1)));
        vacationPeriods.add(
            buildVacationPeriod(contract, v28, contract.getBeginDate().plusYears(3), 
                contract.getEndDate()));
      } else {
        vacationPeriods.add(
            buildVacationPeriod(contract, v26, contract.getBeginDate(), contract.getEndDate()));
      }
    }
    return vacationPeriods;
  }

  /**
   * Il ContractWorkingTimeType associato ad un contratto in una specifica data.
   *
   * @param contract il contratto di cui prelevare il ContractWorkingTimeType
   * @param date     la data in cui controllare il ContractWorkingTimeType
   * @return il ContractWorkingTimeType di un contratto ad una data specifica
   */
  public final ContractWorkingTimeType getContractWorkingTimeTypeFromDate(final Contract contract,
      final LocalDate date) {

    for (ContractWorkingTimeType cwtt : contract.getContractWorkingTimeType()) {

      if (DateUtility.isDateIntoInterval(date, 
          new DateInterval(cwtt.getBeginDate(), cwtt.getEndDate()))) {
        return cwtt;
      }
    }
    // FIXME: invece del null utilizzare un Optional!
    return null;
  }


  /**
   * Sistema l'inizializzazione impostando i valori corretti se mancanti.
   *
   * @param contract contract
   */
  public final void setSourceContractProperly(final Contract contract) {

    if (contract.getSourceVacationLastYearUsed() == null) {
      contract.setSourceVacationLastYearUsed(0);
    }
    if (contract.getSourceVacationCurrentYearUsed() == null) {
      contract.setSourceVacationCurrentYearUsed(0);
    }
    if (contract.getSourcePermissionUsed() == null) {
      contract.setSourcePermissionUsed(0);
    }
    if (contract.getSourceRemainingMinutesCurrentYear() == null) {
      contract.setSourceRemainingMinutesCurrentYear(0);
    }
    if (contract.getSourceRemainingMinutesLastYear() == null) {
      contract.setSourceRemainingMinutesLastYear(0);
    }
    if (contract.getSourceRecoveryDayUsed() == null) {
      contract.setSourceRecoveryDayUsed(0);
    }
    if (contract.getSourceRemainingMealTicket() == null) {
      contract.setSourceRemainingMealTicket(0);
    }
    contract.save();
  }

  /**
   * Azzera l'inizializzazione del contratto.
   *
   * @param contract contract
   */
  public final void cleanResidualInitialization(final Contract contract) {
    contract.setSourceRemainingMinutesCurrentYear(0);
    contract.setSourceRemainingMinutesLastYear(0);
  }

  /**
   * Azzera l'inizializzazione del contratto.
   *
   * @param contract contract
   */
  public final void cleanVacationInitialization(final Contract contract) {
    contract.setSourceVacationLastYearUsed(0);
    contract.setSourceVacationCurrentYearUsed(0);
    contract.setSourcePermissionUsed(0);
  }

  /**
   * Azzera l'inizializzazione del buono pasto.
   *
   * @param contract contract
   */
  public final void cleanMealTicketInitialization(final Contract contract) {
    contract.setSourceDateMealTicket(contract.getSourceDateResidual());
  }

  /**
   * Il ContractMandatoryTimeSlot associato ad un contratto in una specifica data.
   *
   * @param contract il contratto di cui prelevare il ContractMandatoryTimeSlot
   * @param date     la data in cui controllare il ContractMandatoryTimeSlot
   * @return il ContractMandatoryTimeSlot di un contratto ad una data specifica
   */
  public final Optional<ContractMandatoryTimeSlot> getContractMandatoryTimeSlotFromDate(
      final Contract contract, final LocalDate date) {

    for (ContractMandatoryTimeSlot cmts : contract.getContractMandatoryTimeSlots()) {
      if (DateUtility.isDateIntoInterval(date, 
          new DateInterval(cmts.getBeginDate(), cmts.getEndDate()))) {
        return Optional.of(cmts);
      }
    }

    return Optional.absent();
  }

  /**
   * Sistema le durate dei piani ferie in relazione alle date dei piani ferie del contratto 
   * precedente. Dei piani ferie del contratto precedente si considerano solo quelli compresi
   * nel suo intervallo (vedi {@link Contract#getVacationPeriodsWithinContract()}): un 28+4
   * rimasto oltre la fine del contratto precedente non deve far partire il nuovo contratto
   * col 28+4 dal primo giorno.
   *
   * @param contract il contratto attuale
   * @param previousContract il contratto precedente
   */
  public void mergeVacationPeriods(Contract contract, Contract previousContract) {
    VacationPeriod twentysixplus4 = null;
    VacationPeriod twentyeightplus4 = null;
    VacationPeriod other = null;
    IWrapperContract wrappedContract = wrapperFactory.create(contract);
    List<VacationPeriod> vpList = previousContract.getVacationPeriodsWithinContract();
    VacationPeriod vp = null;
    for (VacationPeriod vpPrevious : vpList) {
      if (vpPrevious.getVacationCode().equals(VacationCode.CODE_26_4)) {
        // se ci sono più periodi 26+4 conta il primo
        if (twentysixplus4 == null
            || vpPrevious.getBeginDate().isBefore(twentysixplus4.getBeginDate())) {
          twentysixplus4 = vpPrevious;
        }
      } else if (vpPrevious.getVacationCode().equals(VacationCode.CODE_28_4)) {
        twentyeightplus4 = vpPrevious;
      } else {
        other = vpPrevious;
      }
    }
    if (twentysixplus4 == null && other != null) {
      //non c'è piano ferie iniziale, si è cominiciato con un part time...che si fa?
    }
    if (twentyeightplus4 != null && twentysixplus4 != null) {
      //in questo caso il nuovo contratto partirà già col piano ferie 28+4 dal primo giorno
      vp = new VacationPeriod();
      vp.setContract(contract);
      vp.setBeginDate(contract.getBeginDate());
      vp.setVacationCode(VacationCode.CODE_28_4);
      vp.setEndDate(contract.getEndDate());
    }
    if (twentysixplus4 != null && twentyeightplus4 == null) {
      // si calcola la durata del piano ferie 26+4 e in base a quello il nuovo contratto parte con
      // 26+4 e 28+4 parte dopo 3 anni dall'inizio di 26+4 nel vecchio contratto
      LocalDate begin28 = twentysixplus4.getBeginDate().plusYears(3);
      if (begin28.isBefore(contract.getBeginDate())) {
        // i tre anni sono già trascorsi: il nuovo contratto parte col 28+4
        begin28 = contract.getBeginDate();
      }
      LocalDate contractEnd = contract.calculatedEnd();
      if (contractEnd == null || !begin28.isAfter(contractEnd)) {
        vp = new VacationPeriod();
        vp.setContract(contract);
        vp.setVacationCode(VacationCode.CODE_28_4);
        vp.setBeginDate(begin28);
        vp.setEndDate(contract.getEndDate());
      }
    }
    if (vp != null) {
      List<IPropertyInPeriod> periodRecaps = periodManager.updatePeriods(vp, false);
      RecomputeRecap recomputeRecap =
          periodManager.buildRecap(wrappedContract.getContractDateInterval().getBegin(),
              Optional.fromNullable(wrappedContract.getContractDateInterval().getEnd()),
              periodRecaps, Optional.fromNullable(contract.getSourceDateResidual()));

      recomputeRecap.initMissing = wrappedContract.initializationMissing();
      periodManager.updatePeriods(vp, true);
      contract = contractDao.getContractById(contract.id);
      contract.getPerson().refresh();
      if (recomputeRecap.needRecomputation) {
        recomputeContract(contract,
            Optional.fromNullable(recomputeRecap.recomputeFrom), false, false);
      }
    }

  }

  /**
   * Ripristina i normali piani ferie del nuovo contratto come non continuativo del precedente.
   *
   * @param actualContract il contratto attuale
   */
  public void splitVacationPeriods(Contract actualContract) {

    for (VacationPeriod vp : actualContract.getVacationPeriods()) {
      vp.delete();
    }
    actualContract.save();
    JPA.em().flush();
    actualContract.refresh(); 

    actualContract.getVacationPeriods().addAll(contractVacationPeriods(actualContract));
    for (VacationPeriod vacationPeriod : actualContract.getVacationPeriods()) {
      vacationPeriod.save();
    }

    recomputeContract(actualContract, Optional.<LocalDate>absent(), true, false);

  }

  /**
   * Verifica se è possibile associare un precedente contratto al contratto attuale. 
   */
  public boolean canAppyPreviousContractLink(Contract contract) {
    return contractDao.getPreviousContract(contract).isPresent();
  }

  /**
   * Inserisce il collegamento al contratto precedente se il parametro linkedToPreviousContract
   * è true.
   *
   * @param contract il contratto su cui impostare o rimuovere il collegamento al contratto 
   *     precedente.
   * @param linkedToPreviousContract indica se il contratto precedente deve essere collegato o meno.
   * @return true se è possibile impostare o rimuovore il link al contratto precedente, false
   *     se si è richiesto di impostare il contratto precedente ma questo non è presente. 
   */
  public boolean applyPreviousContractLink(Contract contract, boolean linkedToPreviousContract) {
    // Il collegamento al contratto precedente cambia i piani ferie e la maturazione del primo
    // anno, e non sempre è seguito da un ricalcolo (es. fixPreviousContract quando non trova il
    // contratto precedente): svuoto qui la cache ferie del contratto.
    absenceService.emptyVacationCache(contract);
    //Controllo se il contratto deve essere linkato al precedente...
    if (linkedToPreviousContract) {
      if (contract.getPreviousContract() == null) {
        Optional<Contract> previousContract = contractDao.getPreviousContract(contract);
        if (previousContract.isPresent()) {
          contract.setPreviousContract(previousContract.get());
          if (contract.getBeginDate().minusDays(1).isEqual(previousContract.get().getEndDate())) {
            mergeVacationPeriods(contract, previousContract.get());
          }
        } else {
          return false;
        }
      }
    } else {
      Contract temp = contract.getPreviousContract();
      if (temp != null) {
        contract.setPreviousContract(null);
        if (temp.getEndDate() != null 
            && contract.getBeginDate().minusDays(1).isEqual(temp.getEndDate())) {
          splitVacationPeriods(contract);
        }
      }
    }
    return true;
  }

  /**
   * Controlla che se è presente un previousContract e che
   * sia effettivamento il contratto precedente, altrimenti 
   * lo corregge.
   *
   * @param contract il contratto da verificare e correggere se necessario
   */
  public boolean fixPreviousContract(Contract contract) {
    Verify.verifyNotNull(contract);
    if (contract.getPreviousContract() == null) {
      log.info("PreviousContract non presente, niente da correggere per {}.", contract);
      return false;
    }
    if (!contract.getPreviousContract().equals(contract)
        && contract.getPreviousContract().equals(
            contractDao.getPreviousContract(contract).orNull())) {
      log.info("PreviousContract corretto, niente da correggere per {}.", contract);
      return false;
    }

    log.info("Contratto con previousContract da correggere {}", 
        contract, contract.getPerson().getFullname());
    if (contract.getPerson().getContracts().size() == 1) {
      log.debug("Contratto id={} singolo con riferimento al previousContract uguale a se stesso",
          contract.getId());
      applyPreviousContractLink(contract, false);
      log.info("Rimosso previousContract su contratto id={}", contract.getId());
    } else {
      log.debug("Sono presenti più contratti per {} e quello con id = {} presenta dei problemi",
          contract.getPerson().getFullname(), contract.getId());
      contract.setPreviousContract(null);
      log.debug("Rimosso temporaneamente previousContract su contratto id={}", contract.getId());
      contract.save();
      log.debug("contratto precedente corretto da impostare = {}",
          contractDao.getPreviousContract(contract));
      applyPreviousContractLink(contract, true);
      log.info("Impostato previousContract {} su contratto id={}", 
          contract.getPreviousContract(), contract.getId());
      contract.save();
    }
    log.info("Dopo la correzione -> {}", contract);
    contract.save();
    return true;
  }

  /**
   * Controlla tutti i contratti con previousContract impostato
   * che potrebbero avere dei problemi e li corregge se necessario.
   */
  public int fixContractsWithWrongPreviousContract(Optional<Integer> maxSize) {
    AtomicInteger contractFixed = new AtomicInteger(0);
    Stream<Contract> contractToFixStream = 
        contractDao.getContractsWithWrongPreviousContract().stream();
    if (maxSize.isPresent()) {
      contractToFixStream = contractToFixStream.limit(maxSize.get());
    }
    contractToFixStream.forEach(contract -> {
      if (fixPreviousContract(contract)) {
        contractFixed.getAndIncrement();
      }
    });
    return contractFixed.get();
  }
  
  /**
   * Corregge i contratti terminati che hanno piani ferie oltre la loro data di fine: i piani
   * che iniziano dopo la fine sono cancellati e l'ultimo è limitato alla fine del contratto
   * (vedi {@link PeriodManager#updatePropertiesInPeriodOwner}). Sono svuotate le cache dei
   * riepiloghi ferie del contratto e dei contratti collegati che lo hanno come precedente.
   * Per questi ultimi segnala nel log quelli che hanno solo il piano 26+4 mentre per la
   * continuità col precedente dovrebbero passare al 28+4: il loro piano ferie va verificato.
   *
   * @return il numero di contratti corretti.
   */
  public int fixVacationPeriodsAfterContractEnd() {
    int fixed = 0;
    for (Contract contract : contractDao.getContractsWithVacationPeriodsAfterEnd()) {
      String before = describeVacationPeriods(contract);
      periodManager.updatePropertiesInPeriodOwner(contract);
      JPA.em().refresh(contract);
      log.info("Piani ferie del contratto id={} (persona id={}, fine {}) limitati alla fine "
          + "del contratto: prima {}, dopo {}", contract.getId(),
          contract.getPerson().getId(), contract.calculatedEnd(), before,
          describeVacationPeriods(contract));
      absenceService.emptyVacationCache(contract);
      for (Contract next : contract.getPerson().getContracts()) {
        if (contract.equals(next.getPreviousContract())) {
          absenceService.emptyVacationCache(next);
          warnIfMissing28plus4(next, contract);
        }
      }
      fixed++;
    }
    return fixed;
  }

  /**
   * Segnala nel log il contratto collegato al precedente che non ha il piano 28+4 anche se,
   * contando l'inizio del 26+4 nel contratto precedente, dovrebbe averlo.
   */
  private void warnIfMissing28plus4(Contract contract, Contract previousContract) {
    LocalDate begin26 = null;
    for (VacationPeriod vp : previousContract.getVacationPeriodsWithinContract()) {
      if (vp.getVacationCode() == VacationCode.CODE_28_4) {
        return;
      }
      if (vp.getVacationCode() == VacationCode.CODE_26_4
          && (begin26 == null || vp.getBeginDate().isBefore(begin26))) {
        begin26 = vp.getBeginDate();
      }
    }
    if (begin26 == null) {
      return;
    }
    LocalDate expected28 = begin26.plusYears(3);
    LocalDate end = contract.calculatedEnd();
    if (end != null && expected28.isAfter(end)) {
      return;
    }
    for (VacationPeriod vp : contract.getVacationPeriods()) {
      if (vp.getVacationCode() == VacationCode.CODE_28_4) {
        return;
      }
    }
    log.warn("Il contratto id={} (persona id={}) è collegato al precedente id={} ma non ha il "
        + "piano ferie 28+4, che per la continuità dovrebbe iniziare il {}: verificare il piano "
        + "ferie: {}", contract.getId(), contract.getPerson().getId(),
        previousContract.getId(), expected28, describeVacationPeriods(contract));
  }

  private String describeVacationPeriods(Contract contract) {
    return contract.getVacationPeriods().stream()
        .sorted((a, b) -> a.getBeginDate().compareTo(b.getBeginDate()))
        .map(vp -> vp.getVacationCode() + " " + vp.getBeginDate() + "/"
            + (vp.getEndDate() != null ? vp.getEndDate() : "-"))
        .collect(Collectors.joining(", ", "[", "]"));
  }

  public boolean updateContractVacationPeriod(VacationPeriod vp) {
    Verify.verifyNotNull(vp.getContract());
    Verify.verifyNotNull(vp.getBeginDate());
    Verify.verifyNotNull(vp.getVacationCode());
    IWrapperContract wrappedContract = wrapperFactory.create(vp.getContract());
    
    if (!Validation.hasErrors()) {
      if (!DateUtility.isDateIntoInterval(vp.getBeginDate(),
          wrappedContract.getContractDateInterval())) {
        log.warn("beginDate = {} deve appartenere al contratto id = {}", vp.getBeginDate(), vp.getContract().getId());
        return false;
      }
      if (vp.getEndDate() != null && !DateUtility.isDateIntoInterval(vp.getEndDate(),
          wrappedContract.getContractDateInterval())) {
        log.warn("endDate = {} deve appartenere al contratto id = {}", vp.getEndDate(), vp.getContract().getId());
        return false;
        
      }
    }

    //riepilogo delle modifiche
    List<IPropertyInPeriod> periodRecaps = periodManager.updatePeriods(vp, false);
    RecomputeRecap recomputeRecap =
        periodManager.buildRecap(wrappedContract.getContractDateInterval().getBegin(),
            Optional.fromNullable(wrappedContract.getContractDateInterval().getEnd()),
            periodRecaps, Optional.fromNullable(vp.getContract().getSourceDateResidual()));

    recomputeRecap.initMissing = wrappedContract.initializationMissing();
    
    periodManager.updatePeriods(vp, true);
    val contract = contractDao.getContractById(vp.getContract().id);
    contract.getPerson().refresh();
    if (recomputeRecap.needRecomputation) {
      recomputeContract(contract,
          Optional.fromNullable(recomputeRecap.recomputeFrom), false, false);
    }
    // Il ricalcolo parte al più presto dall'inizializzazione (e non avviene per periodi
    // futuri), ma il piano ferie cambia i riepiloghi di tutti gli anni del periodo.
    absenceService.emptyVacationCache(contract);

    return true;
  }

}