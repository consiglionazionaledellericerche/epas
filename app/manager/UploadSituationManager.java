/*
 * Copyright (C) 2023  Consiglio Nazionale delle Ricerche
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
import dao.AbsenceDao;
import dao.CompetenceDao;
import dao.PersonDao;
import dao.PersonDayDao;
import dao.PersonMonthRecapDao;
import dao.wrapper.IWrapperContractMonthRecap;
import java.util.List;
import java.util.Set;
import javax.inject.Inject;
import manager.recaps.personstamping.PersonStampingRecap;
import manager.recaps.personstamping.PersonStampingRecapFactory;
import models.Competence;
import models.CompetenceCodeGroup;
import models.Office;
import models.Person;
import models.PersonMonthRecap;
import models.absences.Absence;
import org.joda.time.LocalDate;
import play.Play;

/**
 * Manager per la generazione del file da caricare su Attestati.
 */
public class UploadSituationManager {

  
  public static final String FILE_PREFIX = "situazioneMensile";
  public static final String FILE_SUFFIX = ".txt";
  public static final String HEADING = "heading";
  private final PersonDao personDao;
  private AbsenceDao absenceDao;
  private CompetenceDao competenceDao;
  private PersonMonthRecapDao personMonthRecapDao;
  private PersonStampingRecapFactory stampingsRecapFactory;
  private PersonDayDao personDayDao;
  
  /**
   * Generatore del file da caricare su attestati con le assenze/compentenze del personale.
   */
  @Inject
  public UploadSituationManager(PersonDao personDao, AbsenceDao absenceDao, 
      CompetenceDao competenceDao, PersonMonthRecapDao personMonthRecapDao,
      PersonStampingRecapFactory stampingsRecapFactory, PersonDayDao personDayDao) {
    this.personDao = personDao;
    this.absenceDao = absenceDao;
    this.competenceDao = competenceDao;
    this.personMonthRecapDao = personMonthRecapDao;
    this.stampingsRecapFactory = stampingsRecapFactory;
    this.personDayDao = personDayDao;
  }
  
  /**
   * Produce il contenuto del file per attestati circa mese e anno per tutti i dipendenti della
   * sede passata come paramemtro.
   *
   * @param office office
   * @param year anno 
   * @param month mese 
   * @return contenuto del file
   */
  public String createFile(Office office, Integer year, Integer month) {
    
    final LocalDate monthBegin = new LocalDate(year, month, 1);
    final LocalDate monthEnd = monthBegin.dayOfMonth().withMaximumValue();
    List<Person> personList =
        personDao.getPersonsWithNumber(Optional.of(office), monthBegin, monthEnd);
    
    String body = Play.configuration.getProperty(HEADING) + "\r\n" 
        + office.getCodeId() + " " + year + " " + month + "\r\n";
    
    for (Person person : personList) {
      // nel mese di un trasferimento il file contiene solo i dati della sede
      final Set<LocalDate> officeDays = person.getDaysInOffice(office, monthBegin, monthEnd);
      // la parte delle assenze
      List<Absence> absenceList  = absenceDao.getAbsencesNotInternalUseInMonth(person, year, month);
      for (Absence abs : absenceList) {
        if (!officeDays.contains(abs.getPersonDay().getDate())) {
          continue;
        }
        body = body + person.getNumber() + " A " + abs.getAbsenceType().getCode() + " " 
             + abs.getPersonDay().getDate().getDayOfMonth() 
             + " " + abs.getPersonDay().getDate().getDayOfMonth() + " \r\n"; 
      }
      //la parte delle competenze
      List<Competence> competenceList = competenceDao
          .getCompetenceInMonthForUploadSituation(person, year, month, 
              Optional.<CompetenceCodeGroup>absent());
      for (Competence comp : competenceList) {
        if (!office.equals(comp.getAttributedOffice())) {
          continue;
        }
        body = body + person.getNumber() + " C " + comp.getCompetenceCode().getCode() + " " 
            + comp.getValueApproved() + " \r\n";
      }
      List<PersonMonthRecap> pmrList = 
          personMonthRecapDao.getPersonMonthRecapInYearOrWithMoreDetails(
              person, year, Optional.fromNullable(month), Optional.<Boolean>absent());
      for (PersonMonthRecap pmr : pmrList) {
        if (!officeDays.contains(pmr.getFromDate())) {
          continue;
        }
        body = body + person.getNumber() + " F " + pmr.getFromDate().getDayOfMonth() + " " 
            + pmr.getToDate().getDayOfMonth() + " " + pmr.getTrainingHours() + " \r\n";
      }
      if (person.getOfficesInPeriod(monthBegin, monthEnd).size() > 1) {
        final long tickets = personDayDao
            .getPersonDayInPeriod(person, monthBegin, Optional.of(monthEnd)).stream()
            .filter(pd -> pd.isTicketAvailable() && officeDays.contains(pd.getDate())).count();
        body = body + person.getNumber() + " B " + tickets + " " + tickets + " \r\n";
        continue;
      }
      PersonStampingRecap psDto = stampingsRecapFactory.create(person, year, month, false);
      for (IWrapperContractMonthRecap cmr : psDto.contractMonths) {
        body = body + person.getNumber() + " B " + cmr.getValue().getBuoniPastoUsatiNelMese() + " " 
            + cmr.getValue().getBuoniPastoUsatiNelMese() + " \r\n";
      }
    }
    
    return body;
  }

}