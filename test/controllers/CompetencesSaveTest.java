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
import java.util.HashMap;
import java.util.Map;
import javax.inject.Inject;
import manager.configurations.ConfigurationManager;
import manager.configurations.EpasParam;
import models.Competence;
import models.CompetenceCode;
import models.Office;
import models.Person;
import models.PersonOffice;
import models.Role;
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
  private static final LocalDate MONTH = new LocalDate(2026, 3, 1);

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static CompetenceCodeDao competenceCodeDao;
  @Inject
  private static ConfigurationManager configurationManager;

  /**
   * Salvataggio di una S2 non abilitata per la persona: risposta 400 con il messaggio di
   * validazione e i suggerimenti sul tempo lavorato nei festivi, non NullPointerException.
   */
  @Test
  public void invalidS2CompetenceShowsValidationError() {
    Response response = saveNotEnabledCompetence("S2", MONTH);
    assertStatus(400, response);
    String content = getContent(response);
    assertTrue(content.contains("Competenza non abilitata nell"));
    assertTrue(content.contains("Tempo per straordinari festivi abilitabile"));
    assertTrue(content.contains("disabilitato il limite delle 200 ore"));
  }

  /**
   * Salvataggio di una S1 non abilitata per la persona: risposta 400 con il messaggio di
   * validazione e la form ripresentata con anno e mese della competenza.
   */
  @Test
  public void invalidS1CompetenceShowsValidationError() {
    Response response = saveNotEnabledCompetence("S1", MONTH);
    assertStatus(400, response);
    String content = getContent(response);
    assertTrue(content.contains("Competenza non abilitata nell"));
    assertTrue(content.contains("disabilitato il limite delle 200 ore"));
    assertTrue(content.contains(
        "value=\"" + MONTH.getMonthOfYear() + "\" name=\"competence.month\""));
    assertTrue(content.contains(
        "value=\"" + MONTH.getYear() + "\" name=\"competence.year\""));
  }

  /**
   * Un anno non valido nella richiesta dà 400 e non un errore 500 nella preparazione
   * dei dati della form.
   */
  @Test
  public void invalidYearIsBadRequest() {
    assertStatus(400, saveNotEnabledCompetence("S1", Integer.MAX_VALUE, 3));
  }

  /**
   * Un mese non valido nella richiesta dà 400 e non un errore 500 nella preparazione
   * dei dati della form.
   */
  @Test
  public void invalidMonthIsBadRequest() {
    assertStatus(400, saveNotEnabledCompetence("S1", MONTH.getYear(), 13));
  }

  /**
   * L'operatore di una sede non può attribuire alla propria sede la competenza di una persona
   * che nel mese non vi afferiva, indicando la propria sede nella form.
   */
  @Test
  public void competenceOfForeignPersonCannotBeAssignedToOwnOffice() {
    CompetenceCode competenceCode = competenceCodeDao.getCompetenceCodeByCode("S1");
    Person foreign = h2Examples.activeNormalEmployee(BEGIN_2026);
    Office own = h2Examples.activeNormalEmployee(BEGIN_2026).getOffice();
    String username = h2Examples.userWithOfficeRole(own, Role.PERSONNEL_ADMIN).getUsername();
    commit();

    login(username);
    Map<String, String> params = new HashMap<>();
    params.put("valueApproved", "5");
    params.put("competence.month", String.valueOf(MONTH.getMonthOfYear()));
    params.put("competence.year", String.valueOf(MONTH.getYear()));
    params.put("competence.person.id", foreign.id.toString());
    params.put("competence.office.id", own.id.toString());
    params.put("competence.competenceCode.id", competenceCode.id.toString());
    assertStatus(403, POST(Router.reverse("Competences.saveCompetence").url, params));
    JPA.em().clear();
    assertEquals(0, Competence.count("person.id = ?1", foreign.id));
  }

  /**
   * Una competenza esistente di un'altra sede non si modifica indicando la propria sede nella
   * form.
   */
  @Test
  public void existingCompetenceOfOtherOfficeCannotBeTaken() {
    CompetenceCode competenceCode = competenceCodeDao.getCompetenceCodeByCode("S1");
    Person foreign = h2Examples.activeNormalEmployee(BEGIN_2026);
    Competence competence = new Competence(foreign, competenceCode,
        MONTH.getYear(), MONTH.getMonthOfYear());
    competence.setOffice(foreign.getOffice());
    competence.setValueApproved(3);
    competence.save();
    Office own = h2Examples.activeNormalEmployee(BEGIN_2026).getOffice();
    String username = h2Examples.userWithOfficeRole(own, Role.PERSONNEL_ADMIN).getUsername();
    commit();

    login(username);
    Map<String, String> params = new HashMap<>();
    params.put("valueApproved", "50");
    params.put("competence.id", competence.id.toString());
    params.put("competence.office.id", own.id.toString());
    assertStatus(403, POST(Router.reverse("Competences.saveCompetence").url, params));
    JPA.em().clear();
    Competence reloaded = Competence.findById(competence.id);
    assertEquals(3, reloaded.getValueApproved());
    assertEquals(foreign.getOffice().id, reloaded.getOffice().id);
  }

  /**
   * Nei mesi in cui la persona non ha afferenze (es. contratto iniziato prima della prima
   * afferenza) la competenza si salva sulla sede dell'afferenza più vicina, quella proposta
   * dalla form: si arriva alla validazione della competenza (400) e non a un rifiuto per la
   * sede (403).
   */
  @Test
  public void monthWithoutAffiliationUsesNearestAffiliation() {
    CompetenceCode competenceCode = competenceCodeDao.getCompetenceCodeByCode("S1");
    Person person = h2Examples.activeNormalEmployee(BEGIN_2026);
    configurationManager.updateBoolean(EpasParam.DISABLE_OVERTIME_LIMIT, person, true,
        Optional.absent(), Optional.absent(), true);
    for (PersonOffice personOffice : person.getPersonOffices()) {
      personOffice.setBeginDate(MONTH.plusMonths(3));
      personOffice.save();
    }
    Office office = person.getOffice();
    String username = h2Examples.userWithOfficeRole(office, Role.PERSONNEL_ADMIN).getUsername();
    commit();

    login(username);
    Map<String, String> params = new HashMap<>();
    params.put("valueApproved", "5");
    params.put("competence.month", String.valueOf(MONTH.getMonthOfYear()));
    params.put("competence.year", String.valueOf(MONTH.getYear()));
    params.put("competence.person.id", person.id.toString());
    params.put("competence.office.id", office.id.toString());
    params.put("competence.competenceCode.id", competenceCode.id.toString());
    assertStatus(400, POST(Router.reverse("Competences.saveCompetence").url, params));
  }

  /**
   * Dopo un trasferimento le competenze di un mese passato senza afferenze restano della sede
   * dell'afferenza più vicina a quel mese, non passano alla sede corrente.
   */
  @Test
  public void pastMonthWithoutAffiliationStaysWithNearestOffice() {
    CompetenceCode competenceCode = competenceCodeDao.getCompetenceCodeByCode("S1");
    Person person = h2Examples.activeNormalEmployee(BEGIN_2026);
    configurationManager.updateBoolean(EpasParam.DISABLE_OVERTIME_LIMIT, person, true,
        Optional.absent(), Optional.absent(), true);
    Office first = person.getOffice();
    for (PersonOffice personOffice : person.getPersonOffices()) {
      personOffice.setBeginDate(MONTH.plusMonths(3));
      personOffice.setEndDate(MONTH.plusMonths(6).minusDays(1));
      personOffice.save();
    }
    Office current = h2Examples.activeNormalEmployee(BEGIN_2026).getOffice();
    person.changeOffice(current, MONTH.plusMonths(6)).save();
    String firstAdmin =
        h2Examples.userWithOfficeRole(first, Role.PERSONNEL_ADMIN).getUsername();
    String currentAdmin =
        h2Examples.userWithOfficeRole(current, Role.PERSONNEL_ADMIN).getUsername();
    commit();

    Map<String, String> params = new HashMap<>();
    params.put("valueApproved", "5");
    params.put("competence.month", String.valueOf(MONTH.getMonthOfYear()));
    params.put("competence.year", String.valueOf(MONTH.getYear()));
    params.put("competence.person.id", person.id.toString());
    params.put("competence.competenceCode.id", competenceCode.id.toString());

    login(currentAdmin);
    params.put("competence.office.id", current.id.toString());
    assertStatus(403, POST(Router.reverse("Competences.saveCompetence").url, params));

    login(firstAdmin);
    params.put("competence.office.id", first.id.toString());
    assertStatus(400, POST(Router.reverse("Competences.saveCompetence").url, params));
  }

  /**
   * A una persona senza afferenze non si attribuiscono competenze indicando una sede nella
   * form.
   */
  @Test
  public void personWithoutAffiliationsIsForbidden() {
    CompetenceCode competenceCode = competenceCodeDao.getCompetenceCodeByCode("S1");
    Person person = h2Examples.activeNormalEmployee(BEGIN_2026);
    Office office = person.getOffice();
    PersonOffice.delete("person = ?1", person);
    String username = h2Examples.userWithOfficeRole(office, Role.PERSONNEL_ADMIN).getUsername();
    commit();

    login(username);
    Map<String, String> params = new HashMap<>();
    params.put("valueApproved", "5");
    params.put("competence.month", String.valueOf(MONTH.getMonthOfYear()));
    params.put("competence.year", String.valueOf(MONTH.getYear()));
    params.put("competence.person.id", person.id.toString());
    params.put("competence.office.id", office.id.toString());
    params.put("competence.competenceCode.id", competenceCode.id.toString());
    assertStatus(403, POST(Router.reverse("Competences.saveCompetence").url, params));
    JPA.em().clear();
    assertEquals(0, Competence.count("person.id = ?1", person.id));
  }

  private Response saveNotEnabledCompetence(String code, LocalDate month) {
    return saveNotEnabledCompetence(code, month.getYear(), month.getMonthOfYear());
  }

  private Response saveNotEnabledCompetence(String code, int year, int month) {
    CompetenceCode competenceCode = competenceCodeDao.getCompetenceCodeByCode(code);
    Person person = h2Examples.activeNormalEmployee(BEGIN_2026);
    // Con il limite annuale disabilitato la form non legge il gruppo del codice, che nei
    // dati di test non è valorizzato, e mostra il messaggio che dipende da "check".
    configurationManager.updateBoolean(EpasParam.DISABLE_OVERTIME_LIMIT, person, true,
        Optional.absent(), Optional.absent(), true);
    String username = h2Examples
        .userWithOfficeRole(person.getOffice(), Role.PERSONNEL_ADMIN).getUsername();
    commit();

    login(username);
    Map<String, String> params = new HashMap<>();
    params.put("officeId", person.getOffice().id.toString());
    params.put("personId", person.id.toString());
    params.put("valueApproved", "5");
    params.put("competence.month", String.valueOf(month));
    params.put("competence.year", String.valueOf(year));
    params.put("competence.person.id", person.id.toString());
    params.put("competence.competenceCode.id", competenceCode.id.toString());
    Response response = POST(Router.reverse("Competences.saveCompetence").url, params);
    JPA.em().clear();
    assertEquals(0, Competence.count("person.id = ?1", person.id));
    return response;
  }

  private void commit() {
    JPA.em().getTransaction().commit();
    JPA.em().getTransaction().begin();
  }

  private void login(String username) {
    clearCookies();
    POST("/login?username=" + username + "&password=" + H2Examples.DEFAULT_PASSWORD);
  }
}
