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

package models.absences;

import com.google.common.base.Optional;
import com.google.common.base.Strings;
import com.google.common.collect.Sets;
import it.cnr.iit.epas.DateInterval;
import java.util.Set;
import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.EnumType;
import javax.persistence.Enumerated;
import javax.persistence.FetchType;
import javax.persistence.JoinColumn;
import javax.persistence.ManyToOne;
import javax.persistence.OneToMany;
import javax.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import models.absences.definitions.DefaultGroup;
import models.base.BaseModel;
import org.hibernate.envers.Audited;
import org.joda.time.LocalDate;
import org.joda.time.Years;
import play.data.validation.Required;

/**
 * Tipologia di gruppo di assenze.
 */
@Getter
@Setter
@Audited
@Entity
@Table(name = "group_absence_types")
public class GroupAbsenceType extends BaseModel {

  private static final long serialVersionUID = 3290760775533091791L;
  
  public static final String EMPLOYEE_NAME = "EMPLOYEE";

  @Required
  @Column
  private String name;
  
  //Astensione facoltativa post partum 100% primo figlio 0-12 anni 30 giorni 
  @Required
  @Column
  private String description;

  //Se i gruppi sono concatenati e si vuole una unica etichetta (da assegnare alla radice)
  // Esempio Congedi primo figlio 100%, Congedi primo figlio 30% hanno una unica chainDescription
  @Column(name = "chain_description")
  private String chainDescription;
  
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "category_type_id")
  private CategoryGroupAbsenceType category;
  
  @Column
  private int priority;
  
  @Required
  @Getter
  @Column(name = "pattern")
  @Enumerated(EnumType.STRING)
  private GroupAbsenceTypePattern pattern;
  
  @Required
  @Getter
  @Column(name = "period_type")
  @Enumerated(EnumType.STRING)
  private PeriodType periodType;
  
  @Getter
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "takable_behaviour_id")
  private TakableAbsenceBehaviour takableAbsenceBehaviour;
  
  @Getter
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "complation_behaviour_id")
  private ComplationAbsenceBehaviour complationAbsenceBehaviour;
  
  @Getter
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "next_group_to_check_id")
  private GroupAbsenceType nextGroupToCheck;

  @OneToMany(mappedBy = "nextGroupToCheck", fetch = FetchType.LAZY)
  private Set<GroupAbsenceType> previousGroupChecked = Sets.newHashSet();

  @Column
  private boolean automatic = false;
  
  @Column
  private boolean initializable = false;
    
  /**
   * Label.
   *
   * @return label
   */
  public String getLabel() {
    return computeChainDescription();
  }
  
  /**
   * La stringa che rappresenta la catena cui appartiene il gruppo.
   *
   * @return chainDescription
   */
  public String computeChainDescription() {
    if (!Strings.isNullOrEmpty(this.chainDescription)) {
      return this.chainDescription;
    } else {
      return this.description;
    }
  }
  
  /**
   * Il primo gruppo della catena (quando ho un modo univoco di raggiungerlo).
   *
   * @return primo gruppo
   */
  public GroupAbsenceType firstOfChain() {
    if (this.previousGroupChecked.isEmpty()) {
      return this; 
    }
    if (this.previousGroupChecked.size() == 1) {
      return this.previousGroupChecked.iterator().next().firstOfChain();
    }
    return this;
  }
  
  /**
   * Enumerato che gestisce il tipo di periodo temporale.
   *
   * @author dario
   *
   */
  public enum PeriodType {
    
    always(0, null, null), year(0, null, null), month(0, null, null),
    child1_0_3(1, 0, 3), child1_0_6(1, 0, 6), child1_0_12(1, 0, 12), 
    child1_6_12(1, 6, 12), child1_3_12(1, 3, 12), child1_0_14(1, 0, 14),
    
    child2_0_3(2, 0, 3), child2_0_6(2, 0, 6), child2_0_12(2, 0, 12), child2_6_12(2, 6, 12), 
    child2_3_12(2, 3, 12), child2_0_14(2, 0, 14),
    
    child3_0_3(3, 0, 3), child3_0_6(3, 0, 6), child3_0_12(3, 0, 12), child3_6_12(3, 6, 12), 
    child3_3_12(3, 3, 12), child3_0_14(3, 0, 14),
    
    child4_0_3(4, 0, 3), child4_0_6(4, 0, 6), child4_0_12(4, 0, 12), child4_6_12(4, 6, 12), 
    child4_0_14(4, 0, 14), child4_3_12(4, 3, 12),
    
    child5_0_3(5, 0, 3), child5_0_6(5, 0, 6), child5_0_12(5, 0, 12), child5_6_12(5, 6, 12), 
    child5_0_14(5, 0, 14), child5_3_12(5, 3, 12),

    // Un periodo per ogni anno di vita del figlio (da un compleanno al successivo) dentro
    // la fascia di età: es. i limiti annuali della malattia figlio.
    child1_0_3_lifeyear(1, 0, 3, true), child1_3_14_lifeyear(1, 3, 14, true),
    child2_0_3_lifeyear(2, 0, 3, true), child2_3_14_lifeyear(2, 3, 14, true),
    child3_0_3_lifeyear(3, 0, 3, true), child3_3_14_lifeyear(3, 3, 14, true),
    child4_0_3_lifeyear(4, 0, 3, true), child4_3_14_lifeyear(4, 3, 14, true),
    child5_0_3_lifeyear(5, 0, 3, true), child5_3_14_lifeyear(5, 3, 14, true);

    public Integer childNumber;
    public Integer fromYear;
    public Integer toYear;
    public boolean lifeYear;
    
    PeriodType(Integer childNumber, Integer fromYear, Integer toYear) {
      this(childNumber, fromYear, toYear, false);
    }

    PeriodType(Integer childNumber, Integer fromYear, Integer toYear, boolean lifeYear) {
      this.childNumber = childNumber;
      this.fromYear = fromYear;
      this.toYear = toYear;
      this.lifeYear = lifeYear;
    }
    
    public boolean isChildPeriod() {
      return childNumber > 0;
    }
    
    public Integer getChildNumber() {
      return childNumber;
    }
    
    /**
     * L'intervallo figlio.
     *
     * @param birthDate data di nascita
     * @return intervallo
     */
    public DateInterval getChildInterval(LocalDate birthDate) {
      if (fromYear == null || toYear == null) {
        return null;
      }
      LocalDate from = birthDate.plusYears(fromYear);
      LocalDate to = birthDate.plusYears(toYear).minusDays(1);
      return new DateInterval(from, to);
    }

    /**
     * L'intervallo del periodo figlio che contiene la data. Per i periodi per anno di vita è
     * l'anno di vita del figlio che contiene la data (da un compleanno al giorno prima del
     * successivo), altrimenti l'intera fascia di età.
     *
     * @param birthDate data di nascita
     * @param date data da contenere, già dentro la fascia di età
     * @return intervallo
     */
    public DateInterval getChildPeriodInterval(LocalDate birthDate, LocalDate date) {
      if (!lifeYear) {
        return getChildInterval(birthDate);
      }
      int years = Years.yearsBetween(birthDate, date).getYears();
      // correzioni per i nati il 29 febbraio
      while (!birthDate.plusYears(years + 1).isAfter(date)) {
        years++;
      }
      while (birthDate.plusYears(years).isAfter(date)) {
        years--;
      }
      return new DateInterval(birthDate.plusYears(years),
          birthDate.plusYears(years + 1).minusDays(1));
    }
  }
  
  /**
   * Enumerato che determina la tipologia di gruppo (se gestito da un pattern).
   *
   * @author dario
   *
   */
  public enum GroupAbsenceTypePattern {
    simpleGrouping,              // semplice raggruppamento senza controlli o automatismi
    programmed,                  
    vacationsCnr,                // custom ferie cnr
    compensatoryRestCnr;         // custom riposi compensativi cnr
    
  }
  
  /**
   * Se esiste fra gli enumerati un corrispondente e se è correttamente modellato.
   *
   * @return absent se la tab non è presente in enum
   */
  public Optional<Boolean> matchEnum() {
    
    for (DefaultGroup defaultGroup : DefaultGroup.values()) {
      if (defaultGroup.name().equals(this.name)) {
        if (defaultGroup.description.equals(this.description) 
            && defaultGroup.chainDescription.equals(this.chainDescription)
            && defaultGroup.category.name().equals(this.category.getName())
            && defaultGroup.priority == this.priority
            && defaultGroup.pattern.equals(this.pattern)
            && defaultGroup.periodType.equals(this.periodType)
            && defaultGroup.takable.name().equals(this.takableAbsenceBehaviour.getName())
            && defaultGroup.automatic == this.automatic
            && defaultGroup.initializable == this.initializable) {
          //campi nullable complation
          if (defaultGroup.complation == null) {
            if (this.complationAbsenceBehaviour != null) {
              return Optional.of(false);
            }
          } else {
            if (this.complationAbsenceBehaviour == null 
                || !defaultGroup.complation.name()
                .equals(this.complationAbsenceBehaviour.getName())) {
              return Optional.of(false);
            }
          }
          //campi nullable next
          if (defaultGroup.nextGroupToCheck == null) {
            if (this.nextGroupToCheck != null) {
              return Optional.of(false);
            }
          } else {
            if (!defaultGroup.nextGroupToCheck.name().equals(this.nextGroupToCheck.name)) {
              return Optional.of(false);
            }
          }

          return Optional.of(true);
        } else {
          return Optional.of(false);
        }
      } 
    }
    return Optional.absent();
    
  }

  @Override
  public String toString() {
    return description;
  }
  
}
