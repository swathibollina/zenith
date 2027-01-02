package com.pavan.zenith.gateway;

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
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

// ============================================================================
// THE FRONT-DOOR TOKEN CHECK, PROVEN BOTH WAYS.
//
// The gateway starts for real. Behind it: a stub service that records what
// reaches it. Beside it: a tiny test key server playing identity's
// public-key page, so the suite can mint genuinely signed tokens.
//
// The promises:
//   * a GARBAGE token gets 401 at the gateway, and the stub sees NOTHING -
//     the junk was turned away before any forwarding;
//   * no token at all: same;
//   * a properly signed token passes, and the stub receives the request
//     WITH the token still on it - the service behind must re-check it,
//     so the gateway hands it onward untouched;
//   * the login machinery's path stays open without any token (you cannot
//     demand a token from someone on their way to GET a token).
// ============================================================================
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewayTokenPrecheckTest {

  @LocalServerPort private int port;

  @BeforeEach
  void forgetEarlierTraffic() {
    LAST_REQUEST_SEEN_BY_STUB.set(null);
  }

  @Test
  void aGarbageTokenIsTurnedAwayAndNeverForwarded() throws Exception {
    final HttpResponse<String> reply = get("/ping", "this-is-not-a-token");

    assertThat(reply.statusCode()).isEqualTo(401);
    // the whole point: the service behind the door never saw the request
    assertThat(LAST_REQUEST_SEEN_BY_STUB.get()).isNull();
  }

  @Test
  void noTokenAtAllIsAlsoTurnedAway() throws Exception {
    final HttpResponse<String> reply = get("/ping", null);

    assertThat(reply.statusCode()).isEqualTo(401);
    assertThat(LAST_REQUEST_SEEN_BY_STUB.get()).isNull();
  }

  @Test
  void aProperlySignedTokenPassesAndTravelsOnToTheService() throws Exception {
    final HttpResponse<String> reply = get("/ping", mint());

    assertThat(reply.statusCode()).isEqualTo(200);
    // the token is forwarded untouched: the service re-validates it fully,
    // because anything reaching it directly bypasses this door entirely
    assertThat(LAST_REQUEST_SEEN_BY_STUB.get()).startsWith("Bearer ");
  }

  @Test
  void theLoginMachineryStaysOpenWithoutAToken() throws Exception {
    final HttpResponse<String> reply = get("/api/v1/oauth2/token", null);

    // reached the stub (no 401): you cannot demand a token from someone
    // on their way to GET a token
    assertThat(reply.statusCode()).isEqualTo(200);
  }

  // ---------------------------------------------------------------- helpers

  private HttpResponse<String> get(final String path, final String bearer) throws Exception {
    final HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET();
    if (bearer != null) {
      request.header("Authorization", "Bearer " + bearer);
    }
    return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  // A genuinely signed token from the test key - the door checks the
  // signature and expiry, nothing more; the finer checks belong to the
  // services behind it.
  private static String mint() throws Exception {
    final JWTClaimsSet claims =
        new JWTClaimsSet.Builder()
            .subject("any-caller")
            .issueTime(Date.from(Instant.now()))
            .expirationTime(Date.from(Instant.now().plusSeconds(300)))
            .build();
    final SignedJWT jwt =
        new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY.getKeyID()).build(), claims);
    jwt.sign(new RSASSASigner(KEY));
    return jwt.serialize();
  }

  // The stub service: records the Authorization header of the last request
  // that REACHED it (null = nothing got through), answers "pong".
  static final HttpServer STUB;
  static final AtomicReference<String> LAST_REQUEST_SEEN_BY_STUB = new AtomicReference<>();

  // The test's own key pair and a tiny web server playing identity's
  // public-key page - same scaffolding as the services' security suites.
  static final RSAKey KEY;
  static final HttpServer JWKS_SERVER;

  static {
    try {
      STUB = HttpServer.create(new InetSocketAddress(0), 0);
      STUB.createContext(
          "/",
          exchange -> {
            LAST_REQUEST_SEEN_BY_STUB.set(
                exchange.getRequestHeaders().getFirst("Authorization") == null
                    ? "no-authorization-header"
                    : exchange.getRequestHeaders().getFirst("Authorization"));
            final byte[] body = "pong".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
              out.write(body);
            }
          });
      STUB.start();

      KEY = new RSAKeyGenerator(2048).keyID("test-key").generate();
      final byte[] jwks = new JWKSet(KEY.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
      JWKS_SERVER = HttpServer.create(new InetSocketAddress(0), 0);
      JWKS_SERVER.createContext(
          "/jwks",
          exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, jwks.length);
            try (OutputStream out = exchange.getResponseBody()) {
              out.write(jwks);
            }
          });
      JWKS_SERVER.start();
    } catch (final Exception e) {
      throw new IllegalStateException("could not start the test servers", e);
    }
  }

  // Routes for this suite (the table is replaced whole, as always): the
  // guarded /ping route and the deliberately-open login-machinery path,
  // both pointing at the stub. Security ON, keys from the test key server.
  @DynamicPropertySource
  static void doorsAndKeys(final DynamicPropertyRegistry registry) {
    final String stubUri = "http://localhost:" + STUB.getAddress().getPort();
    registry.add("spring.cloud.gateway.server.webflux.routes[0].id", () -> "guarded-echo");
    registry.add("spring.cloud.gateway.server.webflux.routes[0].uri", () -> stubUri);
    registry.add(
        "spring.cloud.gateway.server.webflux.routes[0].predicates[0]", () -> "Path=/ping/**");
    registry.add("spring.cloud.gateway.server.webflux.routes[1].id", () -> "open-login-door");
    registry.add("spring.cloud.gateway.server.webflux.routes[1].uri", () -> stubUri);
    registry.add(
        "spring.cloud.gateway.server.webflux.routes[1].predicates[0]",
        () -> "Path=/api/v1/oauth2/**");

    registry.add("zenith.security.enabled", () -> "true");
    registry.add(
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
        () -> "http://localhost:" + JWKS_SERVER.getAddress().getPort() + "/jwks");
  }
}
