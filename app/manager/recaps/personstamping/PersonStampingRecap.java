/*
 * Copyright (C) 2021 Consiglio Nazionale delle Ricerche
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU Affero General Public License as published by the Free Software Foundation, either version 3
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without
 * even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License along with this program.
 * If not, see <https://www.gnu.org/licenses/>.
 */

package manager.recaps.personstamping;

import com.google.common.base.Optional;
import com.google.common.collect.Lists;
import com.google.common.collect.Sets;
import controllers.Resecure;
import controllers.Security;
import dao.ContractMonthRecapDao;
import dao.PersonDayDao;
import dao.wrapper.IWrapperContractMonthRecap;
import dao.wrapper.IWrapperFactory;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import manager.PersonDayManager;
import manager.PersonManager;
import models.Contract;
import models.ContractMonthRecap;
import models.Person;
import models.PersonDay;
import models.StampModificationType;
import models.StampModificationTypeCode;
import models.Stamping;
import models.absences.Absence;
import models.absences.AbsenceType;
import models.absences.JustifiedType.JustifiedTypeName;
import models.dto.AbsenceToRecoverDto;
import models.enumerate.StampTypes;
import org.hibernate.Hibernate;
import org.joda.time.LocalDate;
import org.joda.time.YearMonth;
import play.mvc.Scope.Session;

/**
 * Oggetto che modella il contenuto della vista contenente il tabellone timbrature. Gerarchia:
 * PersonStampingRecap (tabella mese) -> PersonStampingDayRecap (riga giorno) -> StampingTemplate
 * (singola timbratura)
 *
 * @author Alessandro Martelli
 */
@Slf4j
public class PersonStampingRecap {

  private static final int MIN_IN_OUT_COLUMN = 2;

  public Person person;
  public int year;
  public int month;

  public boolean currentMonth = false;

  // Informazioni sui permessi della persona
  public boolean canEditStampings = false;

  // Informazioni sul mese
  public int numberOfCompensatoryRestUntilToday = 0;
  public int basedWorkingDays = 0;
  public int totalWorkingTime = 0;
  public int positiveResidualInMonth = 0;

  // I riepiloghi di ogni giorno
  public List<PersonStampingDayRecap> daysRecap = Lists.newArrayList();

  // I riepiloghi codici sul mese
  public Set<StampModificationType> stampModificationTypeSet = Sets.newHashSet();
  public Set<StampTypes> stampTypeSet = Sets.newHashSet();
  public Map<AbsenceType, Integer> absenceCodeMap = new HashMap<AbsenceType, Integer>();
  public List<Absence> absenceList = Lists.newArrayList();

  // I riepiloghi mensili (uno per ogni contratto attivo nel mese)
  public List<IWrapperContractMonthRecap> contractMonths = Lists.newArrayList();

  // Le informazioni su eventuali assenze a recupero (es.: 91CE)
  public boolean absenceToRecoverYet = false;
  public List<AbsenceToRecoverDto> absencesToRecoverList = Lists.newArrayList();

  // Template
  public int numberOfInOut = 0;

  // Cartellino parziale: la sede che lo consulta vede solo i giorni di propria afferenza
  public boolean partial = false;
  public int mealTicketsInVisibleDays = 0;

  public int getNumberOfMealTicketToUse() {
    return contractMonths.stream().map(cm -> cm.getValue().getBuoniPastoUsatiNelMese())
        .reduce(Integer::sum).orElse(0);
  }

  /**
   * Il riepilogo del contratto nel mese. Se i riepiloghi del contratto sono già caricati li usa,
   * altrimenti legge solo quello del mese invece di caricarli tutti (#714).
   */
  private static Optional<ContractMonthRecap> contractMonthRecap(Contract contract,
      YearMonth yearMonth, IWrapperFactory wrapperFactory,
      ContractMonthRecapDao contractMonthRecapDao) {
    if (Hibernate.isInitialized(contract.getContractMonthRecaps())) {
      return wrapperFactory.create(contract).getContractMonthRecap(yearMonth);
    }
    return Optional.fromNullable(
        contractMonthRecapDao.getContractMonthRecap(contract, yearMonth));
  }

  /**
   * Costruisce l'oggetto contenente tutte le informazioni da renderizzare nella pagina tabellone
   * timbrature.
   *
   * @param personDayManager personDayManager
   * @param personDayDao personDayDao
   * @param personManager personManager
   * @param stampingDayRecapFactory stampingDayRecapFactory
   * @param wrapperFactory wrapperFactory
   * @param contractMonthRecapDao contractMonthRecapDao
   * @param year year
   * @param month month
   * @param person person
   * @param considerExitingNow se considerare nel calcolo l'uscita in questo momento
   * @param visibleDays i giorni da mostrare, se il riepilogo è limitato all'afferenza
   */
  public PersonStampingRecap(PersonDayManager personDayManager, PersonDayDao personDayDao,
      PersonManager personManager, PersonStampingDayRecapFactory stampingDayRecapFactory,
      IWrapperFactory wrapperFactory, ContractMonthRecapDao contractMonthRecapDao, int year,
      int month, Person person, boolean considerExitingNow,
      Optional<Set<LocalDate>> visibleDays) {

    // DATI DELLA PERSONA
    if (Session.current() != null && Security.getUser() != null && Security.getUser().isPresent()) {
      canEditStampings = Resecure.check("Stampings.edit", null);
    }
    final long start = System.currentTimeMillis();
    log.trace("inizio creazione nuovo PersonStampingRecap. Person = {}, year = {}, month = {}",
        person.getFullname(), year, month);
    this.person = person;
    this.month = month;
    this.year = year;

    if (new YearMonth(year, month).equals(new YearMonth(LocalDate.now()))) {
      this.currentMonth = true;
    }

    LocalDate begin = new LocalDate(year, month, 1);
    LocalDate end = begin.dayOfMonth().withMaximumValue();


    List<PersonDay> personDays =
        personDayDao.getPersonDayInPeriod(person, begin, Optional.fromNullable(end));
    if (visibleDays.isPresent()) {
      for (LocalDate day = begin; !day.isAfter(end); day = day.plusDays(1)) {
        if (!visibleDays.get().contains(day)) {
          this.partial = true;
          break;
        }
      }
    }
    if (this.partial) {
      personDays = personDays.stream().filter(pd -> visibleDays.get().contains(pd.getDate()))
          .collect(Collectors.toList());
    }


    this.numberOfInOut =
        Math.max(MIN_IN_OUT_COLUMN, personDayManager.getMaximumCoupleOfStampings(personDays));

    // ******************************************************************************************
    // DATI MENSILI
    // ******************************************************************************************
    List<Contract> monthContracts =
        wrapperFactory.create(person).orderedMonthContracts(year, month);

    for (Contract contract : monthContracts) {
      Optional<ContractMonthRecap> cmr =
          contractMonthRecap(contract, new YearMonth(year, month), wrapperFactory,
              contractMonthRecapDao);

      if (cmr.isPresent()) {

        this.contractMonths.add(wrapperFactory.create(cmr.get()));
      }
    }

    // ******************************************************************************************
    // DATI SINGOLI GIORNI
    // ******************************************************************************************

    // Lista person day contente tutti i giorni fisici del mese
    List<PersonDay> totalPersonDays =
        personDayManager.getTotalPersonDayInMonth(personDays, person, year, month);
    if (this.partial) {
      totalPersonDays = totalPersonDays.stream()
          .filter(pd -> visibleDays.get().contains(pd.getDate())).collect(Collectors.toList());
    }

    LocalDate today = LocalDate.now();

    long startDayRecaps = System.currentTimeMillis();
    // L'ultimo giorno persistito già visto: è il precedente per il progressivo di oggi (#714)
    PersonDay previousPersisted = null;
    for (PersonDay pd : totalPersonDays) {
      personDayManager.setValidPairStampings(pd.getStampings());

      PersonStampingDayRecap dayRecap = stampingDayRecapFactory.create(pd, this.numberOfInOut,
          considerExitingNow, Optional.fromNullable(monthContracts), previousPersisted);
      this.daysRecap.add(dayRecap);
      if (pd.isPersistent()) {
        previousPersisted = pd;
      }

      this.totalWorkingTime += pd.getTimeAtWork();
      if (pd.isTicketAvailable()) {
        this.mealTicketsInVisibleDays++;
      }

      if (pd.getStampModificationType() != null && !pd.getDate().isAfter(today)) {

        stampModificationTypeSet.add(pd.getStampModificationType());
      }

      for (Stamping stamp : pd.getStampings()) {
        if (stamp.getStampType() != null) {
          stampTypeSet.add(stamp.getStampType());
        }
        if (stamp.isMarkedByAdmin()) {
          StampModificationType smt = stampingDayRecapFactory.stampTypeManager
              .getStampMofificationType(StampModificationTypeCode.MARKED_BY_ADMIN);
          stampModificationTypeSet.add(smt);
        }
        if (stamp.isMarkedByEmployee()) {
          StampModificationType smt = stampingDayRecapFactory.stampTypeManager
              .getStampMofificationType(StampModificationTypeCode.MARKED_BY_EMPLOYEE);
          stampModificationTypeSet.add(smt);
        }
        if (stamp.isMarkedByTelework()) {
          StampModificationType smt = stampingDayRecapFactory.stampTypeManager
              .getStampMofificationType(StampModificationTypeCode.MARKED_BY_TELEWORK);
          stampModificationTypeSet.add(smt);
        }
        if (stamp.getStampModificationType() != null) {
          if (stamp.getStampModificationType().getCode()
              .equals(StampModificationTypeCode.TO_CONSIDER_TIME_AT_TURN_OF_MIDNIGHT.getCode())) {
            stampModificationTypeSet.add(stamp.getStampModificationType());
          }
        }
      }
    }
    log.trace("terminato calcolo dayRecaps in {} ms", System.currentTimeMillis() - startDayRecaps);

    // Riattivarlo...
    this.positiveResidualInMonth = 0;
    // this.positiveResidualInMonth = wrapperFactory.create(person)
    // .getPositiveResidualInMonth(this.year, this.month);

    this.numberOfCompensatoryRestUntilToday =
        personManager.numberOfCompensatoryRestUntilToday(person, year, month);

    this.basedWorkingDays = personManager.basedWorkingDays(personDays, monthContracts, end);
    this.absenceCodeMap = personManager.countAbsenceCodes(totalPersonDays);
    this.absenceList = personManager.listAbsenceCodes(totalPersonDays);
    if (this.partial) {
      // residui, ferie e buoni del contratto dipendono dall'intero mese: non sono mostrati
      this.contractMonths.clear();
    }
    LocalDate from = person.getOffice().getBeginDate();
    List<Absence> list = personManager.absencesToRecover(person, from, LocalDate.now(),
        JustifiedTypeName.recover_time);
    this.absencesToRecoverList = personManager.dtoList(list);

    if (list.isEmpty()) {
      this.absenceToRecoverYet = false;
    } else {
      this.absenceToRecoverYet = true;
    }
    log.debug("fine creazione nuovo PersonStampingRecap in {} ms. Person = {}, year = {}, "
        + "month = {}", System.currentTimeMillis() - start, person.getFullname(), year, month);
  }
  
}