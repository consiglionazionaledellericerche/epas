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

import com.google.common.base.Optional;
import common.injection.StaticInject;
import dao.CompetenceCodeDao;
import db.h2support.H2Examples;
import javax.inject.Inject;
import manager.configurations.ConfigurationManager;
import manager.configurations.EpasParam;
import models.CompetenceCode;
import models.Person;
import models.Role;
import org.joda.time.LocalDate;
import org.junit.Test;
import play.db.jpa.JPA;
import play.mvc.Http.Response;
import play.test.FunctionalTest;

/**
 * Test funzionali sulle form Competences.editCompetence e insertCompetence: anno e mese non
 * validi danno 400 invece di un errore 500, e insertCompetence mostra la stessa form di
 * editCompetence (issue #760).
 */
@StaticInject
public class CompetencesEditTest extends FunctionalTest {

  private static final LocalDate BEGIN_2026 = new LocalDate(2026, 1, 1);

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static CompetenceCodeDao competenceCodeDao;
  @Inject
  private static ConfigurationManager configurationManager;

  @Test
  public void editCompetenceWithInvalidMonthIsBadRequest() {
    assertStatus(400, GET(url("editCompetence", "S1", 2026, 13)));
  }

  @Test
  public void editCompetenceWithInvalidYearIsBadRequest() {
    assertStatus(400, GET(url("editCompetence", "S2", Integer.MAX_VALUE, 3)));
  }

  @Test
  public void insertCompetenceWithInvalidMonthIsBadRequest() {
    assertStatus(400, GET(url("insertCompetence", "S1", 2026, 0)));
  }

  @Test
  public void insertCompetenceWithInvalidYearIsBadRequest() {
    assertStatus(400, GET(url("insertCompetence", "S2", 99999, 3)));
  }

  @Test
  public void editCompetenceS2ShowsForm() {
    Response response = GET(url("editCompetence", "S2", 2026, 3));
    assertIsOk(response);
    assertTrue(getContent(response).contains("Tempo per straordinari festivi abilitabile"));
  }

  @Test
  public void insertCompetenceS1ShowsForm() {
    Response response = GET(url("insertCompetence", "S1", 2026, 3));
    assertIsOk(response);
    assertTrue(getContent(response).contains("name=\"competence.competenceCode.id\""));
  }

  @Test
  public void insertCompetenceS2ShowsForm() {
    Response response = GET(url("insertCompetence", "S2", 2026, 3));
    assertIsOk(response);
    assertTrue(getContent(response).contains("Tempo per straordinari festivi abilitabile"));
  }

  /**
   * Prepara una persona e un amministratore del personale della sua sede, fa login e
   * restituisce l'url dell'azione richiesta.
   */
  private String url(String action, String code, int year, int month) {
    CompetenceCode competenceCode = competenceCodeDao.getCompetenceCodeByCode(code);
    Person person = h2Examples.activeNormalEmployee(BEGIN_2026);
    // Con il limite annuale disabilitato la form non legge il gruppo del codice, che nei
    // dati di test non è valorizzato.
    configurationManager.updateBoolean(EpasParam.DISABLE_OVERTIME_LIMIT, person, true,
        Optional.absent(), Optional.absent(), true);
    String username = h2Examples
        .userWithOfficeRole(person.getOffice(), Role.PERSONNEL_ADMIN).getUsername();
    JPA.em().getTransaction().commit();
    JPA.em().getTransaction().begin();
    POST("/login?username=" + username + "&password=" + H2Examples.DEFAULT_PASSWORD);
    String codeParam = action.equals("insertCompetence") ? "competenceId" : "competenceCodeId";
    return String.format("/competences/%s?personId=%s&%s=%s&year=%s&month=%s",
        action, person.id, codeParam, competenceCode.id, year, month);
  }
}
