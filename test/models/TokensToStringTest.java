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

package models;

import manager.attestati.service.OauthToken;
import org.junit.Test;
import play.test.UnitTest;

/**
 * Il toString dei token OAuth, usato nei messaggi di log, non deve contenere i token.
 */
public class TokensToStringTest extends UnitTest {

  private static final String ID_TOKEN = "id-token-segreto";
  private static final String ACCESS_TOKEN = "access-token-segreto";
  private static final String REFRESH_TOKEN = "refresh-token-segreto";

  @Test
  public void jwtTokenToStringHasNoTokens() {
    JwtToken token = new JwtToken();
    token.setIdToken(ID_TOKEN);
    token.setAccessToken(ACCESS_TOKEN);
    token.setRefreshToken(REFRESH_TOKEN);
    token.scope = "openid";
    assertNoTokens(token.toString());
    assertTrue(token.toString().contains("openid"));
  }

  @Test
  public void oauthTokenToStringHasNoTokens() {
    OauthToken token = new OauthToken();
    token.access_token = ACCESS_TOKEN;
    token.refresh_token = REFRESH_TOKEN;
    token.scope = "openid";
    assertNoTokens(token.toString());
    assertTrue(token.toString().contains("openid"));
  }

  private static void assertNoTokens(String text) {
    assertFalse(text, text.contains(ID_TOKEN));
    assertFalse(text, text.contains(ACCESS_TOKEN));
    assertFalse(text, text.contains(REFRESH_TOKEN));
  }
}
