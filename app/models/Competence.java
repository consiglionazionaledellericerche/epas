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

import java.math.BigDecimal;
import javax.persistence.Entity;
import javax.persistence.ManyToOne;
import javax.persistence.PrePersist;
import javax.persistence.PreUpdate;
import javax.persistence.Table;
import javax.persistence.Transient;
import javax.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;
import models.base.BaseModel;
import org.hibernate.envers.Audited;
import org.joda.time.LocalDate;
import play.data.validation.Required;


/**
 * Tabella delle competenze relative alla persona in cui sono memorizzate le competenze in
 * determinate date (espresse attraverso due interi, uno relativo all'anno e uno relativo al mese
 * con relative descrizioni e valori.
 *
 * @author Dario Tagliaferri
 * @author Arianna Del Soldato
 */
@Getter
@Setter
@Entity
@Table(name = "competences")
@Audited
public class Competence extends BaseModel {

  private static final long serialVersionUID = -36737525666037452L;

  @ManyToOne
  private Person person;

  /**
   * La sede a cui è attribuita la competenza e che la invia ad Attestati. Nel mese di un
   * trasferimento la stessa competenza può essere presente per entrambe le sedi.
   */
  @ManyToOne
  private Office office;

  @NotNull
  @Required
  @ManyToOne
  private CompetenceCode competenceCode;

  private int year;

  private int month;

  private BigDecimal valueRequested = BigDecimal.ZERO;

  private Integer exceededMins;

  private int valueApproved;


  private String reason;


  /**
   * Costruttore.
   *
   * @param person la persona
   * @param competenceCode il codice di competenza
   * @param year l'anno
   * @param month il mese
   */
  public Competence(
      Person person, CompetenceCode competenceCode, int year, int month) {
    this.person = person;
    this.competenceCode = competenceCode;
    this.year = year;
    this.month = month;
  }

  /**
   * Costruttore.
   *
   * @param person la persona
   * @param competenceCode il codice di competenza
   * @param year l'anno
   * @param month il mese
   * @param value la quantità
   * @param reason la motivazione
   */
  public Competence(
      Person person, CompetenceCode competenceCode, int year, int month, int value, String reason) {
    this.person = person;
    this.competenceCode = competenceCode;
    this.year = year;
    this.month = month;
    valueApproved = value;
    this.reason = reason;
  }

  /**
   * Costruttore vuoto.
   */
  public Competence() {
  }

  @Override
  public String toString() {
    return String.format("Competenza %s nel mese %s-%s per %s: %s", competenceCode, month, year,
        person, valueApproved);
  }


  /**
   * La sede a cui è attribuita la competenza o, per quelle senza sede, la sede di afferenza della
   * persona alla fine del mese.
   */
  @Transient
  public Office getAttributedOffice() {
    return office != null ? office : person.getOfficeAtOrCurrent(
        new LocalDate(year, month, 1).dayOfMonth().withMaximumValue());
  }

  /**
   * Se non indicata, la competenza è attribuita alla sede di afferenza alla fine del mese.
   */
  @PrePersist
  @PreUpdate
  private void defaultOffice() {
    if (office == null && person != null) {
      office = person.getOfficeAtOrCurrent(
          new LocalDate(year, month, 1).dayOfMonth().withMaximumValue());
    }
  }
}
