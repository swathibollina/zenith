package com.pavan.zenith.security;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

// ============================================================================
// THE MODULE'S PROMISE, PROVEN (Task 2.2, Step 1).
//
// The app under test (SecurityTestApplication) has ZERO security code. This
// class proves that adding platform-security and switching it on makes that
// app check all four things on every request:
//
//   signature - tokens here are signed by a TEST key pair generated below;
//               the public half is served from a tiny in-test web server
//               that plays the role of identity-service's /oauth2/jwks page.
//   issuer    - tokens must say iss=http://test-issuer;
//   audience  - tokens must name aud=test-service;
//   time      - expired is out, but a FEW SECONDS of clock disagreement
//               between minting machine and checking machine is forgiven.
//
// Minting our own tokens (instead of booting a whole identity-service) is
// the standard way to test a resource server: it lets us mint PRECISELY
// flawed tokens - wrong audience, wrong issuer, expired - on demand.
// ============================================================================
@SpringBootTest(
    classes = SecurityTestApplication.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "zenith.security.enabled=true",
      "zenith.security.issuer=http://test-issuer",
      "zenith.security.audience=test-service"
    })
class ResourceServerAutoConfigurationTest {

  // The test's own key pair. Private half signs the test tokens; public
  // half is published on the little JWKS server below - exactly the
  // relationship identity-service has with its keystore and /oauth2/jwks.
  private static final RSAKey KEY;

  // A real (tiny) HTTP server standing in for identity-service's public-key
  // page. JDK built-in - no extra dependency.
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

  // The JWKS server's port is picked at runtime, so the property cannot sit
  // in a file - same trick PostgresIntegrationTest uses for the database.
  @DynamicPropertySource
  static void jwksUri(final DynamicPropertyRegistry registry) {
    registry.add(
        "zenith.security.jwks-uri",
        () -> "http://localhost:" + JWKS_SERVER.getAddress().getPort() + "/jwks");
  }

  @LocalServerPort private int port;

  @Test
  void withoutATokenTheDoorIsShut() throws Exception {
    final HttpResponse<String> reply = call(null);
    assertThat(reply.statusCode()).isEqualTo(401);
    // the 401 tells the caller HOW to get in: bring a bearer token
    assertThat(reply.headers().firstValue("WWW-Authenticate").orElseThrow()).startsWith("Bearer");
  }

  @Test
  void aProperTokenOpensTheDoor() throws Exception {
    final String token =
        mint("http://test-issuer", "test-service", Instant.now(), Instant.now().plusSeconds(300));
    final HttpResponse<String> reply = call(token);
    assertThat(reply.statusCode()).isEqualTo(200);
    assertThat(reply.body()).isEqualTo("pong");
  }

  @Test
  void aTokenMintedForAnotherServiceIsRefused() throws Exception {
    // perfectly signed, perfectly fresh, right issuer - wrong door
    final String token =
        mint("http://test-issuer", "orders-service", Instant.now(), Instant.now().plusSeconds(300));
    final HttpResponse<String> reply = call(token);
    assertThat(reply.statusCode()).isEqualTo(401);
    assertThat(reply.headers().firstValue("WWW-Authenticate").orElseThrow())
        .contains("aud lacks 'test-service'");
  }

  @Test
  void aTokenFromAForeignIssuerIsRefused() throws Exception {
    // signed with OUR key but claiming to come from somebody else's
    // authorization server - the issuer check refuses it
    final String token =
        mint("http://someone-else", "test-service", Instant.now(), Instant.now().plusSeconds(300));
    assertThat(call(token).statusCode()).isEqualTo(401);
  }

  @Test
  void anExpiredTokenIsRefused() throws Exception {
    final String token =
        mint(
            "http://test-issuer",
            "test-service",
            Instant.now().minusSeconds(600),
            Instant.now().minusSeconds(300));
    assertThat(call(token).statusCode()).isEqualTo(401);
  }

  @Test
  void aFewSecondsOfClockDisagreementAreForgiven() throws Exception {
    // A token that claims to start 10 seconds IN THE FUTURE - what you see
    // when the minting machine's clock runs slightly ahead of ours. The
    // 30-second skew allowance accepts it; without the allowance this
    // perfectly honest token would bounce with "not valid yet".
    final String token =
        mint(
            "http://test-issuer",
            "test-service",
            Instant.now().plusSeconds(10),
            Instant.now().plusSeconds(310));
    assertThat(call(token).statusCode()).isEqualTo(200);
  }

  // ---------------------------------------------------------------- helpers

  // Sign a token with the test key. Same shape identity-service produces:
  // RS256 signature, key id in the header so the verifier knows which
  // published key to check against.
  private static String mint(
      final String issuer, final String audience, final Instant from, final Instant until)
      throws Exception {
    final JWTClaimsSet claims =
        new JWTClaimsSet.Builder()
            .issuer(issuer)
            .audience(audience)
            .subject("test-caller")
            .issueTime(Date.from(from))
            .notBeforeTime(Date.from(from))
            .expirationTime(Date.from(until))
            .build();
    final SignedJWT jwt =
        new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY.getKeyID()).build(), claims);
    jwt.sign(new RSASSASigner(KEY));
    return jwt.serialize();
  }

  private HttpResponse<String> call(final String bearerToken) throws Exception {
    final HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/ping")).GET();
    if (bearerToken != null) {
      request.header("Authorization", "Bearer " + bearerToken);
    }
    return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
  }
}
