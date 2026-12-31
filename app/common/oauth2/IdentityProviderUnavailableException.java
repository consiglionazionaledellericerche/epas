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

package common.oauth2;

/**
 * L'identity provider non risponde, o risponde in modo inatteso: non si può sapere se i token
 * dell'utente sono validi. A differenza di un token rifiutato, conviene riprovare più tardi.
 */
public class IdentityProviderUnavailableException extends RuntimeException {

  private static final long serialVersionUID = 4127750183364120957L;

  public IdentityProviderUnavailableException(String message) {
    super(message);
  }

  public IdentityProviderUnavailableException(String message, Throwable cause) {
    super(message, cause);
  }
}
