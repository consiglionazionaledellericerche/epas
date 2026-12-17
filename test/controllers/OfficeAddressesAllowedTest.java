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

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import common.injection.StaticInject;
import db.h2support.H2Examples;
import java.util.HashMap;
import java.util.Map;
import javax.inject.Inject;
import manager.configurations.EpasParam;
import manager.configurations.EpasParam.EpasParamValueType;
import manager.configurations.EpasParam.EpasParamValueType.IpList;
import manager.services.absences.AbsenceService;
import models.Configuration;
import models.Office;
import models.Role;
import models.User;
import models.UsersRolesOffices;
import models.enumerate.AccountRole;
import org.joda.time.LocalDate;
import org.junit.Test;
import play.db.jpa.JPA;
import play.mvc.Http.Response;
import play.mvc.Router;
import play.test.FunctionalTest;

/**
 * Indirizzi IP abilitati alla timbratura web (#839): solo indirizzi IP singoli validi,
 * modificabili solo dagli amministratori di sistema.
 *
 * <p>Le richieste HTTP sono eseguite in un'altra transazione: i dati preparati dal test sono
 * resi visibili con il commit della transazione corrente.</p>
 */
@StaticInject
public class OfficeAddressesAllowedTest extends FunctionalTest {

  private static final String ORIGINAL = "10.0.0.1";

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static AbsenceService absenceService;

  /**
   * Separatori, spazi e duplicati: si salvano gli indirizzi distinti nell'ordine inserito.
   */
  @Test
  public void parseSplitsOnCommasAndWhitespaceAndRemovesDuplicates() {
    IpList ipList = (IpList) EpasParamValueType.parseValue(EpasParamValueType.IP_LIST,
        " 192.168.1.1,\n192.168.1.2\r\n192.168.1.1 , , ::1 ");
    assertEquals(ImmutableList.of("192.168.1.1", "192.168.1.2", "::1"), ipList.ipList);
    assertTrue(ipList.invalidAddresses().isEmpty());
  }

  /**
   * Sottoreti, caratteri jolly, indirizzi incompleti o con zeri iniziali, zone IPv6 e resti
   * di HTML non sono indirizzi validi.
   */
  @Test
  public void invalidAddresses() {
    IpList ipList = (IpList) EpasParamValueType.parseValue(EpasParamValueType.IP_LIST,
        "150.217.0.0/16, 150.217.*.*, 150., 150.145.131.254., 217.77.82.003, 256.1.1.1, "
        + "fe80::1%eth0, <p>146.48.73.86</p>, 146.48.73.86, 2001:db8::1");
    assertEquals(ImmutableList.of("150.217.0.0/16", "150.217.*.*", "150.",
        "150.145.131.254.", "217.77.82.003", "256.1.1.1", "fe80::1%eth0",
        "<p>146.48.73.86</p>"), ipList.invalidAddresses());
  }

  /**
   * Chi non è amministratore di sistema, compreso l'amministratore tecnico della sede, non può
   * modificare gli indirizzi, nemmeno con un solo indirizzo valido: il valore non cambia.
   */
  @Test
  public void officeUserCannotEdit() {
    Office office = office();
    Configuration addresses = addressesAllowed(office);
    String username = officeUser(office);
    commit();

    login(username);
    // Router.reverse modifica la mappa dei parametri
    Map<String, Object> editArgs = new HashMap<>();
    editArgs.put("configurationId", addresses.id);
    assertStatus(403, GET(Router.reverse("Configurations.edit", editArgs).url));
    assertStatus(403, POST(updateUrl(), params(addresses, "192.168.1.1")));

    assertEquals(ORIGINAL, fieldValue(office));
  }

  /**
   * L'amministratore di sistema salva un numero qualunque di indirizzi, separati da virgole,
   * spazi o a capo; i duplicati sono ignorati.
   */
  @Test
  public void systemAdminSavesAnyNumberOfAddresses() {
    Office office = office();
    Configuration addresses = addressesAllowed(office);
    String username = systemAdmin(office);
    commit();

    login(username);
    Response response = POST(updateUrl(), params(addresses,
        "192.168.1.1\n192.168.1.2, 192.168.1.3, 192.168.1.4 192.168.1.1"));
    assertStatus(302, response);

    assertEquals("192.168.1.1,\n192.168.1.2,\n192.168.1.3,\n192.168.1.4",
        fieldValue(office));
  }

  /**
   * Una lista vuota è ammessa.
   */
  @Test
  public void emptyListSaved() {
    Office office = office();
    Configuration addresses = addressesAllowed(office);
    String username = systemAdmin(office);
    commit();

    login(username);
    assertStatus(302, POST(updateUrl(), params(addresses, " ")));
    assertEquals("", fieldValue(office));
  }

  /**
   * Anche per l'amministratore di sistema un indirizzo non valido è rifiutato e indicato nel
   * messaggio.
   */
  @Test
  public void invalidAddressRejected() {
    Office office = office();
    Configuration addresses = addressesAllowed(office);
    String username = systemAdmin(office);
    commit();

    login(username);
    Response response = POST(updateUrl(), params(addresses, "192.168.1.256, 150.217.*.*"));
    assertStatus(400, response);
    assertTrue(getContent(response).contains(
        "indirizzi IP non validi: 192.168.1.256, 150.217.*.*."));

    assertEquals(ORIGINAL, fieldValue(office));
  }

  /**
   * La copia delle configurazioni tra sedi salta i parametri con valori non validi invece di
   * fallire con un errore: gli altri parametri sono copiati e il messaggio indica quelli saltati.
   */
  @Test
  public void copyConfigurationSkipsInvalidAddresses() {
    Office source = office();
    Configuration addresses = addressesAllowed(source);
    addresses.setFieldValue("150.217.*.*");
    addresses.save();
    Office destination = office();
    String username = systemAdmin(destination);
    commit();

    login(username);
    Response response = POST(Router.reverse("Configurations.copyConfiguration").url,
        ImmutableMap.of("sourceOffice.id", source.id.toString(),
            "destinationOffice.id", destination.id.toString()));
    assertStatus(302, response);
    String flash = response.cookies.get("PLAY_FLASH").value;
    assertTrue(flash, flash.contains("ADDRESSES_ALLOWED"));
  }

  /**
   * La copia delle configurazioni tra sedi non permette di aggirare il blocco: chi non è
   * amministratore di sistema non può usarla, anche se amministra entrambe le sedi.
   */
  @Test
  public void copyConfigurationNotAllowedToOfficeUser() {
    Office source = office();
    Configuration addresses = addressesAllowed(source);
    addresses.setFieldValue("192.168.1.1, 192.168.1.2, 192.168.1.3, 192.168.1.4");
    addresses.save();
    Office destination = office();
    User user = h2Examples.userWithOfficeRole(destination, Role.TECHNICAL_ADMIN);
    UsersRolesOffices uro = new UsersRolesOffices();
    uro.setUser(user);
    uro.setOffice(source);
    uro.setRole(Role.find("byName", Role.TECHNICAL_ADMIN).first());
    uro.save();
    commit();

    login(user.getUsername());
    assertStatus(403, POST(Router.reverse("Configurations.copyConfiguration").url,
        ImmutableMap.of("sourceOffice.id", source.id.toString(),
            "destinationOffice.id", destination.id.toString())));

    assertEquals(ORIGINAL, fieldValue(destination));
  }

  private Office office() {
    absenceService.enumInitializator();
    Office office = h2Examples.activeNormalEmployee(new LocalDate(2020, 1, 1)).getOffice();
    Configuration addresses = addressesAllowed(office);
    addresses.setFieldValue(ORIGINAL);
    addresses.save();
    return office;
  }

  private String officeUser(Office office) {
    return h2Examples.userWithOfficeRole(office, Role.TECHNICAL_ADMIN).getUsername();
  }

  private String systemAdmin(Office office) {
    User user = h2Examples.userWithOfficeRole(office, Role.TECHNICAL_ADMIN);
    user.getRoles().add(AccountRole.ADMIN);
    user.save();
    return user.getUsername();
  }

  private Configuration addressesAllowed(Office office) {
    return Configuration.find("office = ?1 and epasParam = ?2", office,
        EpasParam.ADDRESSES_ALLOWED).first();
  }

  /**
   * Il valore attuale: il salvataggio sostituisce la configurazione con una nuova riga.
   */
  private String fieldValue(Office office) {
    JPA.em().clear();
    return addressesAllowed(Office.findById(office.id)).getFieldValue();
  }

  private void commit() {
    JPA.em().getTransaction().commit();
    JPA.em().getTransaction().begin();
  }

  private void login(String username) {
    POST("/login?username=" + username + "&password=" + H2Examples.DEFAULT_PASSWORD);
  }

  private String updateUrl() {
    return Router.reverse("Configurations.update").url;
  }

  private ImmutableMap<String, String> params(Configuration configuration, String value) {
    return ImmutableMap.of(
        "configuration.id", configuration.id.toString(),
        "configurationDto.stringNewValue", value,
        "confirmed", "true");
  }
}
