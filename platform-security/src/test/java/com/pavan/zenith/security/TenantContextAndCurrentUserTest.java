package com.pavan.zenith.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

// ============================================================================
// "WHO IS CALLING?" AND "FOR WHICH ORGANIZATION?" - PROVEN.
//
// The app under test has zero security code and zero token parsing. These
// tests prove that, with platform-security switched on:
//
//   * a controller that declares a CurrentUser parameter receives the
//     verified caller - name, organization, roles - with no lookup code;
//   * TenantContext holds the caller's organization DURING the request;
//   * a caller without an organization is refused (403) by require(),
//     never served guessed data;
//   * the organization pocket is emptied when the request ends - even when
//     the request dies with an exception. Server threads are reused, so a
//     leftover value would hand the next caller somebody else's tenant.
//
// Tokens are minted by the test itself with its own key pair, and the
// public half is served by a tiny in-test web server standing in for
// identity-service's key page - so we can shape each token's claims
// exactly (with an organization, without one, ...).
// ============================================================================
@SpringBootTest(
    classes = SecurityTestApplication.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "zenith.security.enabled=true",
      "zenith.security.issuer=http://test-issuer",
      "zenith.security.audience=test-service"
    })
class TenantContextAndCurrentUserTest {

  // The test's own key pair; the private half signs the test tokens.
  private static final RSAKey KEY;

  // A real (tiny) HTTP server playing identity-service's public-key page.
  private static final HttpServer JWKS_SERVER;

  static {
    try {
      KEY = new RSAKeyGenerator(2048).keyID("test-key").generate();
      final byte[] body = new JWKSet(KEY.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
      JWKS_SERVER = HttpServer.create(new InetSocketAddress(0), 0);
      JWKS_SERVER.createContext(
          "/jwks",
          exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
              out.write(body);
            }
          });
      JWKS_SERVER.start();
    } catch (final Exception e) {
      throw new IllegalStateException("could not start the test JWKS server", e);
    }
  }

  @DynamicPropertySource
  static void jwksUri(final DynamicPropertyRegistry registry) {
    registry.add(
        "zenith.security.jwks-uri",
        () -> "http://localhost:" + JWKS_SERVER.getAddress().getPort() + "/jwks");
  }

  @LocalServerPort private int port;

  // The filter unit tests below park a caller in SecurityContextHolder by
  // hand; never leave it behind for other tests.
  @AfterEach
  void cleanSecurityContext() {
    SecurityContextHolder.clearContext();
  }

  // ------------------------------------------------- through real HTTP

  @Test
  void aControllerReceivesTheCallerWithoutAnyLookupCode() throws Exception {
    final String token =
        mint(Map.of("org_id", "org-123", "roles", List.of("ADMIN"), "permissions", List.of()));
    final HttpResponse<String> reply = call("/whoami", token);
    assertThat(reply.statusCode()).isEqualTo(200);
    // everything here came straight out of the verified token
    assertThat(reply.body()).isEqualTo("test-caller @ org-123 roles=[ADMIN]");
  }

  @Test
  void tenantContextHoldsTheOrganizationDuringTheRequest() throws Exception {
    final String token = mint(Map.of("org_id", "org-123"));
    final HttpResponse<String> reply = call("/tenant", token);
    assertThat(reply.statusCode()).isEqualTo(200);
    assertThat(reply.body()).isEqualTo("org-123");
  }

  @Test
  void aCallerWithoutAnOrganizationIsRefusedNotGuessed() throws Exception {
    // a perfectly valid token - just no org_id, like a machine caller's
    final String token = mint(Map.of());
    final HttpResponse<String> reply = call("/tenant", token);
    assertThat(reply.statusCode()).isEqualTo(403);
  }

  // --------------------------------------- the filter's cleanup promise

  @Test
  void theOrganizationIsVisibleDuringTheRequestAndGoneAfter() throws Exception {
    parkVerifiedCallerWithOrganization("org-9");
    final TenantContextFilter filter = new TenantContextFilter();

    // the "rest of the request": assert the pocket is filled while it runs
    filter.doFilter(
        new MockHttpServletRequest(),
        new MockHttpServletResponse(),
        (request, response) -> assertThat(TenantContext.get()).contains("org-9"));

    // the request is over - the pocket must be empty again
    assertThat(TenantContext.get()).isEmpty();
  }

  @Test
  void theOrganizationIsClearedEvenWhenTheRequestDiesWithAnException() throws Exception {
    parkVerifiedCallerWithOrganization("org-9");
    final TenantContextFilter filter = new TenantContextFilter();

    assertThatThrownBy(() ->
            filter.doFilter(
                new MockHttpServletRequest(),
                new MockHttpServletResponse(),
                (request, response) -> {
                  throw new IllegalStateException("the request blew up halfway");
                }))
        .isInstanceOf(IllegalStateException.class);

    // even then: no leftovers for the next request on this thread
    assertThat(TenantContext.get()).isEmpty();
  }

  // ---------------------------------------------------------------- helpers

  // Place a verified caller in SecurityContextHolder by hand - the state
  // the token check would have produced - so the filter can be exercised
  // alone, without a web server.
  private static void parkVerifiedCallerWithOrganization(final String organizationId) {
    final Jwt jwt =
        Jwt.withTokenValue("unused")
            .header("alg", "RS256")
            .subject("test-caller")
            .claim("org_id", organizationId)
            .build();
    SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
  }

  // Sign a fresh, valid token (right issuer, right audience, alive for five
  // minutes) carrying the given extra claims.
  private static String mint(final Map<String, Object> extraClaims) throws Exception {
    final JWTClaimsSet.Builder claims =
        new JWTClaimsSet.Builder()
            .issuer("http://test-issuer")
            .audience("test-service")
            .subject("test-caller")
            .issueTime(Date.from(Instant.now()))
            .expirationTime(Date.from(Instant.now().plusSeconds(300)));
    extraClaims.forEach(claims::claim);
    final SignedJWT jwt =
        new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY.getKeyID()).build(),
            claims.build());
    jwt.sign(new RSASSASigner(KEY));
    return jwt.serialize();
  }

  private HttpResponse<String> call(final String path, final String bearerToken) throws Exception {
    final HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Authorization", "Bearer " + bearerToken)
            .GET()
            .build();
    return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
  }
}
