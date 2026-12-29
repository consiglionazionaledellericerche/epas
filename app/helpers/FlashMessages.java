/*
 * Copyright (C) 2024  Consiglio Nazionale delle Ricerche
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

package helpers;

import java.util.List;

/**
 * Avvisi da mostrare con il flash, che è salvato in un cookie: oltre circa 4 KB il browser lo
 * scarta e l'operatore non vedrebbe nulla.
 */
public class FlashMessages {

  static final int MAX_LENGTH = 1500;

  private FlashMessages() {
  }

  /**
   * Unisce gli avvisi fino alla lunghezza massima e indica quanti ne restano fuori. Chi chiama
   * deve averli scritti nel log.
   */
  public static String join(List<String> messages) {
    final StringBuilder text = new StringBuilder();
    int shown = 0;
    for (String message : messages) {
      if (text.length() + message.length() > MAX_LENGTH) {
        break;
      }
      text.append(shown == 0 ? "" : ". ").append(message);
      shown++;
    }
    if (shown < messages.size()) {
      text.append(shown == 0 ? "" : ". ").append(String.format(
          "Altri %d avvisi sono nel log dell'applicazione", messages.size() - shown));
    }
    return text.toString();
  }
}
