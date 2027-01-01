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
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

// ============================================================================
// THE IDOR REHEARSAL: A NAMED ATTACK, STAGED AGAINST OURSELVES.
//
// IDOR - Insecure Direct Object Reference - is the breach where a service
// checks WHO you are but forgets to check WHETHER THE THING IS YOURS. The
// attacker simply puts somebody else's record id into the URL and is
// served. It needs no broken cryptography and no stolen password - only a
// guessed or leaked id - which is why it stays at the top of real-world
// vulnerability lists year after year.
//
// The attacker staged here is deliberately as strong as possible WITHOUT
// being the owner: a fully authenticated caller (valid, signed token) with
// EVERY permission we know of. Authentication cannot save the victim here,
// and neither can permission checks - permissions answer "may this caller
// do this KIND of action", never "on THIS record". Only ownership checks -
// the tenant wall in the queries - stand between the attacker and the row.
//
// And the exact status code is part of the defence: the answer must be
// 404 ("no such thing"), NEVER 403 ("it exists but is not yours") - a 403
// would confirm every guessed id, letting an attacker map out which ids
// are real. For a caller from another organization, the row must simply
// not exist.
// ============================================================================
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class IdorAttackIntegrationTest extends PostgresIntegrationTest {

  private static final String VICTIM_ORG = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
  private static final String ATTACKER_ORG = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";

  @LocalServerPort private int port;

  @Test
  void readingAnotherTenantsRecordByItsExactIdAnswersNotFound() throws Exception {
    final UUID victimsEvent = createEventOwnedByVictim();

    // the attack: a real token, the victim's EXACT id pasted into the URL
    final HttpResponse<String> reply = get("/api/events/" + victimsEvent, mintAttackerToken());

    // 404, not 403: the attacker must not even learn that the id is real
    assertThat(reply.statusCode()).isEqualTo(404);

    // and the owner still sees it - the row itself is untouched and fine
    assertThat(get("/api/events/" + victimsEvent, mintVictimToken()).statusCode()).isEqualTo(200);
  }

  @Test
  void evenEveryPermissionInTheSystemDoesNotOpenAnotherTenantsRecord() throws Exception {
    final UUID victimsEvent = createEventOwnedByVictim();

    // the write-path attack, nastier than reading: publish the victim's
    // draft. The attacker's token carries events:publish - the method rule
    // lets the call through (the caller MAY publish events in general).
    // Ownership is the only wall left, and it answers 404: for this
    // caller, the record does not exist.
    final HttpResponse<String> reply =
        post("/api/events/" + victimsEvent + "/publish", mintAttackerToken());

    assertThat(reply.statusCode()).isEqualTo(404); // not 403, and not 204

    // the quiet assertion with teeth: the victim's draft is untouched -
    // the publish body never even started
    assertThat(statusSeenByVictim(victimsEvent)).isEqualTo("DRAFT");
  }

  // ---------------------------------------------------------------- helpers

  // The victim's event, created through the real API with the victim's own
  // token, so the owner stamp comes from the verified token.
  private UUID createEventOwnedByVictim() throws Exception {
    final Instant start = Instant.now().plus(Duration.ofDays(45));
    final String body =
        """
        {
          "title": "Victim Org Gala",
          "venueTimezone": "Asia/Kolkata",
          "startsAt": "%s",
          "endsAt": "%s",
          "salesStartAt": "%s"
        }
        """
            .formatted(start, start.plus(Duration.ofHours(2)), Instant.now());
    final HttpResponse<String> reply =
        HttpClient.newHttpClient()
            .send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/events"))
                    .header("Authorization", "Bearer " + mintVictimToken())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build(),
                HttpResponse.BodyHandlers.ofString());
    assertThat(reply.statusCode()).isEqualTo(201);
    final String location = reply.headers().firstValue("Location").orElseThrow();
    return UUID.fromString(location.substring(location.lastIndexOf('/') + 1));
  }

  // What the event looks like through the owner's eyes (the status field of
  // the owner's GET) - the honest way to ask "did the attack change it?".
  private String statusSeenByVictim(final UUID id) throws Exception {
    final String body = get("/api/events/" + id, mintVictimToken()).body();
    return body.contains("\"status\":\"DRAFT\"") ? "DRAFT" : body;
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

  private HttpResponse<String> post(final String path, final String token) throws Exception {
    return HttpClient.newHttpClient()
        .send(
            HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + token)
                .POST(HttpRequest.BodyPublishers.noBody())
                .build(),
            HttpResponse.BodyHandlers.ofString());
  }

  private static String mintVictimToken() throws Exception {
    return mint(VICTIM_ORG, List.of("events:read"));
  }

  // As strong as an attacker gets without being the owner: every
  // permission this platform knows about today.
  private static String mintAttackerToken() throws Exception {
    return mint(
        ATTACKER_ORG, List.of("events:read", "events:write", "events:publish", "orders:write"));
  }

  private static String mint(final String orgId, final List<String> permissions) throws Exception {
    final JWTClaimsSet claims =
        new JWTClaimsSet.Builder()
            .issuer("http://test-issuer")
            .audience("catalog-service")
            .subject("member-of-" + orgId.substring(0, 8))
            .claim("org_id", orgId)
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
