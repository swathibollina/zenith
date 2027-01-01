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
import com.pavan.zenith.catalog.adapter.out.persistence.EventJpaRepository;
import com.pavan.zenith.testing.integration.PostgresIntegrationTest;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

// ============================================================================
// TWO ORGANIZATIONS, ONE TABLE: DOES EITHER EVER SEE THE OTHER'S ROWS?
//
// Every organization's events live in the SAME event table; the only wall
// between them is the org_id column and the discipline of filtering on it.
// This suite runs with the security guard ON, mints tokens for two made-up
// organizations, and checks the wall from both sides:
//
//   * each organization's event list contains its own events and NEVER the
//     other's;
//   * asking for the other organization's event BY ITS EXACT ID answers
//     404 - not 403. The difference matters: 403 ("forbidden") would
//     confirm to a guessing attacker that the id exists; 404 ("not found")
//     reveals nothing. For you, the other tenant's rows simply do not
//     exist;
//   * the owner stamp on a new row comes from the TOKEN, not from anything
//     the client sent in the request body - bodies can be typed by anyone,
//     tokens are signed by identity-service.
// ============================================================================
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class EventTenantIsolationIntegrationTest extends PostgresIntegrationTest {

  // Two customer organizations, as they would appear in real tokens (the
  // org_id claim carries the organization's UUID from identity's database).
  private static final String ORG_A = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
  private static final String ORG_B = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";

  @LocalServerPort private int port;

  // Backstage door straight to the table, to inspect the stamped owner.
  @Autowired private EventJpaRepository jpa;

  @Test
  void eachOrganizationSeesOnlyItsOwnEvents() throws Exception {
    createEvent("Aurora Nights", mint(ORG_A));
    createEvent("Borealis Beats", mint(ORG_B));

    final String listSeenByA = list(mint(ORG_A));
    assertThat(listSeenByA).contains("Aurora Nights");
    assertThat(listSeenByA).doesNotContain("Borealis Beats");

    final String listSeenByB = list(mint(ORG_B));
    assertThat(listSeenByB).contains("Borealis Beats");
    assertThat(listSeenByB).doesNotContain("Aurora Nights");
  }

  @Test
  void anotherOrganizationsEventIsNotFoundNotForbidden() throws Exception {
    final UUID eventOfA = createEvent("Aurora Nights", mint(ORG_A));

    // the owner sees it
    assertThat(getById(eventOfA, mint(ORG_A)).statusCode()).isEqualTo(200);

    // the other organization, asking with the EXACT id: 404, as if the row
    // did not exist - because for this caller, it does not
    assertThat(getById(eventOfA, mint(ORG_B)).statusCode()).isEqualTo(404);
  }

  @Test
  void theOwnerStampComesFromTheVerifiedToken() throws Exception {
    final UUID id = createEvent("Aurora Nights", mint(ORG_A));

    // straight into the table: the new row carries org A's id, read from
    // the token - the request body never mentioned any organization
    assertThat(jpa.findById(id).orElseThrow().getOrgId()).isEqualTo(UUID.fromString(ORG_A));
  }

  // ---------------------------------------------------------------- helpers

  private UUID createEvent(final String title, final String token) throws Exception {
    final Instant start = Instant.now().plus(Duration.ofDays(60));
    final String body =
        """
        {
          "title": "%s",
          "venueTimezone": "Asia/Kolkata",
          "startsAt": "%s",
          "endsAt": "%s",
          "salesStartAt": "%s"
        }
        """
            .formatted(title, start, start.plus(Duration.ofHours(3)), Instant.now());
    final HttpResponse<String> reply =
        HttpClient.newHttpClient()
            .send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/events"))
                    .header("Authorization", "Bearer " + token)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build(),
                HttpResponse.BodyHandlers.ofString());
    assertThat(reply.statusCode()).isEqualTo(201);
    final String location = reply.headers().firstValue("Location").orElseThrow();
    return UUID.fromString(location.substring(location.lastIndexOf('/') + 1));
  }

  private String list(final String token) throws Exception {
    return get("/api/events", token).body();
  }

  private HttpResponse<String> getById(final UUID id, final String token) throws Exception {
    return get("/api/events/" + id, token);
  }

  private HttpResponse<String> get(final String path, final String token) throws Exception {
    return HttpClient.newHttpClient()
        .send(
            HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + token)
                .GET()
                .build(),
            HttpResponse.BodyHandlers.ofString());
  }

  // Sign a fresh, valid token for a member of the given organization.
  private static String mint(final String orgId) throws Exception {
    final JWTClaimsSet claims =
        new JWTClaimsSet.Builder()
            .issuer("http://test-issuer")
            .audience("catalog-service")
            .subject("member-of-" + orgId.substring(0, 8))
            .claim("org_id", orgId)
            .issueTime(Date.from(Instant.now()))
            .expirationTime(Date.from(Instant.now().plusSeconds(300)))
            .build();
    final SignedJWT jwt =
        new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY.getKeyID()).build(), claims);
    jwt.sign(new RSASSASigner(KEY));
    return jwt.serialize();
  }

  // The test's own key pair and a tiny web server playing identity's
  // public-key page - same scaffolding as the other security suites.
  static final RSAKey KEY;
  static final HttpServer JWKS_SERVER;

  static {
    try {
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
      throw new IllegalStateException("could not start the test JWKS server", e);
    }
  }

  // The guard, ON for this suite (a dynamic property outranks the base
  // class's "off" default).
  @DynamicPropertySource
  static void securityOnForThisSuite(final DynamicPropertyRegistry registry) {
    registry.add("zenith.security.enabled", () -> "true");
    registry.add("zenith.security.issuer", () -> "http://test-issuer");
    registry.add(
        "zenith.security.jwks-uri",
        () -> "http://localhost:" + JWKS_SERVER.getAddress().getPort() + "/jwks");
  }
}
