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

package manager.recaps.competence;

import com.google.common.base.Optional;
import com.google.common.collect.Lists;
import com.google.gdata.util.common.base.Preconditions;
import dao.CompetenceCodeDao;
import dao.CompetenceDao;
import dao.wrapper.IWrapperFactory;
import models.CompetenceCode;
import models.Contract;
import models.ContractMonthRecap;
import models.Person;
import org.joda.time.YearMonth;

/**
 * Riepilogo che popola la vista competenze del dipendente.
 */
public class PersonMonthCompetenceRecap {

  private final CompetenceCodeDao competenceCodeDao;
  private final CompetenceDao competenceDao;

  public Contract contract;
  public int year;
  public int month;

  public int holidaysAvailability = 0;
  public int weekDayAvailability = 0;
  public int daylightWorkingDaysOvertime = 0;
  public int daylightholidaysOvertime = 0;
  public int ordinaryShift = 0;
  public int nightShift = 0;
  public int progressivoFinalePositivoMese = 0;

  /**
   * Costruttore.
   *
   * @param competenceCodeDao il dao dei codici di competenza
   * @param competenceDao il dao delle competenze
   * @param wrapperFactory il wrapperFactory
   * @param contract il contratto
   * @param month il mese
   * @param year l'anno
   */
  public PersonMonthCompetenceRecap(CompetenceCodeDao competenceCodeDao,
                                    CompetenceDao competenceDao, IWrapperFactory wrapperFactory,
                                    Contract contract, int month, int year) {

    this.competenceCodeDao = competenceCodeDao;
    this.competenceDao = competenceDao;

    Preconditions.checkNotNull(contract);

    this.contract = contract;
    this.year = year;
    this.month = month;

    //TODO implementare dei metodi un pò più generali (con enum come parametro)
    this.holidaysAvailability = getHolidaysAvailability(contract.getPerson(), year, month);
    this.weekDayAvailability = getWeekDayAvailability(contract.getPerson(), year, month);
    this.daylightWorkingDaysOvertime = 
        getDaylightWorkingDaysOvertime(contract.getPerson(), year, month);
    this.daylightholidaysOvertime = getDaylightholidaysOvertime(contract.getPerson(), year, month);
    this.ordinaryShift = getOrdinaryShift(contract.getPerson(), year, month);
    this.nightShift = getNightShift(contract.getPerson(), year, month);

    Optional<ContractMonthRecap> recap =
            wrapperFactory.create(contract).getContractMonthRecap(new YearMonth(year, month));
    Preconditions.checkState(recap.isPresent());
    this.progressivoFinalePositivoMese = recap.get().getPositiveResidualInMonth();

  }


  /**
   * Ritorna il numero di giorni di indennità di reperibilità festiva per la persona nel mese.
   */
  private int getHolidaysAvailability(Person person, int year, int month) {
    return approvedInMonth(person, year, month, "208");
  }

  /**
   * Ritorna il numero di giorni di indennità di reperibilità feriale per la persona nel mese.
   */
  private int getWeekDayAvailability(Person person, int year, int month) {
    return approvedInMonth(person, year, month, "207");
  }

  /**
   * Ritorna il numero di giorni di straordinario diurno nei giorni lavorativi per la persona nel
   * mese.
   */
  private int getDaylightWorkingDaysOvertime(Person person, int year, int month) {
    return approvedInMonth(person, year, month, "S1");
  }

  /**
   * Ritorna il numero di giorni di straordinario diurno nei giorni festivi o notturno nei giorni
   * lavorativi per la persona nel mese.
   */
  private int getDaylightholidaysOvertime(Person person, int year, int month) {
    return approvedInMonth(person, year, month, "S2");
  }

  /**
   * Ritorna il numero di giorni di turno ordinario per la persona nel mese.
   */
  private int getOrdinaryShift(Person person, int year, int month) {
    return approvedInMonth(person, year, month, "T1");
  }

  /**
   * Ritorna il numero di giorni di turno notturno per la persona nel mese.
   */
  private int getNightShift(Person person, int year, int month) {
    return approvedInMonth(person, year, month, "T2");
  }

  /**
   * Il valore approvato per il codice nel mese. Nel mese di un trasferimento la competenza può
   * essere assegnata da più sedi: il dipendente vede la somma.
   */
  private int approvedInMonth(Person person, int year, int month, String code) {
    final CompetenceCode competenceCode = competenceCodeDao.getCompetenceCodeByCode(code);
    if (competenceCode == null) {
      return 0;
    }
    return competenceDao.valueOvertimeApprovedByMonthAndYear(year, Optional.of(month),
        Optional.of(person), Optional.absent(), Lists.newArrayList(competenceCode)).or(0);
  }
}
