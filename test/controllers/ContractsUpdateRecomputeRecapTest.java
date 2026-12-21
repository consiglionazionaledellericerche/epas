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

import com.google.common.collect.ImmutableMap;
import common.injection.StaticInject;
import db.h2support.H2Examples;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import javax.inject.Inject;
import manager.ContractRecomputations;
import manager.PersonDayManager;
import manager.services.absences.AbsenceService;
import models.Contract;
import models.Person;
import models.PersonDay;
import models.Role;
import models.Stamping;
import models.Stamping.WayType;
import models.enumerate.ContractType;
import org.joda.time.LocalDate;
import org.joda.time.LocalTime;
import org.junit.Test;
import play.db.jpa.JPA;
import play.mvc.Http.Response;
import play.mvc.Router;
import play.test.FunctionalTest;

/**
 * Conferma della modifica delle date di un contratto: il riepilogo dei ricalcoli confronta le
 * date salvate con quelle inviate dal form (#770).
 */
@StaticInject
public class ContractsUpdateRecomputeRecapTest extends FunctionalTest {

  private static final int STALE_TIME_AT_WORK = 999;
  private static final int WAIT_SECONDS = 60;
  private static final ContractType CONTRACT_TYPE = ContractType.structured_public_administration;

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static AbsenceService absenceService;
  @Inject
  private static PersonDayManager personDayManager;

  /**
   * Inizio del contratto spostato a oggi: va ricalcolata la giornata di oggi.
   */
  @Test
  public void beginMovedToTodayShowsTodayRecomputation() {
    LocalDate today = LocalDate.now();
    Contract contract = contract(today.minusDays(10));

    String content = confirmationPage(contract, today);
    assertFalse(content.contains("non sono necessari ricalcoli"));
    assertTrue(content.contains("dal <strong>" + format(today) + "</strong>"));
    assertTrue(content.contains("al <strong>" + format(today) + "</strong>"));
    assertTrue(content.contains("per un totale di <strong>1</strong> giorni"));
  }

  /**
   * Inizio del contratto spostato a una data passata: ricalcolo da quella data a oggi.
   */
  @Test
  public void beginMovedToPastShowsRecomputationFromNewBegin() {
    LocalDate today = LocalDate.now();
    Contract contract = contract(today.minusDays(10));

    String content = confirmationPage(contract, today.minusDays(4));
    assertFalse(content.contains("non sono necessari ricalcoli"));
    assertTrue(content.contains("dal <strong>" + format(today.minusDays(4)) + "</strong>"));
    assertTrue(content.contains("al <strong>" + format(today) + "</strong>"));
    assertTrue(content.contains("per un totale di <strong>5</strong> giorni"));
  }

  /**
   * Date invariate: nessun ricalcolo.
   */
  @Test
  public void unchangedDatesNeedNoRecomputation() {
    LocalDate begin = LocalDate.now().minusDays(10);
    Contract contract = contract(begin);

    String content = confirmationPage(contract, begin);
    assertTrue(content.contains("non sono necessari ricalcoli"));
  }

  /**
   * La pagina di conferma non salva le date inviate.
   */
  @Test
  public void confirmationPageDoesNotSaveDates() {
    LocalDate begin = LocalDate.now().minusDays(10);
    Contract contract = contract(begin);

    confirmationPage(contract, LocalDate.now());
    JPA.em().clear();
    assertEquals(begin, Contract.<Contract>findById(contract.id).getBeginDate());
  }

  /**
   * Salvataggio confermato con l'inizio spostato indietro: le giornate passate entrate nel
   * contratto vengono ricalcolate, non solo quella di oggi.
   */
  @Test
  public void confirmedUpdateRecomputesPastDays() {
    LocalDate today = LocalDate.now();
    Contract contract = contract(today.minusDays(10));
    LocalDate day = today.minusDays(12);
    PersonDay personDay =
        personDayManager.getOrCreateAndPersistPersonDay(contract.getPerson(), day);
    stamping(personDay, new LocalTime(0, 1), WayType.in);
    stamping(personDay, new LocalTime(0, 2), WayType.out);
    personDay.setTimeAtWork(STALE_TIME_AT_WORK);
    personDay.save();
    commit();

    Map<String, String> params = new HashMap<>(updateParams(contract, today.minusDays(15)));
    params.put("confirmed", "true");
    Response response = POST(Router.reverse("Contracts.update").url, params);
    assertStatus(302, response);

    JPA.em().clear();
    assertEquals(today.minusDays(15), Contract.<Contract>findById(contract.id).getBeginDate());
    // il ricalcolo avviene dopo la richiesta, in un job (#794)
    assertTrue("la giornata passata non è stata ricalcolata",
        eventually(() -> PersonDay.<PersonDay>findById(personDay.id).getTimeAtWork()
            != STALE_TIME_AT_WORK));
    assertTrue("il ricalcolo non è terminato",
        eventually(() -> !ContractRecomputations.isRecomputing(contract.getPerson())));
  }

  /**
   * Aspetta al più {@value #WAIT_SECONDS} secondi che la condizione sia vera, rileggendo i dati
   * salvati dal job di ricalcolo.
   */
  private static boolean eventually(BooleanSupplier condition) {
    final long deadline = System.currentTimeMillis() + WAIT_SECONDS * 1000L;
    while (System.currentTimeMillis() < deadline) {
      JPA.em().clear();
      if (condition.getAsBoolean()) {
        return true;
      }
      try {
        Thread.sleep(200);
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        return false;
      }
    }
    return false;
  }

  private void stamping(PersonDay personDay, LocalTime time, WayType way) {
    // il costruttore aggiunge già la timbratura alle timbrature della giornata
    Stamping stamping = new Stamping(personDay, personDay.getDate().toLocalDateTime(time));
    stamping.setWay(way);
    stamping.save();
  }

  private Contract contract(LocalDate begin) {
    absenceService.enumInitializator();
    Person person = h2Examples.activeNormalEmployee(begin.minusYears(1));
    Contract contract = person.getContracts().get(0);
    contract.setBeginDate(begin);
    contract.setContractType(CONTRACT_TYPE);
    contract.save();
    String username = h2Examples.userWithOfficeRole(person.getOffice(), Role.REGISTRY_MANAGER)
        .getUsername();
    commit();
    POST("/login?username=" + username + "&password=" + H2Examples.DEFAULT_PASSWORD);
    return contract;
  }

  private String confirmationPage(Contract contract, LocalDate begin) {
    Response response = POST(Router.reverse("Contracts.update").url,
        updateParams(contract, begin));
    assertStatus(400, response);
    return getContent(response);
  }

  private Map<String, String> updateParams(Contract contract, LocalDate begin) {
    return ImmutableMap.<String, String>builder()
        .put("contract.id", contract.id.toString())
        .put("contract.beginDate", format(begin))
        .put("contract.endDate", "")
        .put("contract.endContract", "")
        .put("contract.contractType", CONTRACT_TYPE.name())
        .put("confirmed", "false")
        .build();
  }

  private static String format(LocalDate date) {
    return date.toString("dd/MM/yyyy");
  }

  /**
   * Rende visibili i dati preparati alle richieste HTTP, eseguite in un'altra transazione.
   */
  private void commit() {
    JPA.em().getTransaction().commit();
    JPA.em().getTransaction().begin();
  }
}
