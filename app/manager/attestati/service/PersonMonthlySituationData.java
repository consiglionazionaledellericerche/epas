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

package manager.attestati.service;

import com.google.common.base.Optional;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import dao.AbsenceDao;
import dao.CompetenceDao;
import dao.ContractDao;
import dao.ContractMonthRecapDao;
import dao.MealTicketDao;
import dao.PersonDayDao;
import dao.PersonMonthRecapDao;
import it.cnr.iit.epas.DateInterval;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import lombok.val;
import manager.PersonDayManager;
import manager.configurations.EpasParam;
import manager.services.mealtickets.BlockMealTicket;
import manager.services.mealtickets.IMealTicketsService;
import manager.services.mealtickets.MealTicketRecap;
import manager.services.mealtickets.MealTicketStaticUtility;
import models.Certification;
import models.Competence;
import models.CompetenceCode;
import models.CompetenceCodeGroup;
import models.Configuration;
import models.Contract;
import models.ContractMonthRecap;
import models.MealTicket;
import models.Office;
import models.Person;
import models.PersonDay;
import models.PersonMonthRecap;
import models.absences.Absence;
import models.dto.MealTicketComposition;
import models.enumerate.BlockType;
import models.enumerate.CertificationType;
import org.joda.time.LocalDate;
import org.joda.time.YearMonth;

/**
 * Rappresenta i dati della situazione mensile di una persona.
 */
@Slf4j
public class PersonMonthlySituationData {

  private final PersonMonthRecapDao personMonthRecapDao;
  private final AbsenceDao absenceDao;
  private final CompetenceDao competenceDao;
  private final IMealTicketsService mealTicketService;
  private final ContractDao contractDao;
  private final ContractMonthRecapDao contractMonthRecapDao;
  private final MealTicketDao mealTicketDao;
  private final PersonDayDao personDayDao;
  
  /**
   * Injector.
   *
   * @param personDayManager il persondaymanager
   * @param personMonthRecapDao il dao dei riepiloghi mensili
   * @param absenceDao il dao delle assenze
   * @param competenceDao il dao delle competenze
   * @param personDayDao il dao sui personDay
   * @param contractDao il dao sui contratti
   * @param contractMonthRecapDao il dao sui contract month recap
   */
  @Inject
  public PersonMonthlySituationData(PersonDayManager personDayManager,
      PersonMonthRecapDao personMonthRecapDao, AbsenceDao absenceDao,
      CompetenceDao competenceDao, PersonDayDao personDayDao, 
      IMealTicketsService mealTicketService, ContractDao contractDao,
      ContractMonthRecapDao contractMonthRecapDao, MealTicketDao mealTicketDao) {
    this.personMonthRecapDao = personMonthRecapDao;
    this.absenceDao = absenceDao;
    this.competenceDao = competenceDao;
    this.mealTicketService = mealTicketService;
    this.contractDao = contractDao;
    this.contractMonthRecapDao = contractMonthRecapDao;
    this.mealTicketDao = mealTicketDao;
    this.personDayDao = personDayDao;
  }

  /**
   * Crea la mappa con le info mensili per i dipendenti.
   *
   * @param person il dipendente di cui cercare le informazioni
   * @param year l'anno di riferimento
   * @param month il mese di riferimento
   * @return la mappa contenente le info su assenze, competenze, buoni pasto e ore di formazione 
   *     del dipendente person nell'anno year e nel mese month.
   */
  public Map<String, Certification> getCertification(Person person, int year, int month) {
    return getCertification(person, year, month, Optional.absent());
  }

  /**
   * Crea la mappa con le info mensili del dipendente da inviare dalla sede indicata: nel mese
   * di un trasferimento ogni sede invia assenze, formazione e buoni pasto dei giorni di propria
   * afferenza e le competenze ad essa attribuite. Se la sede non è indicata si considera
   * l'intero mese.
   */
  public Map<String, Certification> getCertification(Person person, int year, int month,
      Optional<Office> office) {

    final LocalDate begin = new LocalDate(year, month, 1);
    final LocalDate end = begin.dayOfMonth().withMaximumValue();
    final Optional<Set<LocalDate>> officeDays = office.isPresent()
        && person.getOfficesInPeriod(begin, end).size() > 1
        ? Optional.of(person.getDaysInOffice(office.get(), begin, end)) : Optional.absent();

    Map<String, Certification> actualCertifications = Maps.newHashMap();
    actualCertifications = trainingHours(person, year, month, actualCertifications, officeDays);
    actualCertifications = absences(person, year, month, actualCertifications, officeDays);
    actualCertifications = competences(person, year, month, actualCertifications, office);
    actualCertifications = mealTicket(person, year, month, actualCertifications,
        officeDays.isPresent() ? office : Optional.absent());
    actualCertifications.values().forEach(c -> c.setOffice(office.orNull()));

    return actualCertifications;
  }

  /**
   * Crea la mappa con le info mensili per la lista dei dipendenti passati, limitate ai giorni di
   * afferenza e alle competenze della sede indicata.
   *
   * @param office la sede di cui si chiede la situazione
   * @param persons la lista dei dipendenti di cui cercare le informazioni
   * @param year l'anno di riferimento
   * @param month il mese di riferimento
   * @return la mappa contenente per ogni dipendente una mappa con le info su assenze,
   *     competenze, buoni pasto e ore di formazione dei dipendente person nell'anno year
   *     e nel mese month.
   */
  public Map<Person, Map<String, Certification>> getCertifications(
      Office office, List<Person> persons, int year, int month) {
    
    Map<Person, Map<String, Certification>> actualCertifications = Maps.newHashMap();
    //Popolare la mappa delle certifications di una persona con una mappa vuota, così
    //se nessuno dei metodi successi trova dati/competence per la persona comunque
    //la persona viene restituita
    populateEmptyCertifications(persons, actualCertifications);
    actualCertifications = trainingHours(office, persons, year, month, actualCertifications);
    //actualCertifications = absences(persons, year, month, actualCertifications);
    actualCertifications = competences(office, persons, year, month, actualCertifications);
    actualCertifications = mealTickets(office, persons, year, month, actualCertifications);

    return actualCertifications;
  }

  private void populateEmptyCertifications(
      List<Person> persons, Map<Person, Map<String, Certification>> actualCertifications) {
    persons.forEach(p -> {
      actualCertifications.put(p, Maps.newHashMap());
    });
  }

  /**
   * Produce le certification delle ore di formazione per la persona.
   *
   * @param persons persona
   * @param year anno
   * @param month mese
   * @return certificazioni (sotto forma di mappa)
   */
  private Map<String, Certification> trainingHours(Person person, int year, int month,
      Map<String, Certification> certifications, Optional<Set<LocalDate>> officeDays) {
    List<PersonMonthRecap> trainingHoursList = personMonthRecapDao
        .getPersonMonthRecapInYearOrWithMoreDetails(person, year,
            Optional.fromNullable(month), Optional.absent());
    for (PersonMonthRecap personMonthRecap : trainingHoursList) {
      if (officeDays.isPresent() && !officeDays.get().contains(personMonthRecap.getFromDate())) {
        continue;
      }
      // Nuova certificazione
      Certification certification = certificationByPersonMonthRecap(personMonthRecap);
      certifications.put(certification.aMapKey(), certification);
    }
    return certifications;
  }

  /**
   * Produce una mappa contenente per ogni persona le certification delle ore di
   * formazione della persona nel mese.
   *
   * @param persons la lista dei dipendenti di cui cercare le informazioni
   * @param year anno
   * @param month mese
   * @return certificazioni (sotto forma di mappa)
   */
  private Map<Person, Map<String, Certification>> trainingHours(
      Office office, List<Person> persons, int year, int month,
      Map<Person, Map<String, Certification>> certificationsMap) {

    Map<Person, List<PersonMonthRecap>> trainingHoursMap = 
        personMonthRecapDao.getPersonMonthRecaps(persons, year, month);

    trainingHoursMap.entrySet().forEach(es -> {
      Map<String, Certification> certificationMap = new HashMap<>();
      es.getValue().stream().filter(pmr -> office.equals(
          pmr.getPerson().getOfficeAtOrCurrent(pmr.getFromDate()))).forEach(pmr -> {
        Certification certification = certificationByPersonMonthRecap(pmr);
        certificationMap.put(certification.aMapKey(), certification);
      });
      certificationsMap.put(es.getKey(), certificationMap);
    });
    return certificationsMap;
  }

  /**
   * Costruisce l'oggetto Certification a partire dal PersonMonthRecap passato.
   */
  static Certification certificationByPersonMonthRecap(PersonMonthRecap personMonthRecap) {
    // Nuova certificazione
    Certification certification = new Certification();
    certification.setPerson(personMonthRecap.getPerson());
    certification.setYear(personMonthRecap.getYear());
    certification.setMonth(personMonthRecap.getMonth());
    certification.setCertificationType(CertificationType.FORMATION);
    certification.setContent(Certification
        .serializeTrainingHours(personMonthRecap.getFromDate().getDayOfMonth(),
            personMonthRecap.getToDate().getDayOfMonth(), personMonthRecap.getTrainingHours()));
    return certification;
  }

  /**
   * Produce le certification delle assenze per la persona.
   *
   * @param person persona
   * @param year anno
   * @param month mese
   * @return certificazioni (sotto forma di mappa)
   */
  private Map<String, Certification> absences(Person person, int year, int month,
      Map<String, Certification> certifications, Optional<Set<LocalDate>> officeDays) {

    List<Absence> absences = absenceDao
        .getAbsencesNotInternalUseInMonth(person, year, month);
    if (officeDays.isPresent()) {
      absences = absences.stream()
          .filter(a -> officeDays.get().contains(a.getPersonDay().getDate()))
          .collect(Collectors.toList());
    }
    if (absences.isEmpty()) {
      return certifications;
    }

    List<Certification> certificationList = byAbsences(absences);
    for (Certification c : certificationList) {
      certifications.put(c.aMapKey(), c);
    }

    return certifications;
  }

  
  /**
   * Produce una lista di Certification corrispondente alla lista delle assenze passate.
   */
  private List<Certification> byAbsences(List<Absence> absences) {
    List<Certification> certifications = Lists.newArrayList();

    Certification certification = null;
    LocalDate previousDate = null;
    String previousAbsenceCode = null;
    Integer dayBegin = null;

    for (Absence absence : absences) {
      //codici a uso interno li salto
      if (absence.getAbsenceType().isInternalUse()) {
        continue;
      }

      //Codice per attestati
      String absenceCodeToSend = absence.getAbsenceType().getCode().toUpperCase();
      if (absence.getAbsenceType().getCertificateCode() != null
          && !absence.getAbsenceType().getCertificateCode().trim().isEmpty()) {
        absenceCodeToSend = absence.getAbsenceType().getCertificateCode().toUpperCase();
      }

      // 1) Continua Assenza più giorni
      Integer dayEnd;
      if (previousDate != null && previousDate.plusDays(1).equals(absence.getPersonDay().getDate())
          && previousAbsenceCode.equals(absenceCodeToSend)) {
        dayEnd = absence.getPersonDay().getDate().getDayOfMonth();
        previousDate = absence.getPersonDay().getDate();
        certification.setContent(absenceCodeToSend + ";" + dayBegin + ";" + dayEnd);
        continue;
      }

      // 2) Fine Assenza più giorni
      if (previousDate != null) {

        certifications.add(certification);
        previousDate = null;
      }

      // 3) Nuova Assenza  
      dayBegin = absence.getPersonDay().getDate().getDayOfMonth();
      dayEnd = absence.getPersonDay().getDate().getDayOfMonth();
      previousDate = absence.getPersonDay().getDate();
      previousAbsenceCode = absenceCodeToSend;

      certification = new Certification();
      certification.setPerson(absence.getPersonDay().getPerson());
      certification.setYear(absence.getPersonDay().getDate().getYear());
      certification.setMonth(absence.getPersonDay().getDate().getMonthOfYear());
      certification.setCertificationType(CertificationType.ABSENCE);
      certification.setContent(Certification.serializeAbsences(absenceCodeToSend,
          dayBegin, dayEnd));
    }

    certifications.add(certification);

    return certifications;
  }

  /**
   * Metodo che compone la certificazione aggiungendo le competenze.
   *
   * @param person la persona di cui si cercano le competenze
   * @param year l'anno
   * @param month il mese
   * @param certifications le certificazioni già presenti
   * @return certificazione (sotto forma di mappa).
   */
  private Map<String, Certification> competences(Person person, int year, int month,
      Map<String, Certification> certifications, Optional<Office> office) {

    List<Competence> competences = competenceDao
        .getCompetenceInMonthForUploadSituation(person, year, month, 
            Optional.<CompetenceCodeGroup>absent());

    // senza sede, nel mese di un trasferimento lo stesso codice può essere assegnato da più sedi:
    // una sola riga con la somma
    final Map<CompetenceCode, Integer> values = new LinkedHashMap<>();
    for (Competence competence : competences) {
      if (office.isPresent()
          && !office.get().equals(competence.getAttributedOffice())) {
        continue;
      }
      values.merge(competence.getCompetenceCode(), competence.getValueApproved(), Integer::sum);
    }
    values.forEach((code, value) -> {
      Certification certification = byCompetence(person, year, month, code, value);
      certifications.put(certification.aMapKey(), certification);
    });

    return certifications;
  }

  private Map<Person, Map<String, Certification>> competences(
      Office office, List<Person> persons, int year, int month,
      final Map<Person, Map<String, Certification>> certifications) {

    Map<Person, List<Competence>> competencesMap = 
        competenceDao.competencesInMonth(persons, year, month);

    competencesMap.keySet().stream().forEach(person -> {
      competencesMap.get(person).stream()
          .filter(competence -> office.equals(competence.getAttributedOffice()))
          .forEach(competence -> {
        Certification certification = byCompetence(person, year, month,
            competence.getCompetenceCode(), competence.getValueApproved());
        certifications.get(person).put(certification.aMapKey(), certification);
      });
    });
    return certifications;
  }

  private static Certification byCompetence(Person person, int year, int month,
      CompetenceCode code, int value) {
    Certification certification = new Certification();
    certification.setPerson(person);
    certification.setYear(year);
    certification.setMonth(month);
    certification.setCertificationType(CertificationType.COMPETENCE);
    certification.setContent(Certification.serializeCompetences(code.getCode(), value));
    return certification;
  }

  /**
   * Produce la certificazione buoni pasto della persona.
   *
   * @param person persona
   * @param year anno
   * @param month mese
   * @return certification (sotto forma di mappa)
   */
  private Map<String, Certification> mealTicket(Person person, int year, int month,
      Map<String, Certification> certifications, Optional<Office> office) {

    Certification certification = new Certification();
    certification.setPerson(person);
    certification.setYear(year);
    certification.setMonth(month);
    certification.setCertificationType(CertificationType.MEAL);
    //Inserire qui il conteggio dei buoni pasto
    LocalDate begin = new LocalDate(year, month, 1);
    LocalDate end = begin.dayOfMonth().withMaximumValue();
    List<Contract> contractList = contractDao
        .getActiveContractsInPeriod(person, begin, Optional.of(end));
    YearMonth yearMonth = new YearMonth(year, month);
    int buoniCartacei = 0;
    int buoniElettronici = 0;
    for (Contract contract : contractList) {
      ContractMonthRecap monthRecap = contractMonthRecapDao
          .getContractMonthRecap(contract, yearMonth);
      if (monthRecap == null) {
        log.info("ContractMonthRecap non presente nel mese {}/{} per {} ( id = {} )",
            month, year, person.getFullname(), person.id);
      } else {
        MealTicketRecap recap = mealTicketService.create(contract).orNull();
        MealTicketComposition composition = mealTicketService
            .whichBlock(recap, monthRecap, contract);
        buoniCartacei = buoniCartacei + composition.paperyMealTicket;
        buoniElettronici = buoniElettronici + composition.electronicMealTicket;
      }
    }
    if (office.isPresent()) {
      // Nel mese del trasferimento la sede invia i buoni maturati nei giorni di sua afferenza:
      // la ripartizione tra cartacei ed elettronici segue quella dell'intero mese.
      final List<PersonDay> personDays =
          personDayDao.getPersonDayInPeriod(person, begin, Optional.of(end));
      final long monthTickets = personDays.stream().filter(PersonDay::isTicketAvailable).count();
      long before = 0;
      long officeTickets = 0;
      for (Office monthOffice : person.getOfficesInPeriod(begin, end)) {
        final Set<LocalDate> days = person.getDaysInOffice(monthOffice, begin, end);
        officeTickets = personDays.stream()
            .filter(pd -> pd.isTicketAvailable() && days.contains(pd.getDate())).count();
        if (monthOffice.equals(office.get())) {
          break;
        }
        before += officeTickets;
      }
      final int[] tickets =
          officeMealTickets(buoniCartacei, buoniElettronici, before, officeTickets, monthTickets);
      buoniCartacei = tickets[0];
      buoniElettronici = tickets[1];
    }
    certification.setContent(
        String.valueOf(buoniCartacei) + ";" + String.valueOf(buoniElettronici));
    log.trace("certification = {}, certification.key = {}", 
        certification, certification.aMapKey());

    certifications.put(certification.aMapKey(), certification);

    return certifications;
  }

  /**
   * La parte dei buoni pasto del mese che spetta ad una sede, in base ai buoni maturati nei suoi
   * giorni. Si arrotonda il totale progressivo delle sedi e non la singola parte, così la somma
   * delle parti è sempre uguale ai buoni del mese, sia cartacei sia elettronici.
   *
   * @param papery i buoni cartacei del mese
   * @param electronic i buoni elettronici del mese
   * @param before i buoni maturati nelle sedi precedenti del mese
   * @param inOffice i buoni maturati nella sede
   * @param inMonth i buoni maturati nel mese
   * @return i buoni cartacei e quelli elettronici della sede.
   */
  static int[] officeMealTickets(int papery, int electronic, long before, long inOffice,
      long inMonth) {
    final int total = papery + electronic;
    if (inMonth == 0 || total == 0) {
      return new int[] {0, 0};
    }
    final long totalBefore = Math.round((double) total * before / inMonth);
    final long totalAfter = Math.round((double) total * (before + inOffice) / inMonth);
    final long electronicBefore = Math.round((double) electronic * totalBefore / total);
    final long electronicAfter = Math.round((double) electronic * totalAfter / total);
    final long officeElectronic = electronicAfter - electronicBefore;
    return new int[] {
        (int) (totalAfter - totalBefore - officeElectronic), (int) officeElectronic};
  }

  /**
   * Lista dei buoni pasto consegnati in un intervallo temporale, odrinati per
   * data di consegna descrescente.
   */
  public static List<BlockMealTicket> getBlockMealTicketReceivedDeliveryDesc(
      List<MealTicket> deliveryOrderedDesc, DateInterval mealTicketInverval) {
    return MealTicketStaticUtility.getBlockMealTicketFromOrderedList(
        deliveryOrderedDesc,
        Optional.fromNullable(mealTicketInverval));
  }

  Map<Person, Map<String, Certification>> mealTickets(
      Office office, List<Person> persons, int year, int month,
      final Map<Person, Map<String, Certification>> certifications) {
    LocalDate begin = new LocalDate(year, month, 1);
    LocalDate end = begin.dayOfMonth().withMaximumValue();
    val mealTicketMap = mealTicketDao.getNumberOfMealTicketAccrued(persons, begin, end);
    // nel mese di un trasferimento solo i buoni maturati nei giorni della sede
    persons.stream().filter(p -> p.getOfficesInPeriod(begin, end).size() > 1).forEach(p -> {
      final Set<LocalDate> days = p.getDaysInOffice(office, begin, end);
      mealTicketMap.put(p, (int) personDayDao.getPersonDayInPeriod(p, begin, Optional.of(end))
          .stream().filter(pd -> pd.isTicketAvailable() && days.contains(pd.getDate())).count());
    });
    mealTicketMap.keySet().stream().forEach(person -> {
      Certification certification = new Certification();
      certification.setPerson(person);
      certification.setYear(year);
      certification.setMonth(month);
      certification.setCertificationType(CertificationType.MEAL);
      final java.util.Optional<Configuration> conf =
          office.getConfigurations().stream()
          .filter(configuration -> 
          configuration.getEpasParam() == EpasParam.MEAL_TICKET_BLOCK_TYPE).findFirst();
      int buoniCartacei = 0;
      int buoniElettronici = 0;
      if (conf.isPresent()) {
        BlockType blockType = null;
        try { 
          blockType = BlockType.valueOf(conf.get().getFieldValue()); 
        } catch (Exception e) {
          blockType = BlockType.electronic;
        }
        switch (blockType) {
          case electronic:
            buoniElettronici = mealTicketMap.get(person);
            break;
          case papery:
            buoniCartacei = mealTicketMap.get(person);
            break;
          default:
            //log.warn("Errore nel parsing dell'enumerato per il tipo di blocchetto. Verificare.");
            break;
        }
      }
      certification.setContent(
          String.valueOf(buoniCartacei) + ";" + String.valueOf(buoniElettronici));
      certifications.get(person).put(certification.aMapKey(), certification);
    });
    return certifications;
  }

}