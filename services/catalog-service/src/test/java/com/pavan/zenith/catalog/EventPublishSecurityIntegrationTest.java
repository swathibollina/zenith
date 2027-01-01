package com.pavan.zenith.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.pavan.zenith.catalog.application.port.out.EventRepository;
import com.pavan.zenith.catalog.domain.model.Event;
import com.pavan.zenith.testing.integration.PostgresIntegrationTest;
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
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

// ============================================================================
// THE FIRST SECURITY-ON TEST IN THIS SERVICE: WHO MAY PUBLISH?
//
// Every other integration suite here runs with the guard switched off (the
// base class turns it off, so business tests stay about business). This
// suite turns it back ON - the subclass's property below is registered
// later than the base class's, so it wins - and pins the full authorization
// story of ONE action, publish:
//
//   no token                        -> 401 (who are you?)
//   valid token, wrong permissions  -> 403 (you, yes - this action, no)
//   valid token with events:publish -> the event goes on sale
//
// 401 versus 403 is the distinction to keep: 401 means "not authenticated",
// 403 means "authenticated, not allowed". The refused attempts also leave
// the event UNTOUCHED in the database - the rule sits on the use case, so
// a refusal means the method body never even started.
//
// Tokens are minted by the test itself (own key pair; a tiny in-test web
// server plays identity's public-key page), so each test shapes the
// permissions list exactly.
// ============================================================================
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class EventPublishSecurityIntegrationTest extends PostgresIntegrationTest {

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

  // The guard, back ON for this suite only. A dynamic property always
  // outranks the base class's @TestPropertySource "off" default - that
  // layering is exactly how dedicated security suites are meant to opt in.
  // Audience stays what the service's own application.yml declares:
  // catalog-service.
  @DynamicPropertySource
  static void securityOnForThisSuite(final DynamicPropertyRegistry registry) {
    registry.add("zenith.security.enabled", () -> "true");
    registry.add("zenith.security.issuer", () -> "http://test-issuer");
    registry.add(
        "zenith.security.jwks-uri",
        () -> "http://localhost:" + JWKS_SERVER.getAddress().getPort() + "/jwks");
  }

  @LocalServerPort private int port;

  // Backstage door for planting a publishable draft - same port the
  // application itself uses.
  @Autowired private EventRepository repository;

  @Test
  void withoutATokenPublishingIsNotEvenConsidered() throws Exception {
    final UUID id = aPublishableDraft();

    final HttpResponse<String> reply = publish(id, null);

    assertThat(reply.statusCode()).isEqualTo(401); // not authenticated
    assertThat(statusOf(id)).isEqualTo(Event.Status.DRAFT); // untouched
  }

  @Test
  void aVerifiedCallerWithoutThePermissionIsRefused() throws Exception {
    final UUID id = aPublishableDraft();

    // a perfectly valid caller - just without the one permission that counts
    final HttpResponse<String> reply = publish(id, mint(List.of("events:read", "orders:write")));

    assertThat(reply.statusCode()).isEqualTo(403); // authenticated, not allowed
    // the rule sits on the use case: its body never started, the draft is
    // exactly as it was
    assertThat(statusOf(id)).isEqualTo(Event.Status.DRAFT);
  }

  @Test
  void theExactPermissionOpensExactlyThisAction() throws Exception {
    final UUID id = aPublishableDraft();

    final HttpResponse<String> reply = publish(id, mint(List.of("events:publish")));

    assertThat(reply.statusCode()).isEqualTo(204);
    assertThat(statusOf(id)).isEqualTo(Event.Status.PUBLISHED); // on sale
  }

  // ---------------------------------------------------------------- helpers

  // A draft with one price tier (the domain refuses to publish without one).
  // Dates RELATIVE to the real clock, not the fixture's pinned defaults:
  // this suite publishes through the live application, which judges the
  // sales-start rule against real time - a pinned "future" date silently
  // becomes the past one midnight, and the publish starts failing with 409.
  // (It happened: the old pinned date expired on 2027-01-01.)
  private UUID aPublishableDraft() {
    final Event event =
        EventFixtures.aPublishableDraftAround(Instant.now())
            .addTier(EventFixtures.premium())
            .build();
    repository.save(event);
    return event.id();
  }

  private Event.Status statusOf(final UUID id) {
    return repository.findById(id).orElseThrow().status();
  }

  private HttpResponse<String> publish(final UUID id, final String bearerToken) throws Exception {
    final HttpRequest.Builder request =
        HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/api/events/" + id + "/publish"))
            .POST(HttpRequest.BodyPublishers.noBody());
    if (bearerToken != null) {
      request.header("Authorization", "Bearer " + bearerToken);
    }
    return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  // Sign a fresh, valid token (right issuer, right audience, five minutes)
  // carrying exactly the given permissions.
  private static String mint(final List<String> permissions) throws Exception {
    final JWTClaimsSet claims =
        new JWTClaimsSet.Builder()
            .issuer("http://test-issuer")
            .audience("catalog-service")
            .subject("test-caller")
            .claim("permissions", permissions)
            .issueTime(Date.from(Instant.now()))
            .expirationTime(Date.from(Instant.now().plusSeconds(300)))
            .build();
    final SignedJWT jwt =
        new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY.getKeyID()).build(), claims);
    jwt.sign(new RSASSASigner(KEY));
    return jwt.serialize();
  }
}
