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

package common.security;

import java.lang.reflect.Method;
import java.util.Arrays;
import org.junit.Test;
import play.Play;
import play.test.UnitTest;

/**
 * Azioni che modificano dati annotate con PostOnly ed esportazioni di sola lettura che non
 * devono esserlo, segnalate dalla review della #651.
 */
public class PostOnlyActionsTest extends UnitTest {

  @Test
  public void actionsThatModifyDataArePostOnly() {
    assertPostOnly("controllers.Certifications", "process", true);
    assertPostOnly("controllers.Certifications", "processAll", true);
    assertPostOnly("controllers.Competences", "linkTimeTableToShift", true);
    assertPostOnly("controllers.AbsenceGroups", "consistencyCleans", true);
    for (String action : new String[] {"fixAll", "reset92H", "normalizationReperibilities",
        "normalizationShifts", "applyBonusAllOffices", "updateAllOfficeConfigurations",
        "updatePeopleConfigurations", "convertVacations", "normalizeMealTicketTime",
        "checkWeeklyWorkingTime", "shiftPastVacationDate", "fixagile"}) {
      assertPostOnly("controllers.Administration", action, true);
    }
  }

  @Test
  public void readOnlyExportsAreNotPostOnly() {
    assertPostOnly("controllers.Charts", "export", false);
    assertPostOnly("controllers.Charts", "exportDataSituation", false);
    assertPostOnly("controllers.UploadSituation", "computeCreateFile", false);
    assertPostOnly("controllers.Reperibility", "exportMonthAsPDF", false);
  }

  private static void assertPostOnly(String controller, String action, boolean expected) {
    Class<?> type = Play.classloader.getClassIgnoreCase(controller);
    assertNotNull(controller, type);
    Method method = Arrays.stream(type.getMethods())
        .filter(m -> m.getName().equals(action)).findFirst().orElse(null);
    assertNotNull(controller + "." + action, method);
    assertEquals(controller + "." + action, expected,
        method.isAnnotationPresent(PostOnly.class));
  }
}
