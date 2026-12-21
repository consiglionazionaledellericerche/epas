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
import db.h2support.H2Examples;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import javax.inject.Inject;
import manager.ContractRecomputations;
import models.Contract;
import models.Person;
import models.PersonDay;
import models.Role;
import models.WorkingTimeType;
import models.enumerate.ContractType;
import org.joda.time.LocalDate;
import org.junit.Test;
import play.db.jpa.JPA;
import play.mvc.Http.Response;
import play.mvc.Router;
import play.test.FunctionalTest;

/**
 * Inserimento di un contratto con inizio nel passato: la risposta arriva subito e le giornate del
 * contratto vengono ricalcolate dopo, in un job (#794).
 */
@StaticInject
public class ContractsSaveRecomputationTest extends FunctionalTest {

  private static final int WAIT_SECONDS = 60;

  @Inject
  private static H2Examples h2Examples;

  @Test
  public void newContractInThePastIsRecomputedAfterTheResponse() {
    final LocalDate today = LocalDate.now();
    final LocalDate newBegin = today.minusDays(20);
    Person person = h2Examples.normalEmployee(today.minusDays(60),
        Optional.of(today.minusDays(40)));
    WorkingTimeType wtt = person.getContracts().get(0).getContractWorkingTimeType().iterator()
        .next().getWorkingTimeType();
    String username = h2Examples.userWithOfficeRole(person.getOffice(), Role.REGISTRY_MANAGER)
        .getUsername();
    JPA.em().getTransaction().commit();
    JPA.em().getTransaction().begin();
    POST("/login?username=" + username + "&password=" + H2Examples.DEFAULT_PASSWORD);

    Map<String, String> params = new HashMap<>();
    params.put("contract.person.id", person.id.toString());
    params.put("contract.beginDate", newBegin.toString("dd/MM/yyyy"));
    params.put("contract.endDate", "");
    params.put("contract.contractType",
        ContractType.structured_public_administration.name());
    params.put("wtt.id", wtt.id.toString());
    Response response = POST(Router.reverse("Contracts.save").url, params);
    assertStatus(302, response);

    final long personId = person.id;
    assertTrue("il ricalcolo non è terminato",
        eventually(() -> !ContractRecomputations.isRecomputing(personId)));
    assertFalse("il ricalcolo è fallito",
        ContractRecomputations.hasFailed(Person.<Person>findById(personId)));
    assertEquals(2, Person.<Person>findById(personId).getContracts().size());
    assertTrue("le giornate del nuovo contratto non sono state calcolate",
        PersonDay.count("person.id = ?1 and date >= ?2", personId, newBegin) > 0);
  }

  /**
   * Aspetta al più {@value #WAIT_SECONDS} secondi che la condizione sia vera, rileggendo i dati
   * salvati dal job di ricalcolo.
   */
  private static boolean eventually(BooleanSupplier condition) {
    final long deadline = System.currentTimeMillis() + WAIT_SECONDS * 1000L;
    // il job viene accodato dopo la risposta: si aspetta che parta
    waitMillis(500);
    while (System.currentTimeMillis() < deadline) {
      JPA.em().clear();
      if (condition.getAsBoolean()) {
        return true;
      }
      waitMillis(200);
    }
    return false;
  }

  private static void waitMillis(long millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    }
  }
}
