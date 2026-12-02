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

import common.security.PasswordPolicy.Kind;
import common.security.PasswordPolicy.Violation;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.After;
import org.junit.Test;
import play.Play;
import play.test.UnitTest;

/**
 * Requisiti delle nuove password di utenti e lettori badge.
 */
public class PasswordPolicyTest extends UnitTest {

  @After
  public void restoreConfiguration() {
    Play.configuration.remove(PasswordPolicy.MIN_LENGTH);
    Play.configuration.remove(PasswordPolicy.BADGE_READER_MIN_LENGTH);
  }

  private static List<String> keys(String password, Kind kind, String... personalData) {
    return PasswordPolicy.check(password, kind, personalData).stream()
        .map(v -> v.key).collect(Collectors.toList());
  }

  @Test
  public void strongPasswordsAreAccepted() {
    assertTrue(keys("Tr0ta-Lago-Ve", Kind.USER).isEmpty());
    // passphrase lunga: nessun vincolo sui tipi di carattere
    assertTrue(keys("cavallo batteria graffetta", Kind.USER).isEmpty());
    assertTrue(keys("Xk7#pQ2v-Lm9!Rt4wZ", Kind.BADGE_READER).isEmpty());
  }

  @Test
  public void emptyPasswordIsRequired() {
    assertEquals(List.of("validation.password.required"), keys(null, Kind.USER));
    assertEquals(List.of("validation.password.required"), keys("", Kind.USER));
  }

  @Test
  public void lengthDependsOnKind() {
    List<Violation> user = PasswordPolicy.check("Ab3-xyzQ", Kind.USER);
    assertEquals("validation.password.tooShort", user.get(0).key);
    assertEquals("12", user.get(0).argument);
    // 13 caratteri: va bene per un utente, non per un lettore badge
    assertTrue(keys("Tr0ta-Lago-Ve", Kind.USER).isEmpty());
    List<Violation> reader = PasswordPolicy.check("Tr0ta-Lago-Ve", Kind.BADGE_READER);
    assertEquals("validation.password.tooShort", reader.get(0).key);
    assertEquals("16", reader.get(0).argument);
    assertEquals(List.of("validation.password.tooLong"),
        keys("x".repeat(64) + "Ab3-yz" + "w".repeat(70), Kind.USER));
  }

  @Test(timeout = 2000)
  public void veryLongPasswordsAreRejectedQuickly() {
    String longPassword = "a" + "1".repeat(300_000) + "a";
    assertEquals(List.of("validation.password.tooLong"), keys(longPassword, Kind.USER));
    // la rimozione delle cifre ai bordi resta lineare anche senza il limite di lunghezza
    assertEquals("a" + "1".repeat(300_000) + "a",
        PasswordPolicy.stripOuterDigits("12" + longPassword + "34"));
    assertEquals("", PasswordPolicy.stripOuterDigits("2026"));
  }

  @Test
  public void lengthIsConfigurable() {
    Play.configuration.setProperty(PasswordPolicy.MIN_LENGTH, "14");
    Play.configuration.setProperty(PasswordPolicy.BADGE_READER_MIN_LENGTH, "10");
    assertEquals(14, PasswordPolicy.minLength(Kind.USER));
    // il minimo dei lettori badge non scende sotto quello degli utenti
    assertEquals(14, PasswordPolicy.minLength(Kind.BADGE_READER));
    Play.configuration.setProperty(PasswordPolicy.MIN_LENGTH, "non-numerico");
    assertEquals(PasswordPolicy.DEFAULT_MIN_LENGTH, PasswordPolicy.minLength(Kind.USER));
  }

  @Test
  public void generatedLengthStaysWithinMaxLength() {
    assertEquals(24, PasswordPolicy.generatedLength());
    Play.configuration.setProperty(PasswordPolicy.MAX_LENGTH, "20");
    try {
      assertEquals(20, PasswordPolicy.generatedLength());
    } finally {
      Play.configuration.remove(PasswordPolicy.MAX_LENGTH);
    }
  }

  @Test
  public void shortPasswordsNeedThreeCharacterClasses() {
    assertTrue(keys("trotalagovers", Kind.USER)
        .contains("validation.password.characterClasses"));
    assertTrue(keys("trotalago2026", Kind.USER)
        .contains("validation.password.characterClasses"));
    assertFalse(keys("Trotalago2026", Kind.USER)
        .contains("validation.password.characterClasses"));
    assertFalse(keys("trotalagoversilia", Kind.USER)
        .contains("validation.password.characterClasses"));
  }

  @Test
  public void repetitivePasswordsAreRejected() {
    assertTrue(keys("aaaaaaaaaaaaaaaaaaaa", Kind.USER).contains("validation.password.repetitive"));
    assertTrue(keys("abababababababababab", Kind.USER).contains("validation.password.repetitive"));
  }

  @Test
  public void commonPasswordsAreRejectedAlsoWithDigitsAndSymbols() {
    assertTrue(keys("Password2026!", Kind.USER).contains("validation.password.common"));
    assertTrue(keys("JUVENTUS_1897!!", Kind.USER).contains("validation.password.common"));
    assertTrue(PasswordPolicy.isCommon("1234567890"));
    assertFalse(PasswordPolicy.isCommon("Juventus-Sole-Montagna-42"));
    // voce con lettere e cifre: rifiutata anche con simboli aggiunti
    assertTrue(PasswordPolicy.isCommon("Abc-123-XYZ!"));
    assertTrue(PasswordPolicy.blocklist().contains("abc123xyz"));
    assertTrue(PasswordPolicy.isCommon("Abc123xyz-2026!"));
  }

  @Test
  public void personalDataIsRejected() {
    String[] data = {"mario.rossi", "Mario", "Rossi", "mario.rossi@example.org"};
    assertTrue(keys("Rossi-Sempre-2026", Kind.USER, data)
        .contains("validation.password.personalData"));
    assertTrue(keys("xx-MARIO.ROSSI-yy", Kind.USER, data)
        .contains("validation.password.personalData"));
    assertTrue(keys("Lettore-PISA01-ingresso", Kind.BADGE_READER, "reader.pisa", "PISA01")
        .contains("validation.password.personalData"));
    assertFalse(keys("Tr0ta-Lago-Ve", Kind.USER, data)
        .contains("validation.password.personalData"));
    // codice con «@»: si cerca il codice intero, non solo la parte prima di «@»
    assertTrue(keys("Smeraldo-01@Roma-7", Kind.BADGE_READER, "01@Roma")
        .contains("validation.password.personalData"));
    // il dominio dell'email non conta
    assertFalse(keys("Compleanno-Cnr-Org-42", Kind.USER, "mario.rossi@cnr.org")
        .contains("validation.password.personalData"));
    // dati personali abnormi sono ignorati
    assertTrue(keys("Trota-Lago-Ve1", Kind.USER, "trota-" + "abc-".repeat(100)).isEmpty());
    assertFalse(keys("Trota-Lago-Ve1", Kind.USER, "trota-abc").isEmpty());
    // dati troppo corti o assenti sono ignorati
    assertTrue(keys("Tr0ta-Lago-Ve", Kind.USER, "Ve", null, "").isEmpty());
  }

  @Test
  public void blocklistEntriesWithSymbolsMatchAlsoWithoutThem() {
    // la voce «buon-giorno» è caricata anche come «buongiorno»
    assertTrue(PasswordPolicy.blocklist().contains("buon-giorno"));
    assertTrue(PasswordPolicy.blocklist().contains("buongiorno"));
    assertTrue(PasswordPolicy.isCommon("Buon.Giorno!2026"));
    assertFalse(PasswordPolicy.blocklist().stream().anyMatch(String::isEmpty));
  }

  @Test
  public void blocklistIsLoaded() {
    assertTrue(PasswordPolicy.blocklist().contains("password"));
    assertFalse(PasswordPolicy.blocklist().stream().anyMatch(s -> s.startsWith("#")));
  }
}
