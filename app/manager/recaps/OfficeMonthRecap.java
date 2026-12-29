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

package manager.recaps;

import lombok.Builder;
import lombok.Value;
import models.ContractMonthRecap;
import models.Person;

/**
 * Il riepilogo del mese di un contratto visto da una sede. Nel mese di un trasferimento ore,
 * progressivo, riposi e straordinari riguardano solo i giorni di afferenza alla sede.
 */
@Value
@Builder
public class OfficeMonthRecap {

  private Person person;

  /**
   * Il riepilogo dell'intero mese del contratto, da cui leggere i residui.
   */
  private ContractMonthRecap contractRecap;

  /**
   * Se la sede vede solo una parte dei giorni del contratto nel mese: i residui del contratto
   * dipendono dall'intero mese e non vanno mostrati.
   */
  private boolean partial;

  private int progressivo;
  private int oreLavorate;
  private int recoveryDayUsed;
  private int straordinariMinutiS1;
  private int straordinariMinutiS2;
  private int straordinariMinutiS3;

  public int getStraordinarioMinuti() {
    return straordinariMinutiS1 + straordinariMinutiS2 + straordinariMinutiS3;
  }
}
