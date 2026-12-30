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

package db.h2support.base;

import com.google.common.collect.ImmutableList;
import java.util.List;

public class WorkingTimeTypeDefinitions {

  public static Integer ONE_HOUR = 60;
  public static Integer TWO_HOUR = 120;
  public static Integer THREE_HOUR = 180;
  public static Integer FOUR_HOUR = 240;
  public static Integer FIVE_HOUR = 300;
  public static Integer SIX_HOUR = 360;
  public static Integer SEVEN_HOUR = 420;

  public enum WorkingDayDefinition {

    Normal_1(1, 432, false, 360, 30, null, null),
    Normal_2(2, 432, false, 360, 30, null, null),
    Normal_3(3, 432, false, 360, 30, null, null),
    Normal_4(4, 432, false, 360, 30, null, null),
    Normal_5(5, 432, false, 360, 30, null, null),
    Normal_6(6, 0, true, 0, 0, null, null),
    Normal_7(7, 0, true, 0, 0, null, null),
    
    PartTime50_1(1, 216, false, 360, 30, null, null),
    PartTime50_2(2, 216, false, 360, 30, null, null),
    PartTime50_3(3, 216, false, 360, 30, null, null),
    PartTime50_4(4, 216, false, 360, 30, null, null),
    PartTime50_5(5, 216, false, 360, 30, null, null),
    PartTime50_6(6, 0, true, 0, 0, null, null),
    PartTime50_7(7, 0, true, 0, 0, null, null),

    // Part time orizzontale al 90%: 6 ore e 29 dal lunedì al venerdì
    PartTime90_1(1, 389, false, 360, 30, null, null),
    PartTime90_2(2, 389, false, 360, 30, null, null),
    PartTime90_3(3, 389, false, 360, 30, null, null),
    PartTime90_4(4, 389, false, 360, 30, null, null),
    PartTime90_5(5, 389, false, 360, 30, null, null),
    PartTime90_6(6, 0, true, 0, 0, null, null),
    PartTime90_7(7, 0, true, 0, 0, null, null),

    // Part time verticale: lavorativi solo lunedì, martedì e mercoledì
    VerticalPartTime60_1(1, 432, false, 360, 30, null, null),
    VerticalPartTime60_2(2, 432, false, 360, 30, null, null),
    VerticalPartTime60_3(3, 432, false, 360, 30, null, null),
    VerticalPartTime60_4(4, 0, true, 0, 0, null, null),
    VerticalPartTime60_5(5, 0, true, 0, 0, null, null),
    VerticalPartTime60_6(6, 0, true, 0, 0, null, null),
    VerticalPartTime60_7(7, 0, true, 0, 0, null, null),

    // Allattamento: 5 ore e 12 dal lunedì al venerdì, come l'orario predefinito
    Allattamento_1(1, 312, false, 360, 30, null, null),
    Allattamento_2(2, 312, false, 360, 30, null, null),
    Allattamento_3(3, 312, false, 360, 30, null, null),
    Allattamento_4(4, 312, false, 360, 30, null, null),
    Allattamento_5(5, 312, false, 360, 30, null, null),
    Allattamento_6(6, 0, true, 0, 0, null, null),
    Allattamento_7(7, 0, true, 0, 0, null, null);

    public Integer dayOfWeek;
    public Integer workingTime;
    public boolean holiday;
    public Integer mealTicketTime;
    public Integer breakTicketTime;
    public Integer ticketAfternoonThreshold;
    public Integer ticketAfternoonWorkingTime;

    private WorkingDayDefinition(Integer dayOfWeek, Integer workingTime, 
        boolean holiday, Integer mealTicketTime, Integer breakTicketTime, 
        Integer ticketAfternoonThreshold, Integer ticketAfternoonWorkingTime) {
      this.dayOfWeek = dayOfWeek;
      this.workingTime = workingTime;
      this.holiday = holiday;
      this.mealTicketTime = mealTicketTime;
      this.breakTicketTime = breakTicketTime;
      this.ticketAfternoonThreshold = ticketAfternoonThreshold;
      this.ticketAfternoonWorkingTime = ticketAfternoonWorkingTime;
    }

  }

  public enum WorkingDefinition {

    Normal(true, 
        ImmutableList.of(WorkingDayDefinition.Normal_1, WorkingDayDefinition.Normal_2, 
            WorkingDayDefinition.Normal_3, WorkingDayDefinition.Normal_4,
            WorkingDayDefinition.Normal_5, WorkingDayDefinition.Normal_6, 
            WorkingDayDefinition.Normal_7)),
    
    PartTime50(true, 
        ImmutableList.of(WorkingDayDefinition.PartTime50_1, WorkingDayDefinition.PartTime50_2, 
            WorkingDayDefinition.PartTime50_3, WorkingDayDefinition.PartTime50_4,
            WorkingDayDefinition.PartTime50_5, WorkingDayDefinition.PartTime50_6, 
            WorkingDayDefinition.PartTime50_7)),

    PartTime90(true,
        ImmutableList.of(WorkingDayDefinition.PartTime90_1, WorkingDayDefinition.PartTime90_2,
            WorkingDayDefinition.PartTime90_3, WorkingDayDefinition.PartTime90_4,
            WorkingDayDefinition.PartTime90_5, WorkingDayDefinition.PartTime90_6,
            WorkingDayDefinition.PartTime90_7)),

    VerticalPartTime60(false,
        ImmutableList.of(WorkingDayDefinition.VerticalPartTime60_1,
            WorkingDayDefinition.VerticalPartTime60_2, WorkingDayDefinition.VerticalPartTime60_3,
            WorkingDayDefinition.VerticalPartTime60_4, WorkingDayDefinition.VerticalPartTime60_5,
            WorkingDayDefinition.VerticalPartTime60_6, WorkingDayDefinition.VerticalPartTime60_7)),

    // La descrizione dell'orario è il nome della definizione: contiene "Allatt" (#846)
    Allattamento(true,
        ImmutableList.of(WorkingDayDefinition.Allattamento_1, WorkingDayDefinition.Allattamento_2,
            WorkingDayDefinition.Allattamento_3, WorkingDayDefinition.Allattamento_4,
            WorkingDayDefinition.Allattamento_5, WorkingDayDefinition.Allattamento_6,
            WorkingDayDefinition.Allattamento_7));

    public boolean horizontal;
    public List<WorkingDayDefinition> orderedWorkingDayDefinition;

    private WorkingDefinition(boolean horizontal, 
        List<WorkingDayDefinition> orderedWorkingDayDefinition) {
      this.horizontal = horizontal;
      this.orderedWorkingDayDefinition = orderedWorkingDayDefinition;
    }
  }


}
