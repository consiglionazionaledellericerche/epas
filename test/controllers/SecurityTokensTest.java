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
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import common.oauth2.IdentityProviderUnavailableException;
import common.oauth2.OpenIdConnectClient;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import java.io.File;
import java.io.IOException;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.security.KeyPair;
import java.security.interfaces.RSAPublicKey;
import java.time.ZonedDateTime;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.SecretKey;
import models.JwtToken;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import play.Play;
import play.mvc.Http.Request;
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

  private static final KeyPair IDP_KEYS = Keys.keyPairFor(SignatureAlgorithm.RS256);
  private static final String KEY_ID = "chiave-idp";

  private String savedKey;
  private OpenIdConnectClient savedClient;
  private Session savedSession;
  private Request savedRequest;
  private HttpServer identityProvider;
  private String identityProviderUrl;
  private String refreshResponse;
  private int tokenStatus;
  private int tokenRequests;
  private int certsStatus;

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
    refreshResponse = "{}";
    tokenStatus = 200;
    tokenRequests = 0;
    certsStatus = 200;
    savedRequest = Request.current();
    Request.current.set(newRequest());
    identityProvider.createContext("/token",
        exchange -> {
          tokenRequests++;
          respond(exchange, tokenStatus, refreshResponse);
        });
    identityProvider.createContext("/certs", exchange -> respond(exchange, certsStatus, jwks()));
    identityProvider.start();
    String url = "http://127.0.0.1:" + identityProvider.getAddress().getPort();
    identityProviderUrl = url;
    File config = File.createTempFile("idp", ".json");
    try {
      Files.asCharSink(config, StandardCharsets.UTF_8).write(new Gson().toJson(ImmutableMap.of(
          "issuer", url, "authorization_endpoint", url + "/auth",
          "token_endpoint", url + "/token", "jwks_uri", url + "/certs",
          "scopes_supported", new String[] {"openid"})));
      SecurityTokens.openIdConnectClient = new OpenIdConnectClient(
          config.toURI().toString(), () -> url, "epas", "segreto", null, 1, 1);
      Resecure.openIdConnectClient = SecurityTokens.openIdConnectClient;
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
    if (identityProvider != null) {
      identityProvider.stop(0);
    }
    SecurityTokens.jwtTokenDao.deleteByIdToken(OLD_ID_TOKEN);
    SecurityTokens.jwtTokenDao.deleteByIdToken(NEW_ID_TOKEN);
    Session.current.set(savedSession);
    Request.current.set(savedRequest);
    SecurityTokens.openIdConnectClient = savedClient;
    Resecure.openIdConnectClient = savedClient;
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

  /**
   * Un access token come quelli di Keycloak, firmato con la chiave pubblicata in /certs.
   */
  private String oidcAccessToken(String keyId) {
    return Jwts.builder().setHeaderParam("kid", keyId).setIssuer(identityProviderUrl)
        .claim("azp", "epas").claim("typ", "Bearer").claim("email", EMAIL)
        .setExpiration(Date.from(ZonedDateTime.now().plusHours(1).toInstant()))
        .signWith(IDP_KEYS.getPrivate(), SignatureAlgorithm.RS256).compact();
  }

  private static String jwks() {
    RSAPublicKey key = (RSAPublicKey) IDP_KEYS.getPublic();
    return new Gson().toJson(ImmutableMap.of("keys", new Object[] {ImmutableMap.of(
        "kty", "RSA", "kid", KEY_ID, "use", "sig",
        "n", base64(key.getModulus()), "e", base64(key.getPublicExponent()))}));
  }

  private static String base64(BigInteger value) {
    return Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray());
  }

  private static void respond(HttpExchange exchange, int status, String content)
      throws IOException {
    byte[] body = content.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, body.length);
    exchange.getResponseBody().write(body);
    exchange.close();
  }

  private void refreshReturns(String accessToken) {
    refreshReturns(accessToken, NEW_ID_TOKEN, "nuovo-refresh");
  }

  private void refreshReturns(String accessToken, String idToken, String refreshToken) {
    Map<String, Object> response = new HashMap<>();
    response.put("access_token", accessToken);
    response.put("id_token", idToken);
    response.put("refresh_token", refreshToken);
    response.put("expires_in", 300);
    // i valori null non vengono scritti
    refreshResponse = new Gson().toJson(response);
  }

  private static void assertUnavailableButSessionKept(String idToken) throws Exception {
    try {
      SecurityTokens.retrieveAndValidateJwtUsername();
      fail("L'identity provider non disponibile non è stato segnalato");
    } catch (IdentityProviderUnavailableException e) {
      // la sessione resta
    }
    assertEquals(idToken, Session.current().get(Resecure.ID_TOKEN));
    assertTrue(SecurityTokens.jwtTokenDao.byIdToken(idToken).isPresent());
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

  @Test
  public void refreshRefusedByIdentityProviderIsRejected() {
    tokenStatus = 400;
    refreshResponse = "{\"error\":\"invalid_grant\"}";
    assertInvalidAndSessionCleared();
  }

  @Test
  public void refreshedTokenSignedByIdentityProviderIsAccepted() throws Exception {
    refreshReturns(oidcAccessToken(KEY_ID));
    assertEquals(EMAIL, SecurityTokens.retrieveAndValidateJwtUsername().orElse(null));
  }

  @Test
  public void refreshedTokenWithUnknownKeyIsRejected() {
    refreshReturns(oidcAccessToken("altra-chiave"));
    assertInvalidAndSessionCleared();
  }

  @Test
  public void sessionSurvivesIdentityProviderErrors() throws Exception {
    tokenStatus = 503;
    assertUnavailableButSessionKept(OLD_ID_TOKEN);
    tokenStatus = 200;
    refreshResponse = "<html>manutenzione</html>";
    assertUnavailableButSessionKept(OLD_ID_TOKEN);
    refreshReturns(oidcAccessToken(KEY_ID));
    assertEquals(EMAIL, SecurityTokens.retrieveAndValidateJwtUsername().orElse(null));
  }

  @Test
  public void sessionSurvivesUnreachableIdentityProvider() throws Exception {
    identityProvider.stop(0);
    assertUnavailableButSessionKept(OLD_ID_TOKEN);
  }

  /**
   * Il token rinnovato è conservato anche se le chiavi non sono disponibili, perché il refresh
   * token usato può non valere più.
   */
  @Test
  public void refreshedTokenIsKeptUntilKeysAreAvailable() throws Exception {
    certsStatus = 503;
    refreshReturns(oidcAccessToken(KEY_ID));
    assertUnavailableButSessionKept(NEW_ID_TOKEN);
    assertEquals("nuovo-refresh", Session.current().get(Resecure.REFRESH_TOKEN));
    tokenStatus = 400;
    assertUnavailableButSessionKept(NEW_ID_TOKEN);
    certsStatus = 200;
    assertEquals(EMAIL, SecurityTokens.retrieveAndValidateJwtUsername().orElse(null));
  }

  @Test
  public void refreshWithoutOptionalTokensKeepsTheCurrentOnes() throws Exception {
    refreshReturns(accessToken(KEY, 1), null, null);
    assertEquals(EMAIL, SecurityTokens.retrieveAndValidateJwtUsername().orElse(null));
    assertEquals(OLD_ID_TOKEN, Session.current().get(Resecure.ID_TOKEN));
    assertEquals("refresh", Session.current().get(Resecure.REFRESH_TOKEN));
    // il token scaduto è stato sostituito: la lettura successiva non rinnova di nuovo
    tokenStatus = 400;
    assertEquals(EMAIL, SecurityTokens.retrieveAndValidateJwtUsername().orElse(null));
  }

  @Test
  public void idTokenWithUrlSafeCharactersIsAccepted() {
    String payload = Base64.getUrlEncoder().withoutPadding()
        .encodeToString("{\"xa\":\"oà\"}".getBytes(StandardCharsets.UTF_8));
    assertTrue(payload, payload.contains("_"));
    refreshReturns(accessToken(KEY, 1), "a." + payload + ".b", null);
    assertNotNull(SecurityTokens.openIdConnectClient.retrieveRefreshToken("refresh"));
    assertNotNull(SecurityTokens.openIdConnectClient.retrieveAccessToken("code", "s", "s"));
  }

  @Test
  public void loginWithoutIdTokenIsRejected() {
    refreshReturns(accessToken(KEY, 1), null, "refresh");
    assertNull(SecurityTokens.openIdConnectClient.retrieveAccessToken("code", "s", "s"));
  }

  @Test
  public void loginWithoutRefreshTokenIsStored() {
    refreshReturns(accessToken(KEY, 1), NEW_ID_TOKEN, null);
    SecurityTokens.setJwtSession(
        SecurityTokens.openIdConnectClient.retrieveAccessToken("code", "s", "s"));
    assertEquals(NEW_ID_TOKEN, Session.current().get(Resecure.ID_TOKEN));
    assertNull(Session.current().get(Resecure.REFRESH_TOKEN));
  }

  @Test
  public void currentJwtSurvivesIdentityProviderErrors() {
    tokenStatus = 503;
    refreshResponse = "<html>manutenzione</html>";
    assertTrue(SecurityTokens.getCurrentJwt().isPresent());
    // nella stessa richiesta non si riprova, nella successiva sì
    assertTrue(SecurityTokens.getCurrentJwt().isPresent());
    assertEquals(1, tokenRequests);
    Request.current.set(newRequest());
    assertTrue(SecurityTokens.getCurrentJwt().isPresent());
    assertEquals(2, tokenRequests);
  }

  /**
   * Dopo il rinnovo si conservano la scadenza e il nuovo refresh token: la seconda lettura non
   * rinnova di nuovo.
   */
  @Test
  public void currentJwtIsRefreshedOnce() {
    String accessToken = accessToken(KEY, 1);
    refreshReturns(accessToken);
    assertEquals(accessToken, SecurityTokens.getCurrentJwt().get());
    assertEquals("nuovo-refresh", Session.current().get(Resecure.REFRESH_TOKEN));
    refreshReturns(accessToken(OTHER_KEY, 1));
    assertEquals(accessToken, SecurityTokens.getCurrentJwt().get());
  }

  /**
   * La risposta al ritorno dall'identity provider, con lo stato generato da /oauth/login.
   */
  private static Response loginCallback() {
    String location = GET("/oauth/login").getHeader("Location");
    Matcher state = Pattern.compile("[?&]state=([^&]+)").matcher(location);
    assertTrue(location, state.find());
    return GET("/oauth/callback?code=codice&state=" + state.group(1));
  }

  private static void assertTemporaryProblem(Response response) {
    assertStatus(302, response);
    assertContentMatch("server non (è|&egrave;) al momento disponibile", GET("/login"));
  }

  @Test
  public void loginExplainsThatIdentityProviderIsUnavailable() {
    // senza utente si va al login, che conserva la pagina richiesta
    assertStatus(302, GET("/stampings/stampings"));
    tokenStatus = 503;
    assertTemporaryProblem(loginCallback());
    // al secondo tentativo l'errore è lo stesso e la pagina richiesta è ancora conservata
    Response retry = loginCallback();
    assertStatus(302, retry);
    assertTrue(retry.cookies.get("PLAY_FLASH").value,
        retry.cookies.get("PLAY_FLASH").value.contains("stampings"));
  }

  @Test
  public void loginExplainsThatKeysAreUnavailable() {
    certsStatus = 503;
    refreshReturns(oidcAccessToken(KEY_ID));
    assertTemporaryProblem(loginCallback());
  }

  @Test
  public void loginOfUnknownUserIsExplained() {
    refreshReturns(oidcAccessToken(KEY_ID));
    assertStatus(302, loginCallback());
    assertContentMatch("non associato", GET("/login"));
  }

  /**
   * Un id token invariato non lascia nel db il token scaduto, che potrebbe essere riletto.
   */
  @Test
  public void refreshWithSameIdTokenReplacesTheExpiredToken() throws Exception {
    refreshReturns(accessToken(KEY, 1), OLD_ID_TOKEN, "nuovo-refresh");
    assertEquals(EMAIL, SecurityTokens.retrieveAndValidateJwtUsername().orElse(null));
    assertEquals(1, SecurityTokens.jwtTokenDao.deleteByIdToken(OLD_ID_TOKEN));
  }
}
