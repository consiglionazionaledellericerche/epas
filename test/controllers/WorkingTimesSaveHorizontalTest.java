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
import db.h2support.H2Examples;
import java.util.HashMap;
import java.util.Map;
import javax.inject.Inject;
import models.Office;
import models.Role;
import models.WorkingTimeType;
import org.joda.time.LocalDate;
import org.junit.Test;
import play.db.jpa.JPA;
import play.mvc.Http.Response;
import play.mvc.Router;
import play.test.FunctionalTest;

/**
 * Test funzionali su WorkingTimes.saveHorizontal quando l'orario non supera la
 * validazione: la form deve essere ripresentata con gli errori (400), non con un errore
 * 500 del template che legge il parametro generale sul tempo per il buono pasto.
 */
@StaticInject
public class WorkingTimesSaveHorizontalTest extends FunctionalTest {

  private static final String NAME = "Orario e2e non valido";
  private static final String EXTERNAL_ID = "EXT-WT-1";

  @Inject
  private static H2Examples h2Examples;

  /**
   * Un orario con un'ora di lavoro non valida: 400 con la form ripresentata, compreso
   * l'identificativo esterno, e nessun orario salvato.
   */
  @Test
  public void invalidHorizontalWorkingTimeShowsValidationError() {
    Office office = h2Examples.activeNormalEmployee(new LocalDate(2026, 1, 1)).getOffice();
    String username = h2Examples.userWithOfficeRole(office, Role.PERSONNEL_ADMIN).getUsername();
    commit();

    POST("/login?username=" + username + "&password=" + H2Examples.DEFAULT_PASSWORD);
    Map<String, String> params = new HashMap<>();
    params.put("office.id", office.id.toString());
    params.put("horizontalPattern.name", NAME);
    params.put("horizontalPattern.externalId", EXTERNAL_ID);
    // @Min(1): l'orario non supera la validazione
    params.put("horizontalPattern.workingTimeHour", "0");
    Response response = POST(Router.reverse("WorkingTimes.saveHorizontal").url, params);

    assertStatus(400, response);
    String content = getContent(response);
    assertTrue(content.contains("name=\"horizontalPattern.externalId\" value=\"" + EXTERNAL_ID
        + "\""));
    JPA.em().clear();
    assertEquals(0, WorkingTimeType.count("description = ?1", NAME));
  }

  private void commit() {
    JPA.em().getTransaction().commit();
    JPA.em().getTransaction().begin();
  }
}
