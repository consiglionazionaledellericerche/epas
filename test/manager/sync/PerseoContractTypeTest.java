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

package manager.sync;

import com.google.common.collect.Iterables;
import com.google.inject.Inject;
import com.sun.net.httpserver.HttpServer;
import common.injection.StaticInject;
import db.h2support.H2Examples;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import models.Contract;
import models.Person;
import models.User;
import models.enumerate.ContractType;
import org.joda.time.LocalDate;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import play.Play;
import play.test.UnitTest;
import synch.perseoconsumers.contracts.ContractPerseoConsumer;

/**
 * L'inquadramento dei contratti importati da Perseo (#889). Perseo è simulato da un server HTTP
 * locale che risponde con il contratto della persona.
 */
@StaticInject
public class PerseoContractTypeTest extends UnitTest {

  private static final LocalDate BEGIN = new LocalDate(2024, 1, 1);
  private static final long PERSON_PERSEO_ID = 889001L;
  private static final String CONTRACT_PERSEO_ID = "889002";
  private static final String BY_PERSON = "/byPerson/";
  private static final String BY_ID = "/byId/";

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static SynchronizationManager synchronizationManager;
  @Inject
  private static ContractPerseoConsumer contractPerseoConsumer;

  private final Map<String, String> previousConfiguration = new HashMap<>();
  private HttpServer perseo;

  /**
   * Avvia il finto Perseo e vi indirizza la configurazione.
   */
  @Before
  public void startPerseo() throws IOException {
    String contract = "{\"id\": \"" + CONTRACT_PERSEO_ID + "\", \"temporary\": false, "
        + "\"beginContract\": \"" + BEGIN + "\", \"personId\": " + PERSON_PERSEO_ID + "}";
    perseo = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    respond(BY_PERSON, "[" + contract + "]");
    respond(BY_ID, contract);
    perseo.start();

    configure("anagrafica.base", "http://127.0.0.1:" + perseo.getAddress().getPort());
    configure("anagrafica.user", "test");
    configure("anagrafica.pass", "test");
    configure("anagrafica.contractsByPersonId", BY_PERSON);
    configure("anagrafica.contract", BY_ID);
  }

  /**
   * Ferma il finto Perseo e ripristina la configurazione.
   */
  @After
  public void stopPerseo() {
    perseo.stop(0);
    previousConfiguration.forEach((key, value) -> {
      if (value == null) {
        Play.configuration.remove(key);
      } else {
        Play.configuration.setProperty(key, value);
      }
    });
  }

  /**
   * L'importazione dei contratti della persona imposta l'inquadramento.
   */
  @Test
  public void importedContractIsStructured() {
    Person person = personWithoutContracts();

    SyncResult result = synchronizationManager.importContracts(person);

    assertTrue(result.toString(), result.isSuccess());
    assertStructured(onlyContract(person));
  }

  /**
   * Anche il singolo contratto letto da Perseo ha l'inquadramento.
   */
  @Test
  public void singleContractIsStructured() {
    assertStructured(contractPerseoConsumer
        .perseoContractPerseoId(CONTRACT_PERSEO_ID, personWithoutContracts()).get());
  }

  /**
   * La sincronizzazione completa un contratto importato in passato senza inquadramento, e una
   * seconda sincronizzazione non trova altro da fare.
   */
  @Test
  public void syncFillsMissingContractType() {
    Person person = synchronizedPerson();
    assertNull(onlyContract(person).getContractType());

    SyncResult result = synchronizationManager.syncContracts(person);

    assertTrue(result.toString(), result.isSuccess());
    assertStructured(onlyContract(person));
    assertTrue(synchronizationManager.syncContracts(person).getMessages().isEmpty());
  }

  /**
   * La sincronizzazione non cambia un inquadramento già indicato in ePAS.
   */
  @Test
  public void syncKeepsExistingContractType() {
    Person person = synchronizedPerson();
    Contract contract = onlyContract(person);
    contract.setContractType(ContractType.interim);
    contract.save();

    assertTrue(synchronizationManager.syncContracts(person).isSuccess());

    assertEquals(ContractType.interim, onlyContract(person).getContractType());
    assertFalse(onlyContract(person).isOnCertificate());
  }

  /**
   * Se le date di Perseo sono rifiutate la sincronizzazione fallisce e non salva nulla.
   */
  @Test
  public void rejectedSyncDoesNotSaveContract() {
    Person person = synchronizedPerson();
    perseo.removeContext(BY_PERSON);
    respond(BY_PERSON, "[{\"id\": \"" + CONTRACT_PERSEO_ID + "\", \"temporary\": false, "
        + "\"beginContract\": \"" + BEGIN + "\", \"expireContract\": \"2023-01-01\", "
        + "\"personId\": " + PERSON_PERSEO_ID + "}]");
    Contract contract = onlyContract(person);

    assertFalse(synchronizationManager.syncContracts(person).isSuccess());

    contract.refresh();
    assertNull(contract.getEndDate());
    assertNull(contract.getContractType());
  }

  private void assertStructured(Contract contract) {
    assertEquals(ContractType.structured_public_administration, contract.getContractType());
    assertTrue(contract.isOnCertificate());
  }

  private Person synchronizedPerson() {
    Person person = h2Examples.activeNormalEmployee(BEGIN);
    person.setPerseoId(PERSON_PERSEO_ID);
    person.save();
    Contract contract = onlyContract(person);
    contract.setPerseoId(CONTRACT_PERSEO_ID);
    contract.save();
    return person;
  }

  private Person personWithoutContracts() {
    Person template = h2Examples.activeNormalEmployee(BEGIN);
    User user = new User();
    user.setUsername("perseo" + UUID.randomUUID());
    user.updatePassword("personaPerseo");
    user.save();
    Person person = new Person();
    person.setName("Persona");
    person.setSurname("Perseo");
    person.assignUser(user);
    person.setOffice(template.getOffice());
    person.setQualification(template.getQualification());
    person.setPerseoId(PERSON_PERSEO_ID);
    person.save();
    return person;
  }

  private Contract onlyContract(Person person) {
    List<Contract> contracts = Contract.find("person = ?1", person).fetch();
    return Iterables.getOnlyElement(contracts);
  }

  private void configure(String key, String value) {
    previousConfiguration.put(key, Play.configuration.getProperty(key));
    Play.configuration.setProperty(key, value);
  }

  private void respond(String path, String json) {
    perseo.createContext(path, exchange -> {
      byte[] body = json.getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().add("Content-Type", "application/json");
      exchange.sendResponseHeaders(200, body.length);
      try (OutputStream out = exchange.getResponseBody()) {
        out.write(body);
      }
    });
  }
}
