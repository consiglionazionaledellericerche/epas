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
import com.google.common.io.Files;
import com.google.gson.Gson;
import com.sun.net.httpserver.HttpServer;
import common.oauth2.OpenIdConnectClient;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.time.ZonedDateTime;
import java.util.Base64;
import java.util.Date;
import javax.crypto.SecretKey;
import models.JwtToken;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import play.Play;
import play.mvc.Http.Response;
import play.mvc.Router;
import play.mvc.Scope.Session;
import play.test.FunctionalTest;

/**
 * Verifica che i token non validi siano rifiutati senza errori, sia nel controllo pubblico sia
 * nel rinnovo dell'accesso OpenID Connect.
 */
public class SecurityTokensTest extends FunctionalTest {

  private static final String JWT_KEY = "jwt.key";
  private static final String EMAIL = "mario.rossi@example.org";
  private static final String OLD_ID_TOKEN = "vecchio.e30.id";
  private static final String NEW_ID_TOKEN = "nuovo.e30.id";
  private static final SecretKey KEY = Keys.secretKeyFor(SignatureAlgorithm.HS512);
  private static final SecretKey OTHER_KEY = Keys.secretKeyFor(SignatureAlgorithm.HS512);

  private String savedKey;
  private OpenIdConnectClient savedClient;
  private Session savedSession;
  private HttpServer identityProvider;
  private String refreshResponse;

  /**
   * Un identity provider locale, che al rinnovo risponde con refreshResponse, e una sessione
   * il cui access token è scaduto.
   */
  @Before
  public void setup() throws IOException {
    clearCookies();
    savedKey = Play.configuration.getProperty(JWT_KEY);
    savedClient = SecurityTokens.openIdConnectClient;
    savedSession = Session.current.get();
    Play.configuration.setProperty(JWT_KEY, Base64.getEncoder().encodeToString(KEY.getEncoded()));

    identityProvider = HttpServer.create(
        new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    identityProvider.createContext("/token", exchange -> {
      byte[] body = refreshResponse.getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set("Content-Type", "application/json");
      exchange.sendResponseHeaders(200, body.length);
      exchange.getResponseBody().write(body);
      exchange.close();
    });
    identityProvider.start();
    String url = "http://localhost:" + identityProvider.getAddress().getPort();
    File config = File.createTempFile("idp", ".json");
    try {
      Files.asCharSink(config, StandardCharsets.UTF_8).write(new Gson().toJson(ImmutableMap.of(
          "issuer", url, "authorization_endpoint", url + "/auth",
          "token_endpoint", url + "/token", "jwks_uri", url + "/certs")));
      SecurityTokens.openIdConnectClient = new OpenIdConnectClient(
          config.toURI().toString(), () -> url, "epas", "segreto", null, 1, 1);
    } finally {
      config.delete();
    }

    Session session = new Session();
    Session.current.set(session);
    session.put(Resecure.ID_TOKEN, OLD_ID_TOKEN);
    session.put(Resecure.REFRESH_TOKEN, "refresh");
    JwtToken stored = new JwtToken();
    stored.setIdToken(OLD_ID_TOKEN);
    stored.setRefreshToken("refresh");
    stored.setAccessToken(accessToken(KEY, -1));
    SecurityTokens.jwtTokenDao.persist(stored);
  }

  /**
   * Ripristina lo stato condiviso con gli altri test.
   */
  @After
  public void restore() {
    identityProvider.stop(0);
    SecurityTokens.jwtTokenDao.deleteByIdToken(OLD_ID_TOKEN);
    SecurityTokens.jwtTokenDao.deleteByIdToken(NEW_ID_TOKEN);
    Session.current.set(savedSession);
    SecurityTokens.openIdConnectClient = savedClient;
    if (savedKey == null) {
      Play.configuration.remove(JWT_KEY);
    } else {
      Play.configuration.setProperty(JWT_KEY, savedKey);
    }
  }

  private static String accessToken(Key key, int hours) {
    return Jwts.builder().setIssuer(Router.getBaseUrl()).claim("email", EMAIL)
        .setExpiration(Date.from(ZonedDateTime.now().plusHours(hours).toInstant()))
        .signWith(key, SignatureAlgorithm.HS512).compact();
  }

  private void refreshReturns(String accessToken) {
    refreshResponse = new Gson().toJson(ImmutableMap.of("access_token", accessToken,
        "id_token", NEW_ID_TOKEN, "refresh_token", "nuovo-refresh", "expires_in", 300));
  }

  private static void assertInvalidAndSessionCleared() {
    try {
      SecurityTokens.retrieveAndValidateJwtUsername();
    } catch (SecurityTokens.InvalidUsername e) {
      assertNull(Session.current().get(Resecure.ID_TOKEN));
      assertNull(Session.current().get(Resecure.REFRESH_TOKEN));
      assertFalse(SecurityTokens.jwtTokenDao.byIdToken(OLD_ID_TOKEN).isPresent());
      assertFalse(SecurityTokens.jwtTokenDao.byIdToken(NEW_ID_TOKEN).isPresent());
      return;
    }
    fail("Il token non valido è stato accettato");
  }

  @Test
  public void malformedTokensFailWithoutErrors() {
    for (String header : new String[] {"[]", "1", "\"x\"", "true", "null", "{}", "{"}) {
      String encoded = Base64.getUrlEncoder().withoutPadding()
          .encodeToString(header.getBytes(StandardCharsets.UTF_8));
      Response response = GET("/securitytokens/check?token=" + encoded + ".e30.x");
      assertIsOk(response);
      assertContentEquals("fail", response);
    }
  }

  @Test
  public void missingTokenFailsWithoutErrors() {
    Response response = GET("/securitytokens/check");
    assertIsOk(response);
    assertContentEquals("fail", response);
  }

  @Test
  public void validRefreshedTokenIsAccepted() throws Exception {
    refreshReturns(accessToken(KEY, 1));
    assertEquals(EMAIL, SecurityTokens.retrieveAndValidateJwtUsername().orElse(null));
    assertEquals(NEW_ID_TOKEN, Session.current().get(Resecure.ID_TOKEN));
    assertTrue(SecurityTokens.jwtTokenDao.byIdToken(NEW_ID_TOKEN).isPresent());
  }

  @Test
  public void refreshedTokenWithWrongSignatureIsRejected() {
    refreshReturns(accessToken(OTHER_KEY, 1));
    assertInvalidAndSessionCleared();
  }

  @Test
  public void refreshedTokenAlreadyExpiredIsRejected() {
    refreshReturns(accessToken(KEY, -1));
    assertInvalidAndSessionCleared();
  }

  @Test
  public void missingRefreshTokenIsRejected() {
    Session.current().remove(Resecure.REFRESH_TOKEN);
    assertInvalidAndSessionCleared();
  }
}
