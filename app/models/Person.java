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

package models;

import com.google.common.base.Verify;
import com.google.common.collect.Lists;
import com.google.common.collect.Sets;
import common.security.PermissionsDataListener;
import helpers.validators.CodiceFiscaleCheck;
import helpers.validators.UniqueEppnCheck;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import javax.persistence.CascadeType;
import javax.persistence.Entity;
import javax.persistence.EntityListeners;
import javax.persistence.FetchType;
import javax.persistence.ManyToMany;
import javax.persistence.ManyToOne;
import javax.persistence.OneToMany;
import javax.persistence.OneToOne;
import javax.persistence.PrePersist;
import javax.persistence.PreRemove;
import javax.persistence.PreUpdate;
import javax.persistence.Table;
import javax.persistence.Transient;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import manager.configurations.EpasParam;
import models.absences.InitializationGroup;
import models.base.IPropertiesInPeriodOwner;
import models.base.IPropertyInPeriod;
import models.base.PeriodModel;
import models.enumerate.CertificationType;
import models.flows.Affiliation;
import models.flows.Group;
import org.hibernate.annotations.BatchSize;
import org.hibernate.envers.Audited;
import org.hibernate.envers.NotAudited;
import org.joda.time.LocalDate;
import org.joda.time.ReadablePartial;
import play.data.binding.NoBinding;
import play.data.validation.CheckWith;
import play.data.validation.Email;
import play.data.validation.Required;
import play.data.validation.Unique;

/**
 * Entity per le persone.
 *
 * @author Cristian Lucchesi
 */
@Getter
@Setter
@Slf4j
@EntityListeners(PermissionsDataListener.class)
@Entity
@Audited
@Table(name = "persons")
public class Person extends PeriodModel implements IPropertiesInPeriodOwner {

  /*
   * IMPORTANTE: relazione con user impostata a LAZY per non scaricare tutte le informazioni della
   * persona in fase di personDao.list. Necessaria comunque la join con le relazioni OneToOne.
   */

  private static final long serialVersionUID = -2293369685203872207L;

  private Long perseoId;

  @Required
  private String name;

  @Required
  private String surname;

  private String othersSurnames;

  @CheckWith(CodiceFiscaleCheck.class)
  private String fiscalCode;

  private LocalDate birthday;

  private String residence;

  @Email
  @Unique
  @Required
  private String email;

  @NoBinding
  @Setter(AccessLevel.NONE)
  @OneToOne(optional = false, fetch = FetchType.LAZY, 
      cascade = { CascadeType.MERGE, CascadeType.PERSIST})
  private User user;

  /**
   * Numero di matricola.
   */
  @Unique
  private String number;

  /**
   * id che questa persona aveva nel vecchio database.
   */
  private Long oldId;

  /**
   * Campo da usarsi in caso di autenticazione via shibboleth.
   */
  @CheckWith(UniqueEppnCheck.class)
  private String eppn;

  private String telephone;

  private String fax;

  private String mobile;

  private boolean wantEmail;

  /**
   * Le affiliazioni di una persona sono le appartenenze ai gruppi con percentuale
   * e date.
   */
  @OneToMany(mappedBy = "person")
  private List<Affiliation> affiliations = Lists.newArrayList();
  
  @OneToMany(mappedBy = "manager")
  private List<Group> groupsPeople = Lists.newArrayList();


  /**
   * relazione con i turni.
   */
  @OneToMany(mappedBy = "supervisor")
  private List<ShiftCategories> shiftCategories = Lists.newArrayList();

  @OneToMany(mappedBy = "supervisor")
  private List<PersonReperibilityType> reperibilityTypes = Lists.newArrayList();

  @BatchSize(size = 16)
  @Getter
  @NotAudited
  @OneToMany(mappedBy = "person", cascade = {CascadeType.REMOVE})
  private List<Contract> contracts = Lists.newArrayList();

  /**
   * relazione con la tabella dei figli del personale.
   */
  @OneToMany(mappedBy = "person", cascade = {CascadeType.REMOVE})
  private Set<PersonChildren> personChildren = Sets.newHashSet();

  /**
   * relazione con la nuova tabella dei person day.
   */
  @OneToMany(mappedBy = "person", cascade = {CascadeType.REMOVE})
  private List<PersonDay> personDays = Lists.newArrayList();

  @OneToMany(mappedBy = "person", cascade = {CascadeType.REMOVE})
  private List<CertificatedData> certificatedData = Lists.newArrayList();

  /**
   * Dati derivanti dall'invio col nuovo sistema degli attestati.
   */
  @OneToMany(mappedBy = "person")
  private List<Certification> certifications = Lists.newArrayList();

  @OneToMany(mappedBy = "admin")
  private List<MealTicket> mealTicketsAdmin = Lists.newArrayList();

  /**
   * relazione con la nuova tabella dei person_month.
   */
  @NotAudited
  @OneToMany(mappedBy = "person", cascade = {CascadeType.REMOVE})
  private List<PersonMonthRecap> personMonths = Lists.newArrayList();

  /**
   * relazione con la tabella Competence.
   */
  @NotAudited
  @OneToMany(mappedBy = "person", cascade = {CascadeType.REMOVE})
  private List<Competence> competences = Lists.newArrayList();

  @NotAudited
  @OneToMany(mappedBy = "person", cascade = {CascadeType.REMOVE})
  private Set<PersonCompetenceCodes> personCompetenceCodes = Sets.newHashSet();

  @OneToOne(mappedBy = "person")
  private PersonHourForOvertime personHourForOvertime;

  @OneToMany(mappedBy = "person", cascade = {CascadeType.REMOVE})
  private Set<PersonReperibility> reperibility = Sets.newHashSet();

  @NotAudited
  @OneToMany(mappedBy = "person", cascade = {CascadeType.REMOVE})
  private List<PersonShift> personShifts = Lists.newArrayList();

  @Getter
  @ManyToOne
  @Required
  private Qualification qualification;

  // letture in blocco: la sede corrente di ogni persona di un elenco deriva dalle afferenze
  @BatchSize(size = 16)
  @OneToMany(mappedBy = "person", cascade = {CascadeType.REMOVE})
  @NoBinding
  @Setter(AccessLevel.NONE)
  private List<PersonOffice> personOffices = Lists.newArrayList();

  @OneToMany(mappedBy = "person")
  private Set<MealTicketCard> mealTicketCards = Sets.newHashSet();
  
  @OneToMany(mappedBy = "person")
  private List<PersonOvertime> personOvertimes = Lists.newArrayList();


  /**
   * TODO: da rimuovere quando si userà lo storico per intercettare il cambio di sede per adesso è
   * popolato dal valore su perseo alla costruzione dell'oggetto.
   */
  @Transient
  private Long perseoOfficeId = null;

  
  /**
   * Sono stati implementati i metodi Equals e HashCode sulla classe Badge in modo che Se sono
   * presenti più badge per la persona che differiscono solo per il campo badgeReader venga
   * restituito un solo elemento (effettivamente per noi è lo stesso badge).Quindi person.badges non
   * restituisce i duplicati
   */
  @Getter
  @OneToMany(mappedBy = "person", cascade = {CascadeType.REMOVE})
  private Set<Badge> badges = Sets.newHashSet();

  /**
   * Le configurazioni della persona.
   */
  @OneToMany(mappedBy = "person", cascade = {CascadeType.REMOVE})
  private List<PersonConfiguration> personConfigurations = Lists.newArrayList();


  @ManyToMany(mappedBy = "managers")
  private List<ShiftCategories> categories = Lists.newArrayList();

  @ManyToMany(mappedBy = "managers")
  private List<PersonReperibilityType> reperibilities = Lists.newArrayList();

  @OneToMany(mappedBy = "person", fetch = FetchType.LAZY)
  private Set<InitializationGroup> initializationGroups;
  
  @OneToMany(mappedBy = "person", fetch = FetchType.LAZY)
  private Set<TeleworkValidation> teleworkValidations;
  
  /**
   * Nuova relazione con la tabella di check giornaliero del green pass.
   */
  @OneToMany(mappedBy = "person", fetch = FetchType.LAZY)
  private Set<CheckGreenPass> checkGreenPass;

  @NotAudited
  private LocalDateTime updatedAt;

  public String getName() {
    return this.name;
  }

  public String getSurname() {
    return this.surname;
  }

  /**
   * Nome completo della persona.
   *
   * @return il nome completo.
   */
  public String getFullname() {
    return String.format("%s %s", surname, name);
  }


  public String fullName() {
    return getFullname();
  }

  @Override
  public String toString() {
    return getFullname();
  }

  /**
   * Ritorna l'ufficio cui la persona afferisce alla data odierna.
   * Se oggi la persona non ha un'afferenza attiva si considera l'ultima afferenza iniziata
   * e, in mancanza anche di questa, la prima afferenza futura.
   *
   * @return l'ufficio corrente della persona, null se la persona non ha afferenze.
   */
  @Transient
  public Office getOffice() {
    final LocalDate today = LocalDate.now();
    Office current = getOfficeAt(today);
    if (current != null) {
      return current;
    }
    Optional<PersonOffice> last = personOffices.stream()
        .filter(po -> !po.getBeginDate().isAfter(today))
        .max(Comparator.comparing(PersonOffice::getBeginDate));
    if (last.isPresent()) {
      return last.get().getOffice();
    }
    return personOffices.stream()
        .min(Comparator.comparing(PersonOffice::getBeginDate))
        .map(PersonOffice::getOffice).orElse(null);
  }

  /**
   * La sede di afferenza alla data indicata o, se in quella data la persona non afferisce a
   * nessuna sede, la sede corrente.
   */
  @Transient
  public Office getOfficeAtOrCurrent(LocalDate date) {
    final Office office = date == null ? null : getOfficeAt(date);
    return office != null ? office : getOffice();
  }

  /**
   * Le afferenze della persona che si sovrappongono all'intervallo indicato, ordinate per
   * data di inizio.
   *
   * @param begin inizio dell'intervallo
   * @param end fine dell'intervallo (null per intervallo aperto)
   * @return le afferenze nell'intervallo.
   */
  @Transient
  public List<PersonOffice> getPersonOfficesInPeriod(LocalDate begin, LocalDate end) {
    return personOffices.stream()
        .filter(po -> (end == null || !po.getBeginDate().isAfter(end))
            && (po.getEndDate() == null || !po.getEndDate().isBefore(begin)))
        .sorted(Comparator.comparing(PersonOffice::getBeginDate))
        .collect(Collectors.toList());
  }

  /**
   * Le sedi a cui la persona ha afferito nell'intervallo indicato.
   */
  @Transient
  public List<Office> getOfficesInPeriod(LocalDate begin, LocalDate end) {
    return getPersonOfficesInPeriod(begin, end).stream()
        .map(PersonOffice::getOffice).distinct().collect(Collectors.toList());
  }

  /**
   * I giorni dell'intervallo [begin, end] in cui la persona afferiva alla sede indicata.
   */
  @Transient
  public Set<LocalDate> getDaysInOffice(Office office, LocalDate begin, LocalDate end) {
    final Set<LocalDate> days = Sets.newHashSet();
    for (PersonOffice po : getPersonOfficesInPeriod(begin, end)) {
      if (!po.getOffice().equals(office)) {
        continue;
      }
      LocalDate day = po.getBeginDate().isAfter(begin) ? po.getBeginDate() : begin;
      final LocalDate to = po.getEndDate() != null && po.getEndDate().isBefore(end)
          ? po.getEndDate() : end;
      for (; !day.isAfter(to); day = day.plusDays(1)) {
        days.add(day);
      }
    }
    return days;
  }

  /**
   * La sede dell'afferenza più vicina a un intervallo in cui la persona non afferisce a nessuna
   * sede: la prima afferenza che inizia dopo l'intervallo o, in mancanza, l'ultima terminata
   * prima. Non dipende dalla data odierna, quindi per un periodo passato resta la stessa anche
   * dopo i trasferimenti successivi.
   *
   * @param begin inizio dell'intervallo
   * @param end fine dell'intervallo
   * @return la sede più vicina, null se la persona non ha afferenze.
   */
  @Transient
  public Office getNearestOffice(LocalDate begin, LocalDate end) {
    Optional<PersonOffice> next = personOffices.stream()
        .filter(po -> po.getBeginDate().isAfter(end))
        .min(Comparator.comparing(PersonOffice::getBeginDate));
    if (next.isPresent()) {
      return next.get().getOffice();
    }
    return personOffices.stream()
        .filter(po -> po.getEndDate() != null && po.getEndDate().isBefore(begin))
        .max(Comparator.comparing(PersonOffice::getEndDate))
        .map(PersonOffice::getOffice).orElse(null);
  }

  /**
   * Verifica se la persona ha afferito alla sede in almeno un giorno dell'intervallo.
   */
  @Transient
  public boolean isInOfficeInPeriod(Office office, LocalDate begin, LocalDate end) {
    return getPersonOfficesInPeriod(begin, end).stream()
        .anyMatch(po -> po.getOffice().equals(office));
  }

  /**
   * Ritorna l'ufficio cui la persona afferisce alla data passata come parametro.
   *
   * @param date la data di riferimento
   * @return l'ufficio della persona alla data indicata, null se non presente.
   */
  @Transient
  public Office getOfficeAt(LocalDate date) {
    return personOffices.stream()
        .filter(po -> po.contains(date))
        .map(po -> po.getOffice())
        .findFirst()
        .orElse(null);
  }

  /**
   * Assegna alla persona la sede indicata a partire dalla data specificata.
   * L'eventuale afferenza in corso a quella data viene chiusa il giorno precedente, in modo
   * che non ci siano periodi sovrapposti; se invece esiste già un'afferenza che inizia
   * esattamente a quella data ne viene solo aggiornata la sede. Se dopo quella data inizia già
   * un'altra afferenza, la nuova termina il giorno precedente (o, se la sede è la stessa, si
   * anticipa l'inizio di quella esistente).
   * L'afferenza restituita non viene salvata: è compito del chiamante persisterla dopo aver
   * salvato la persona, perché la relazione non è in cascata sul salvataggio.
   *
   * @param office la sede in cui trasferire la persona
   * @param date la data di decorrenza dell'assegnazione
   * @return l'afferenza, creata o aggiornata, verso la sede indicata.
   */
  @Transient
  public PersonOffice changeOffice(Office office, LocalDate date) {
    Verify.verifyNotNull(office);
    Verify.verifyNotNull(date);
    for (PersonOffice personOffice : personOffices) {
      if (!personOffice.contains(date)) {
        continue;
      }
      if (office.equals(personOffice.getOffice())) {
        //La persona afferisce già a quella sede: non si spezza il periodo esistente.
        return personOffice;
      }
      if (personOffice.getBeginDate().isBefore(date)) {
        personOffice.setEndDate(date.minusDays(1));
      } else {
        //L'afferenza inizia alla data indicata: si corregge la sede.
        personOffice.setOffice(office);
        return personOffice;
      }
    }
    final Optional<PersonOffice> next = personOffices.stream()
        .filter(po -> po.getBeginDate().isAfter(date))
        .min(Comparator.comparing(PersonOffice::getBeginDate));
    if (next.isPresent() && office.equals(next.get().getOffice())) {
      next.get().setBeginDate(date);
      return next.get();
    }
    PersonOffice personOffice = new PersonOffice();
    personOffice.setPerson(this);
    personOffice.setOffice(office);
    personOffice.setBeginDate(date);
    if (next.isPresent()) {
      personOffice.setEndDate(next.get().getBeginDate().minusDays(1));
    }
    personOffices.add(personOffice);
    return personOffice;
  }

  /**
   * Anticipa alla data indicata la prima afferenza della persona, se inizia dopo: i giorni di un
   * contratto precedenti alla prima afferenza non sarebbero gestiti da nessuna sede. L'afferenza
   * non viene salvata.
   *
   * @return l'afferenza anticipata, vuoto se non serve.
   */
  @Transient
  public Optional<PersonOffice> extendFirstOffice(LocalDate date) {
    final Optional<PersonOffice> first = personOffices.stream()
        .min(Comparator.comparing(PersonOffice::getBeginDate));
    if (!first.isPresent() || !first.get().getBeginDate().isAfter(date)) {
      return Optional.empty();
    }
    first.get().setBeginDate(date);
    return first;
  }

  @Transient
  public Institute getInstitute() {
    Office currentOffice = getOffice();
    return currentOffice == null ? null : currentOffice.getInstitute();
  }
  
  /**
   * Lista dei gruppi di una persona alla data odierna.
   *
   * @return la lista dei gruppi a cui appartiente oggi una persona. 
   */
  @Transient
  public List<Group> getGroups() {
    return getGroups(java.time.LocalDate.now());
  }
  
  /**
   * Lista dei gruppi di una persona alla data indicata.
   *
   * @return la lista dei gruppi a cui appartiente una persona ad una data
   *     passata per parametro.
   */
  @Transient
  public List<Group> getGroups(java.time.LocalDate date) {
    return affiliations.stream()
        .filter(a -> a.getBeginDate().isBefore(date) 
            && (a.getEndDate() == null || a.getEndDate().isAfter(date)))
        .map(a -> a.getGroup()).collect(Collectors.toList());
  }
  
  @Override
  public Collection<IPropertyInPeriod> periods(Object type) {

    if (type.getClass().equals(EpasParam.class)) {
      return (Collection<IPropertyInPeriod>) filterConfigurations((EpasParam) type);
    }
    return null;
  }

  @Override
  public Collection<Object> types() {
    return Sets.newHashSet(Arrays.asList(EpasParam.values()));
  }

  /**
   * Filtra dalla lista di configurations le occorrenze del tipo epasParam.
   *
   * @param epasPersonParam filtro
   * @return insieme filtrato
   */
  private Set<IPropertyInPeriod> filterConfigurations(EpasParam epasPersonParam) {
    return personConfigurations.stream()
        .filter(conf -> conf.getEpasParam() == epasPersonParam).collect(Collectors.toSet());
  }

  @PreUpdate
  private void onUpdate() {
    this.updatedAt = LocalDateTime.now();
    if (user != null) {
      user.setSubjectId(eppn);
    }
  }

  @PrePersist
  private void onCreation() {
    // TODO meglio rendere non necessario questo barbatrucco...
    this.setBeginDate(
        org.joda.time.LocalDate.now().minusYears(1).withMonthOfYear(12).withDayOfMonth(31));
    this.updatedAt = LocalDateTime.now();
    if (user != null) {
      user.setSubjectId(eppn);
    }
  }

  @PreRemove
  private void onDelete() {
    this.getGroups().stream().forEach(g -> { 
      g.getAffiliations().stream().filter(a -> a.getPerson().equals(this)).forEach(a -> {
        a.delete();
        log.info("Rimossa associazione {} a gruppo {}", getFullname(), g.getName());
      });
    });
  }
  
  /**
   * Comparatore di persone per fullname e poi id.
   *
   * @return un Comparator che compara per fullname poi id.
   */
  public static Comparator<Person> personComparator() {
    return Comparator
        .comparing(
            Person::getFullname,
            Comparator.nullsFirst(String::compareTo))
        .thenComparing(
            Person::getId,
            Comparator.nullsFirst(Long::compareTo));
  }

  /**
   * Controlla il valore del parametro indicato.
   *
   * @param param Parametro di configurazione da controllare.
   * @param value valore atteso
   * @return true se la persona contiene il parametro di configurazione specificato con il valore
   *     indicato.
   */
  public boolean checkConf(EpasParam param, String value) {
    return personConfigurations.stream().filter(conf -> conf.getEpasParam() == param
        && conf.getFieldValue().equals(value)).findFirst().isPresent();
  }

  /**
   * Verifica se il mese passato come parametro è successivo all'ultimo mese inviato con gli
   * attestati.
   *
   * @param readablePartial La 'data' da verificare
   * @return true se la data passata come parametro è successiva all'ultimo mese sul quale sono
   *     stati inviati gli attestai per la persona interessata.
   */
  public boolean checkLastCertificationDate(final ReadablePartial readablePartial) {

    //Gli attestati relativi ai MEAL Ticket vengono ignorati perchè vengono 
    //salvati i Certification relativi su ePAS anche se non stati effettivamente inviati
    //ad attestati.
    final Optional<Certification> ultimo = certifications.stream()
        .filter(c -> c.getCertificationType() != CertificationType.MEAL)
        .max(Certification.comparator());
    if (ultimo.isPresent()) {
      return ultimo.get().getYearMonth().isBefore(readablePartial) 
          || ultimo.get().getAttestatiId() == null;
    }
    // Se non c'è nessun mese presente considero che la condizione sia sempre vera
    return true;
  }

  /**
   * Associazione tra le zone.
   *
   * @return la lista delle ZoneToZones associate ai badge della persona.
   */
  public List<ZoneToZones> getZones() {
    return badges.stream().<ZoneToZones>flatMap(b -> b.getBadgeReader().getZones().stream()
        .map(z -> z.getZoneLinkedAsMaster().stream().findAny().orElse(null)))
        .collect(Collectors.toList());
  }

  /**
   * Verifica se è un livello I-III.
   *
   * @return true se è un livello I-III, false altrimenti.
   */
  @Transient
  public boolean isTopQualification() {
    return qualification != null && qualification.isTopQualification();
  }
  
  @Transient
  public boolean isGroupManager() {
    return user.hasRoles(Role.GROUP_MANAGER);
  }
  
  @Transient
  public boolean isSeatSupervisor() {
    return user.hasRoles(Role.SEAT_SUPERVISOR);
  }

  public List<Person> getPersonsInCharge() {
    return groupsPeople.stream().flatMap(g -> g.getPeople().stream()).collect(Collectors.toList());
  }
  
  /**
   * Metodo che ritorna l'attuale card per buoni elettronici.
   *
   * @return l'attuale card per buoni elettronici.
   */
  @Transient
  public MealTicketCard actualMealTicketCard() {
    if (this.mealTicketCards.isEmpty()) {
      return null;
    }
    return mealTicketCards.stream().filter(mtc -> mtc.isActive()).findFirst().orElse(null);
  }
  
  /**
   * Metodo che ritorna la precedente card per buoni elettronici.
   *
   * @return la precedente card per buoni elettronici.
   */
  @Transient
  public MealTicketCard previousMealTicketCard() {
    if (!this.mealTicketCards.isEmpty() && actualMealTicketCard() == null) {
      return mealTicketCards.stream()
    		  .sorted((o1, o2) -> o2.getEndDate().compareTo(o1.getEndDate()))
          .filter(mtc -> !mtc.isActive()).findFirst().get();
    }
    return null;
  }
  
  /**
   * La somma delle ore assegnate di straordinario al dipendente nell'anno.
   * @param year l'anno di riferimento
   * @return la somma delle ore assegnate di straordinario al dipendente nell'anno.
   */
  @Transient
  public int totalOvertimeHourInYear(Integer year) {
    return this.getPersonOvertimes().stream().filter(po -> po.getYear().equals(year))
    		.mapToInt(po -> po.getNumberOfHours()).sum();
  }

  /**
   * Imposta l'utente della persona. Il campo non ha un setter: Play imposta dai parametri delle
   * richieste solo le proprietà con un setter, anche sui proxy Hibernate.
   *
   * @param user l'utente della persona
   */
  public void assignUser(User user) {
    this.user = user;
  }
}
