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

package models;

import com.google.common.collect.Lists;
import com.google.common.collect.Sets;
import common.security.PermissionsDataListener;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import javax.persistence.CascadeType;
import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.EntityListeners;
import javax.persistence.FetchType;
import javax.persistence.ManyToOne;
import javax.persistence.OneToMany;
import javax.persistence.PrePersist;
import javax.persistence.PreUpdate;
import javax.persistence.Transient;
import javax.validation.constraints.NotNull;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import manager.configurations.EpasParam;
import models.base.IPropertiesInPeriodOwner;
import models.base.IPropertyInPeriod;
import models.base.PeriodModel;
import models.flows.Group;
import org.hibernate.envers.Audited;
import org.hibernate.envers.NotAudited;
import org.joda.time.LocalDate;
import play.data.binding.NoBinding;
import play.data.validation.Required;
import play.data.validation.Unique;


/**
 * Un ufficio.
 */
@Getter
@Setter
@EntityListeners(PermissionsDataListener.class)
@Entity
@Audited
public class Office extends PeriodModel implements IPropertiesInPeriodOwner {

  private static final long serialVersionUID = -8689432709728656660L;

  private Long perseoId;

  @Required
  @NotNull
  @Column(nullable = false)
  private String name;

  //Codice della sede, per esempio per la sede di Pisa è "044000"
  private String code;

  //sedeId, serve per l'invio degli attestati, per esempio per la sede di Pisa è "223400"
  @Required
  @Unique
  @NotNull
  private String codeId;

  private String address;

  private LocalDate joiningDate;

  @ManyToOne(fetch = FetchType.LAZY)
  private Institute institute;

  private boolean headQuarter = false;

  @OneToMany(mappedBy = "owner", cascade = {CascadeType.REMOVE})
  @NoBinding
  @Setter(AccessLevel.NONE)
  private List<User> users = Lists.newArrayList();

  @OneToMany(mappedBy = "office", cascade = {CascadeType.REMOVE})
  @NoBinding
  @Setter(AccessLevel.NONE)
  private List<BadgeSystem> badgeSystems = Lists.newArrayList();

  @OneToMany(mappedBy = "office")
  @NoBinding
  @Setter(AccessLevel.NONE)
  private List<PersonOffice> personOffices = Lists.newArrayList();

  @OneToMany(mappedBy = "office", cascade = {CascadeType.REMOVE})
  @NoBinding
  @Setter(AccessLevel.NONE)
  private List<Configuration> configurations = Lists.newArrayList();

  @OneToMany(mappedBy = "office", cascade = {CascadeType.REMOVE})
  @NoBinding
  @Setter(AccessLevel.NONE)
  private List<PersonReperibilityType> personReperibilityTypes = Lists.newArrayList();
  
  @OneToMany(mappedBy = "office", cascade = {CascadeType.REMOVE})
  @NoBinding
  @Setter(AccessLevel.NONE)
  private List<ShiftCategories> shiftCategories = Lists.newArrayList();

  
  @OneToMany(mappedBy = "office", cascade = {CascadeType.REMOVE})
  @NoBinding
  @Setter(AccessLevel.NONE)
  private List<UsersRolesOffices> usersRolesOffices = Lists.newArrayList();

  @OneToMany(mappedBy = "office", cascade = {CascadeType.REMOVE})
  @NoBinding
  @Setter(AccessLevel.NONE)
  private List<Group> groups = Lists.newArrayList();

  @NotAudited
  @OneToMany(mappedBy = "office")
  @NoBinding
  @Setter(AccessLevel.NONE)
  private List<WorkingTimeType> workingTimeType = Lists.newArrayList();

  @NotAudited
  @OneToMany(mappedBy = "office")
  @NoBinding
  @Setter(AccessLevel.NONE)
  private List<TimeSlot> timeSlots = Lists.newArrayList();

  @NotAudited
  @OneToMany(mappedBy = "office")
  @NoBinding
  @Setter(AccessLevel.NONE)
  private List<ShiftTimeTable> shiftTimeTable = Lists.newArrayList();

  @NotAudited
  @OneToMany(mappedBy = "office")
  @NoBinding
  @Setter(AccessLevel.NONE)
  private List<TotalOvertime> totalOvertimes = Lists.newArrayList();

  @NotAudited
  @OneToMany(mappedBy = "office")
  @NoBinding
  @Setter(AccessLevel.NONE)
  private List<Attachment> attachments = Lists.newArrayList();
  
  @NotAudited
  @OneToMany(mappedBy = "office")
  @NoBinding
  @Setter(AccessLevel.NONE)
  private List<MealTicket> tickets = Lists.newArrayList();

  @NotAudited
  private LocalDateTime updatedAt;

  @PreUpdate
  @PrePersist
  private void onUpdate() {
    this.updatedAt = LocalDateTime.now();
  }

  /**
   * Le persone la cui sede corrente (vedi {@link Person#getOffice()}) è questa sede.
   * Usato dalle regole dei permessi: solo la sede corrente gestisce la persona.
   */
  @Transient
  public List<Person> getPersons() {
    return personOffices.stream()
        .map(PersonOffice::getPerson).distinct()
        .filter(p -> this.equals(p.getOffice()))
        .collect(Collectors.toList());
  }

  /**
   * Le persone che afferiscono alla sede in un qualsiasi momento a partire dalla data indicata,
   * comprese quelle che nel frattempo sono state trasferite altrove: sono quelle da ricalcolare
   * quando cambia un parametro della sede da quella data.
   *
   * @param from la data da cui considerare le afferenze
   * @return le persone, senza ripetizioni.
   */
  @Transient
  public List<Person> getPersonsSince(LocalDate from) {
    return personOffices.stream()
        .filter(po -> po.getEndDate() == null || !po.getEndDate().isBefore(from))
        .map(PersonOffice::getPerson)
        .distinct()
        .collect(Collectors.toList());
  }

  /**
   * Verifica se questa è la sede corrente della persona indicata.
   *
   * @param target la persona (oggetto generico per l'uso nelle regole dei permessi)
   * @return true se target è una persona la cui sede corrente è questa sede.
   */
  @Transient
  public boolean isCurrentOfficeOf(Object target) {
    return target instanceof Person && this.equals(((Person) target).getOffice());
  }

  /**
   * Verifica se questa è la sede della persona indicata alla data di riferimento, o la sede
   * corrente se la data è nulla.
   */
  @Transient
  public boolean isOfficeOf(Object target, LocalDate date) {
    if (date == null) {
      return isCurrentOfficeOf(target);
    }
    return target instanceof Person && this.equals(((Person) target).getOfficeAt(date));
  }

  /**
   * Le persone che hanno afferito alla sede in almeno un giorno dell'intervallo.
   */
  @Transient
  public List<Person> getPersonsInPeriod(LocalDate begin, LocalDate end) {
    return personOffices.stream()
        .filter(po -> (end == null || !po.getBeginDate().isAfter(end))
            && (po.getEndDate() == null || !po.getEndDate().isBefore(begin)))
        .map(PersonOffice::getPerson).distinct()
        .collect(Collectors.toList());
  }

  @Transient
  private Boolean isEditable = null;

  public String getName() {
    return this.name;
  }

  @Override
  public String getLabel() {
    return this.name;
  }

  @Override
  public String toString() {
    return getLabel();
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
   * @param epasParam filtro
   * @return insieme filtrato
   */
  private Set<IPropertyInPeriod> filterConfigurations(EpasParam epasParam) {
    Set<IPropertyInPeriod> configurations = Sets.newHashSet();
    for (Configuration configuration : this.configurations) {
      if (configuration.getEpasParam().equals(epasParam)) {
        configurations.add(configuration);
      }
    }
    return configurations;
  }

  /**
   * True se l'ufficio contiene il parametro di configurazione con il valore indicato,
   * false altrimenti.
   *
   * @param param Parametro di configurazione da controllare.
   * @param value valore atteso
   * @return true se l'ufficio contiene il parametro di configurazione specificato con il valore
   *     indicato.
   */
  public boolean checkConf(EpasParam param, String value) {
    return configurations.stream().anyMatch(conf -> conf.getEpasParam() == param
        && conf.getFieldValue().equals(value));
  }

}