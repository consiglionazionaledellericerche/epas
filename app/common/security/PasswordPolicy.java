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

import com.google.common.annotations.VisibleForTesting;
import com.google.common.base.Strings;
import com.google.common.collect.ImmutableSet;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import models.User;
import play.Play;
import play.data.validation.Validation;
import play.i18n.Messages;

/**
 * Requisiti delle nuove password, per gli utenti e per i lettori badge (sorgenti timbrature).
 *
 * <p>Una password è accettata se:</p>
 * <ul>
 *   <li>ha almeno {@code security.password.minLength} caratteri (default 12) per gli utenti e
 *   {@code security.password.badgeReader.minLength} (default 16) per i lettori badge, e non
 *   più di {@code security.password.maxLength} (default 128);</li>
 *   <li>se più corta di {@code security.password.passphraseLength} caratteri (default 16),
 *   contiene almeno tre tipi di carattere fra minuscole, maiuscole, cifre e simboli;</li>
 *   <li>non contiene username, nome, cognome, parte locale dell'email o codice del lettore;</li>
 *   <li>non è una password comune ({@code conf/password-blocklist.txt}), nemmeno con l'aggiunta
 *   di cifre e simboli (es. «Password2024!»), e non è composta da pochi caratteri ripetuti.</li>
 * </ul>
 *
 * <p>I requisiti valgono solo quando si imposta una password: quelle già salvate restano
 * valide.</p>
 */
@Slf4j
public final class PasswordPolicy {

  static final String MIN_LENGTH = "security.password.minLength";
  static final String BADGE_READER_MIN_LENGTH = "security.password.badgeReader.minLength";
  static final String PASSPHRASE_LENGTH = "security.password.passphraseLength";
  static final String MAX_LENGTH = "security.password.maxLength";

  static final int DEFAULT_MIN_LENGTH = 12;
  static final int DEFAULT_BADGE_READER_MIN_LENGTH = 16;
  static final int DEFAULT_PASSPHRASE_LENGTH = 16;
  static final int DEFAULT_MAX_LENGTH = 128;

  /** Numero minimo di caratteri diversi. */
  static final int MIN_DISTINCT_CHARS = 5;
  /** Lunghezza minima di un dato personale per cercarlo nella password. */
  static final int MIN_PERSONAL_TOKEN = 3;
  /** Lunghezza oltre la quale un dato personale è ignorato (non è un dato reale). */
  static final int MAX_PERSONAL_DATUM = 256;

  private static final String BLOCKLIST = "password-blocklist.txt";

  private static volatile Set<String> blocklist;

  /**
   * Tipo di credenziale, con lunghezza minima diversa.
   */
  public enum Kind {
    USER, BADGE_READER
  }

  /**
   * Errore di validazione: chiave del messaggio e argomento opzionale.
   */
  public static final class Violation {
    public final String key;
    public final String argument;

    Violation(String key, String argument) {
      this.key = key;
      this.argument = argument;
    }

    @Override
    public String toString() {
      return argument == null ? key : key + "(" + argument + ")";
    }
  }

  private PasswordPolicy() {
  }

  /**
   * Verifica la password e aggiunge gli errori alla validazione di Play sul campo indicato.
   *
   * @param field il nome del campo della form
   * @param password la password in chiaro
   * @param kind il tipo di credenziale
   * @param personalData username, nome, cognome, email o codice del lettore da non usare
   * @return true se la password è accettata, false altrimenti
   */
  public static boolean validate(String field, String password, Kind kind,
      String... personalData) {
    List<Violation> violations = check(password, kind, personalData);
    for (Violation violation : violations) {
      if (violation.argument == null) {
        Validation.addError(field, violation.key);
      } else {
        Validation.addError(field, violation.key, violation.argument);
      }
    }
    return violations.isEmpty();
  }

  /**
   * Verifica la password per l'utente indicato, usandone username, nome, cognome, email e,
   * per i lettori badge, il codice del lettore.
   *
   * @param field il nome del campo della form
   * @param password la password in chiaro
   * @param user l'utente a cui si imposta la password
   * @return true se la password è accettata, false altrimenti
   */
  public static boolean validate(String field, String password, User user) {
    return validate(field, password, kindOf(user), personalData(user));
  }

  /**
   * Il tipo di credenziale dell'utente.
   *
   * @param user l'utente
   * @return BADGE_READER per gli utenti dei lettori badge, USER altrimenti
   */
  public static Kind kindOf(User user) {
    return user != null && user.getBadgeReader() != null ? Kind.BADGE_READER : Kind.USER;
  }

  /**
   * I dati dell'utente che non possono comparire nella password.
   *
   * @param user l'utente
   * @return username, nome, cognome, email e codice del lettore badge, se presenti
   */
  public static String[] personalData(User user) {
    if (user == null) {
      return new String[0];
    }
    List<String> data = new ArrayList<>();
    data.add(user.getUsername());
    if (user.getPerson() != null) {
      data.add(user.getPerson().getName());
      data.add(user.getPerson().getSurname());
      data.add(user.getPerson().getEmail());
    }
    if (user.getBadgeReader() != null) {
      data.add(user.getBadgeReader().getCode());
    }
    return data.toArray(new String[0]);
  }

  /**
   * Le violazioni dei requisiti, vuota se la password è accettata.
   *
   * @param password la password in chiaro
   * @param kind il tipo di credenziale
   * @param personalData dati da non usare nella password
   * @return la lista delle violazioni
   */
  public static List<Violation> check(String password, Kind kind, String... personalData) {
    List<Violation> violations = new ArrayList<>();
    if (Strings.isNullOrEmpty(password)) {
      violations.add(new Violation("validation.password.required", null));
      return violations;
    }
    final int length = password.codePointCount(0, password.length());
    final int minLength = minLength(kind);
    final int maxLength = intProperty(MAX_LENGTH, DEFAULT_MAX_LENGTH);
    if (length > maxLength) {
      // nessun altro controllo su input troppo lunghi
      violations.add(new Violation("validation.password.tooLong", String.valueOf(maxLength)));
      return violations;
    }
    if (length < minLength) {
      violations.add(new Violation("validation.password.tooShort", String.valueOf(minLength)));
    }
    if (length < intProperty(PASSPHRASE_LENGTH, DEFAULT_PASSPHRASE_LENGTH)
        && characterClasses(password) < 3) {
      violations.add(new Violation("validation.password.characterClasses",
          String.valueOf(intProperty(PASSPHRASE_LENGTH, DEFAULT_PASSPHRASE_LENGTH))));
    }
    if (password.codePoints().distinct().count() < MIN_DISTINCT_CHARS) {
      violations.add(new Violation("validation.password.repetitive", null));
    }
    if (isCommon(password)) {
      violations.add(new Violation("validation.password.common", null));
    }
    if (containsPersonalData(password, personalData)) {
      violations.add(new Violation("validation.password.personalData", null));
    }
    return violations;
  }

  /**
   * La lunghezza minima per il tipo di credenziale.
   *
   * @param kind il tipo di credenziale
   * @return il numero minimo di caratteri
   */
  public static int minLength(Kind kind) {
    final int userMin = intProperty(MIN_LENGTH, DEFAULT_MIN_LENGTH);
    if (kind == Kind.BADGE_READER) {
      return Math.max(userMin,
          intProperty(BADGE_READER_MIN_LENGTH, DEFAULT_BADGE_READER_MIN_LENGTH));
    }
    return userMin;
  }

  /**
   * Il testo che descrive i requisiti, da mostrare sotto il campo della password.
   *
   * @param badgeReader true per le password dei lettori badge
   * @return il testo localizzato dei requisiti
   */
  public static String requirements(boolean badgeReader) {
    return Messages.get("passwordRequirements",
        minLength(badgeReader ? Kind.BADGE_READER : Kind.USER),
        intProperty(PASSPHRASE_LENGTH, DEFAULT_PASSPHRASE_LENGTH));
  }

  /**
   * La lunghezza delle password generate dalla pagina dei lettori badge: 8 caratteri oltre il
   * minimo e almeno passphraseLength (così non servono tre tipi di carattere), entro il
   * massimo.
   *
   * @return il numero di caratteri della password da generare
   */
  public static int generatedLength() {
    final int wanted = Math.max(minLength(Kind.BADGE_READER) + 8,
        intProperty(PASSPHRASE_LENGTH, DEFAULT_PASSPHRASE_LENGTH));
    return Math.min(intProperty(MAX_LENGTH, DEFAULT_MAX_LENGTH), wanted);
  }

  static int characterClasses(String password) {
    boolean lower = false;
    boolean upper = false;
    boolean digit = false;
    boolean other = false;
    for (int cp : password.codePoints().toArray()) {
      if (Character.isLowerCase(cp)) {
        lower = true;
      } else if (Character.isUpperCase(cp)) {
        upper = true;
      } else if (Character.isDigit(cp)) {
        digit = true;
      } else {
        other = true;
      }
    }
    return (lower ? 1 : 0) + (upper ? 1 : 0) + (digit ? 1 : 0) + (other ? 1 : 0);
  }

  /**
   * Password comune: la password, la password senza simboli (anche senza le cifre in testa e in
   * coda), le sole lettere o le sole cifre sono nella lista.
   */
  static boolean isCommon(String password) {
    final Set<String> list = blocklist();
    final String lower = password.toLowerCase(Locale.ROOT);
    final String alphanumeric = lower.replaceAll("[^\\p{L}0-9]", "");
    if (list.contains(lower) || list.contains(alphanumeric)
        || list.contains(stripOuterDigits(alphanumeric))) {
      return true;
    }
    final String letters = lower.replaceAll("[^\\p{L}]", "");
    final String digits = lower.replaceAll("[^0-9]", "");
    return (!letters.isEmpty() && list.contains(letters))
        || (letters.isEmpty() && !digits.isEmpty() && list.contains(digits));
  }

  /**
   * Toglie le cifre in testa e in coda, con una scansione lineare.
   */
  static String stripOuterDigits(String value) {
    int begin = 0;
    int end = value.length();
    while (begin < end && value.charAt(begin) >= '0' && value.charAt(begin) <= '9') {
      begin++;
    }
    while (end > begin && value.charAt(end - 1) >= '0' && value.charAt(end - 1) <= '9') {
      end--;
    }
    return value.substring(begin, end);
  }

  static boolean containsPersonalData(String password, String... personalData) {
    if (personalData == null) {
      return false;
    }
    final String lower = password.toLowerCase(Locale.ROOT);
    for (String datum : personalData) {
      for (String token : tokens(datum)) {
        if (lower.contains(token)) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Il dato e le sue parti (es. «mario.rossi@cnr.it» → «mario.rossi@cnr.it», «mario.rossi»,
   * «mario», «rossi»). Le parti del dominio dell'email non sono considerate; i dati più lunghi
   * di {@link #MAX_PERSONAL_DATUM} caratteri sono ignorati.
   */
  private static Set<String> tokens(String datum) {
    if (Strings.isNullOrEmpty(datum) || datum.length() > MAX_PERSONAL_DATUM) {
      return ImmutableSet.of();
    }
    final String value = datum.toLowerCase(Locale.ROOT).trim();
    Set<String> tokens = new LinkedHashSet<>();
    if (value.length() >= MIN_PERSONAL_TOKEN) {
      tokens.add(value);
    }
    final int at = value.indexOf('@');
    final String local = at >= 0 ? value.substring(0, at) : value;
    if (local.length() >= MIN_PERSONAL_TOKEN) {
      tokens.add(local);
    }
    for (String part : local.split("[^\\p{L}\\p{N}]+")) {
      if (part.length() >= MIN_PERSONAL_TOKEN) {
        tokens.add(part);
      }
    }
    return tokens;
  }

  private static int intProperty(String key, int defaultValue) {
    final String value = Play.configuration == null ? null : Play.configuration.getProperty(key);
    if (Strings.isNullOrEmpty(value)) {
      return defaultValue;
    }
    try {
      return Integer.parseInt(value.trim());
    } catch (NumberFormatException ex) {
      log.warn("Valore non numerico per {}: {}, uso il default {}", key, value, defaultValue);
      return defaultValue;
    }
  }

  @VisibleForTesting
  static Set<String> blocklist() {
    Set<String> list = blocklist;
    if (list == null) {
      list = loadBlocklist();
      blocklist = list;
    }
    return list;
  }

  private static Set<String> loadBlocklist() {
    ImmutableSet.Builder<String> builder = ImmutableSet.builder();
    try (InputStream is = PasswordPolicy.class.getClassLoader().getResourceAsStream(BLOCKLIST)) {
      if (is == null) {
        log.warn("Lista delle password comuni {} non trovata", BLOCKLIST);
        return builder.build();
      }
      BufferedReader reader = new BufferedReader(new InputStreamReader(is,
          StandardCharsets.UTF_8));
      String line;
      while ((line = reader.readLine()) != null) {
        line = line.trim().toLowerCase(Locale.ROOT);
        if (!line.isEmpty() && !line.startsWith("#")) {
          builder.add(line);
          // anche senza simboli, come la password confrontata in isCommon
          final String alphanumeric = line.replaceAll("[^\\p{L}0-9]", "");
          if (!alphanumeric.isEmpty()) {
            builder.add(alphanumeric);
          }
        }
      }
    } catch (IOException ex) {
      log.error("Errore nella lettura della lista delle password comuni {}", BLOCKLIST, ex);
    }
    return builder.build();
  }
}
