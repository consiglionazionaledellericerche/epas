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

package controllers;

import common.injection.StaticInject;
import dao.absences.AbsenceComponentDao;
import db.h2support.H2Examples;
import java.util.Iterator;
import javax.inject.Inject;
import manager.configurations.EpasParam;
import manager.services.absences.AbsenceService;
import models.Person;
import models.PersonConfiguration;
import models.Role;
import models.User;
import models.absences.definitions.DefaultGroup;
import org.joda.time.DateTimeConstants;
import org.joda.time.LocalDate;
import org.junit.Test;
import play.db.jpa.JPA;
import play.mvc.Http.Response;
import play.test.FunctionalTest;

/**
 * Un amministratore apre l'inserimento assenze di un dipendente senza configurazioni valide per
 * ENABLE_632_CODE ed ENABLE_633_CODE: la form si apre senza i codici 632 e 633, invece di un
 * errore 500 (#842).
 */
@StaticInject
public class AbsenceGroupsMissingConfigurationTest extends FunctionalTest {

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static AbsenceService absenceService;
  @Inject
  private static AbsenceComponentDao absenceComponentDao;

  @Test
  public void adminOpensInsertFormForPersonWithoutRareDiseasesConfiguration() {
    absenceService.enumInitializator();
    Person employee = h2Examples.activeNormalEmployee(new LocalDate(2026, 1, 1));
    Iterator<PersonConfiguration> configurations = employee.getPersonConfigurations().iterator();
    while (configurations.hasNext()) {
      PersonConfiguration configuration = configurations.next();
      if (configuration.getEpasParam() == EpasParam.ENABLE_632_CODE
          || configuration.getEpasParam() == EpasParam.ENABLE_633_CODE) {
        configurations.remove();
        configuration.delete();
      }
    }
    User admin = h2Examples.userWithOfficeRole(employee.getOffice(), Role.PERSONNEL_ADMIN);
    JPA.em().getTransaction().commit();
    JPA.em().getTransaction().begin();

    POST("/login?username=" + admin.getUsername() + "&password=" + H2Examples.DEFAULT_PASSWORD);
    Response response = GET("/absencegroups/insert?personId=" + employee.id + "&from="
        + lastWorkingDay().toString("dd/MM/yyyy"));
    assertStatus(200, response);
    // solo la select dei gruppi: gli id dei tipi assenza possono coincidere
    String content = getContent(response);
    content = content.substring(content.indexOf("name=\"groupAbsenceType.id\""));
    content = content.substring(0, content.indexOf("</select>"));
    assertFalse(content.contains(option(DefaultGroup.G_632)));
    assertFalse(content.contains(option(DefaultGroup.G_633)));
  }

  private String option(DefaultGroup group) {
    return "<option value=\""
        + absenceComponentDao.groupAbsenceTypeByName(group.name()).get().id + "\"";
  }

  private LocalDate lastWorkingDay() {
    LocalDate date = LocalDate.now().minusDays(1);
    while (date.getDayOfWeek() > DateTimeConstants.FRIDAY) {
      date = date.minusDays(1);
    }
    return date;
  }
}
