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
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

// ============================================================================
// THE POCKET ITSELF: SecurityContextHolder, OPENED AND PROBED.
//
// When the token check passes, the verified caller is parked in
// SecurityContextHolder - a ThreadLocal, i.e. a variable with a separate
// value per thread. Everything downstream reads from this ONE place: the
// @AuthenticationPrincipal shortcut, our CurrentUser resolver, our
// TenantContextFilter. These tests pin the pocket's defining behaviours:
//
//   * WRITE-THEN-READ: after the token check, the pocket holds a
//     JwtAuthenticationToken naming the caller - and the
//     @AuthenticationPrincipal shortcut hands a controller THE SAME OBJECT
//     the pocket holds (object identity, not a copy);
//   * EMPTY BY DEFAULT: on a thread where authentication never happened,
//     the pocket holds null - not an error, just nothing;
//   * PER-THREAD: a caller parked on one thread is INVISIBLE from another
//     thread. This is the property that lets one server juggle many
//     requests at once without ever mixing up their callers.
//
// (A fourth behaviour was captured live in the TRACE log: a request with
// NO token gets labelled "anonymousUser" by AnonymousAuthenticationFilter
// at position 11, so by the end of the chain the pocket is never simply
// empty for a real request - it holds either a verified caller or the
// explicit anonymous label.)
// ============================================================================
@SpringBootTest(
    classes = SecurityTestApplication.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "zenith.security.enabled=true",
      "zenith.security.issuer=http://test-issuer",
      "zenith.security.audience=test-service"
    })
class SecurityContextHolderTest {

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

  // Some tests park a caller in the pocket by hand; never leave one behind.
  @AfterEach
  void cleanSecurityContext() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void theShortcutAndTheRawPocketHandOutTheSameObject() throws Exception {
    // A real request with a real (test-signed) token. The /context endpoint
    // reads the pocket by hand AND via @AuthenticationPrincipal, and
    // reports whether both gave the same object.
    final HttpResponse<String> reply = call("/context", mint());
    assertThat(reply.statusCode()).isEqualTo(200);
    assertThat(reply.body()).isEqualTo("JwtAuthenticationToken name=test-caller sameObject=true");
  }

  @Test
  void whereAuthenticationNeverHappenedThePocketHoldsNothing() {
    // This test thread never authenticated anything - and the pocket is
    // honestly empty: null, not an anonymous label, not an error. The
    // anonymous label only appears inside a request, applied by a filter.
    final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    assertThat(authentication).isNull();
  }

  @Test
  void eachThreadSeesOnlyItsOwnCaller() throws Exception {
    // Park a caller in THIS thread's pocket...
    SecurityContextHolder.getContext().setAuthentication(verifiedCaller("thread-one-caller"));

    // ...then look into the pocket FROM A DIFFERENT THREAD.
    final AtomicReference<Authentication> seenByOtherThread = new AtomicReference<>();
    final Thread other =
        new Thread(
            () -> seenByOtherThread.set(SecurityContextHolder.getContext().getAuthentication()));
    other.start();
    other.join();

    // The other thread sees NOTHING - pockets are strictly per-thread.
    assertThat(seenByOtherThread.get()).isNull();
    // And this thread still sees its own caller, undisturbed.
    assertThat(SecurityContextHolder.getContext().getAuthentication().getName())
        .isEqualTo("thread-one-caller");
  }

  // ---------------------------------------------------------------- helpers

  // A hand-built verified caller, the same shape the token check produces.
  private static Authentication verifiedCaller(final String name) {
    final Jwt jwt = Jwt.withTokenValue("unused").header("alg", "RS256").subject(name).build();
    return new JwtAuthenticationToken(jwt);
  }

  // Sign a fresh, valid token: right issuer, right audience, five minutes.
  private static String mint() throws Exception {
    final JWTClaimsSet claims =
        new JWTClaimsSet.Builder()
            .issuer("http://test-issuer")
            .audience("test-service")
            .subject("test-caller")
            .issueTime(Date.from(Instant.now()))
            .expirationTime(Date.from(Instant.now().plusSeconds(300)))
            .build();
    final SignedJWT jwt =
        new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY.getKeyID()).build(), claims);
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
