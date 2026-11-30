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
import dao.CompetenceCodeDao;
import db.h2support.H2Examples;
import java.util.HashMap;
import java.util.Map;
import javax.inject.Inject;
import models.Competence;
import models.CompetenceCode;
import models.CompetenceCodeGroup;
import models.Person;
import models.Role;
import models.enumerate.LimitType;
import models.enumerate.LimitUnit;
import org.joda.time.LocalDate;
import org.junit.Test;
import play.db.jpa.JPA;
import play.mvc.Http.Response;
import play.mvc.Router;
import play.test.FunctionalTest;

/**
 * Test funzionali su Competences.saveCompetence quando la competenza non supera la
 * validazione: la form deve essere ripresentata con il messaggio di errore (400) e con
 * gli stessi dati di editCompetence, senza errori 500 (issue #748).
 */
@StaticInject
public class CompetencesSaveTest extends FunctionalTest {

  private static final LocalDate BEGIN_2026 = new LocalDate(2026, 1, 1);

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static CompetenceCodeDao competenceCodeDao;

  /**
   * Salvataggio di una S2 non abilitata per la persona: risposta 400 con il messaggio di
   * validazione e i suggerimenti sul tempo lavorato nei festivi, non NullPointerException.
   */
  @Test
  public void invalidS2CompetenceShowsValidationError() {
    Response response = saveNotEnabledCompetence("S2");
    assertStatus(400, response);
    String content = getContent(response);
    assertTrue(content.contains("Competenza non abilitata nell"));
    assertTrue(content.contains("Tempo per straordinari festivi abilitabile"));
  }

  /**
   * Salvataggio di una S1 non abilitata per la persona: risposta 400 con il messaggio di
   * validazione e la form ripresentata con anno e mese della competenza.
   */
  @Test
  public void invalidS1CompetenceShowsValidationError() {
    Response response = saveNotEnabledCompetence("S1");
    assertStatus(400, response);
    String content = getContent(response);
    assertTrue(content.contains("Competenza non abilitata nell"));
    assertTrue(content.contains("Massimo annuale per persona"));
    assertTrue(content.contains(
        "value=\"" + LocalDate.now().getMonthOfYear() + "\" name=\"competence.month\""));
    assertTrue(content.contains(
        "value=\"" + LocalDate.now().getYear() + "\" name=\"competence.year\""));
  }

  private Response saveNotEnabledCompetence(String code) {
    CompetenceCode competenceCode = overtimeCode(code);
    Person person = h2Examples.activeNormalEmployee(BEGIN_2026);
    String username = h2Examples
        .userWithOfficeRole(person.getOffice(), Role.PERSONNEL_ADMIN).getUsername();
    commit();

    login(username);
    LocalDate today = LocalDate.now();
    Map<String, String> params = new HashMap<>();
    params.put("officeId", person.getOffice().id.toString());
    params.put("personId", person.id.toString());
    params.put("valueApproved", "5");
    params.put("competence.month", String.valueOf(today.getMonthOfYear()));
    params.put("competence.year", String.valueOf(today.getYear()));
    params.put("competence.person.id", person.id.toString());
    params.put("competence.competenceCode.id", competenceCode.id.toString());
    Response response = POST(Router.reverse("Competences.saveCompetence").url, params);
    JPA.em().clear();
    assertEquals(0, Competence.count("person.id = ?1", person.id));
    return response;
  }

  /**
   * Il codice di straordinario dei dati di test, associato al gruppo degli straordinari
   * con il limite annuale mostrato dalla form.
   */
  private CompetenceCode overtimeCode(String code) {
    CompetenceCode competenceCode = competenceCodeDao.getCompetenceCodeByCode(code);
    if (competenceCode.getCompetenceCodeGroup() == null) {
      CompetenceCodeGroup group = CompetenceCodeGroup.find("byLabel", "Straordinari").first();
      if (group == null) {
        group = new CompetenceCodeGroup();
        group.setLabel("Straordinari");
        group.setLimitType(LimitType.yearly);
        group.setLimitValue(200);
        group.setLimitUnit(LimitUnit.hours);
        group.save();
      }
      competenceCode.setCompetenceCodeGroup(group);
      competenceCode.setLimitType(LimitType.yearly);
      competenceCode.setLimitValue(200);
      competenceCode.setLimitUnit(LimitUnit.hours);
      competenceCode.save();
    }
    return competenceCode;
  }

  private void commit() {
    JPA.em().getTransaction().commit();
    JPA.em().getTransaction().begin();
  }

  private void login(String username) {
    POST("/login?username=" + username + "&password=" + H2Examples.DEFAULT_PASSWORD);
  }
}
