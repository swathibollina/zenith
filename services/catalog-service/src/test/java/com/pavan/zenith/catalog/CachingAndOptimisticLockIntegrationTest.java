package com.pavan.zenith.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pavan.zenith.catalog.adapter.in.web.dto.CreateEventRequest;
import com.pavan.zenith.catalog.adapter.in.web.dto.UpdateEventRequest;
import com.pavan.zenith.testing.integration.PostgresIntegrationTest;
import java.net.URI;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

// ============================================================================
// ETAG / IF-MATCH AGAINST THE REAL VERSION COLUMN (Task 1.9's second
// deferred check).
//
// Task 1.9 built two HTTP behaviours on top of a version number:
//
//   caching    - every GET carries an ETag header (the version in quotes,
//                e.g. "1"); a client that echoes it back in If-None-Match
//                gets 304 Not Modified and no body while nothing changed;
//   locking    - PUT demands If-Match with the version the client read; if
//                someone else saved in between, the answer is 412 and
//                NOTHING is overwritten (optimistic locking).
//
// Back then the version was an in-memory counter, so these tests could only
// prove the HTTP choreography. Now the version is a real @Version column in
// Postgres, maintained by the JPA layer - so this test re-proves the same
// promises END TO END: real HTTP in front, the real column behind, and a
// raw SQL peek in the middle to watch the number actually move in the
// database.
//
// The one translation to keep in mind: the COLUMN counts updates (a fresh
// row holds 0), the API counts saves (a fresh event answers ETag "1") - the
// adapter adds one at the border. Same history, two starting points; this
// test asserts both numbers side by side on purpose.
// ============================================================================
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CachingAndOptimisticLockIntegrationTest extends PostgresIntegrationTest {

  @LocalServerPort private int port;

  // The raw SQL peek: reads the version column directly, bypassing every
  // adapter, to prove the number in the DATABASE moves - not some counter.
  @Autowired private JdbcTemplate jdbc;

  @Test
  void etagEnables304AndIfMatchStops412AndTheRealColumnMoves() {
    final RestClient http = RestClient.create("http://localhost:" + port);

    // A draft to work with, created the way clients create them. Dates are
    // computed from now (the API refuses past dates) and truncated to whole
    // seconds (Postgres keeps microseconds; Java's now() has nanoseconds).
    final Instant base = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    final Instant startsAt = base.plus(30, ChronoUnit.DAYS);
    final Instant endsAt = startsAt.plus(3, ChronoUnit.HOURS);
    final Instant salesStartAt = base.plus(7, ChronoUnit.DAYS);

    final URI location =
        http.post()
            .uri("/api/events")
            .contentType(MediaType.APPLICATION_JSON)
            .body(
                new CreateEventRequest(
                    "Aurora Nights", "Asia/Kolkata", startsAt, endsAt, salesStartAt))
            .retrieve()
            .toBodilessEntity()
            .getHeaders()
            .getLocation();
    final String path = location.getPath();

    // --- The caching promise. First read: ETag "1" (one save so far), and
    // in the database the @Version column holds 0 - the adapter's +1
    // translation, asserted side by side.
    final ResponseEntity<String> first = http.get().uri(path).retrieve().toEntity(String.class);
    assertThat(first.getHeaders().getETag()).isEqualTo("\"1\"");
    assertThat(versionColumn()).isZero();

    // Echo the fingerprint back: 304 Not Modified, EMPTY body - the server
    // spared itself the work and the wire the bytes. (RestClient only
    // throws on 4xx/5xx; a 304 comes back as a normal entity to inspect.)
    final ResponseEntity<String> cached =
        http.get().uri(path).header("If-None-Match", "\"1\"").retrieve().toEntity(String.class);
    assertThat(cached.getStatusCode()).isEqualTo(HttpStatus.NOT_MODIFIED);
    assertThat(cached.getBody()).isNull();

    // --- The locking promise, good path. PUT with the version we read:
    // accepted, and the COLUMN in Postgres moves 0 -> 1 (API view: ETag 2).
    final UpdateEventRequest rename =
        new UpdateEventRequest(
            "Aurora Nights (Rescheduled)", "Asia/Kolkata", startsAt, endsAt, salesStartAt);
    final ResponseEntity<Void> replaced =
        http.put()
            .uri(path)
            .header("If-Match", "\"1\"")
            .contentType(MediaType.APPLICATION_JSON)
            .body(rename)
            .retrieve()
            .toBodilessEntity();
    assertThat(replaced.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
    assertThat(versionColumn()).isEqualTo(1); // the real column, moved
    assertThat(http.get().uri(path).retrieve().toEntity(String.class).getHeaders().getETag())
        .isEqualTo("\"2\"");

    // --- The locking promise, stale path. The same If-Match "1" again now
    // describes a version that no longer exists: 412 Precondition Failed,
    // and the database proves nothing was overwritten.
    assertThatThrownBy(() ->
            http.put()
                .uri(path)
                .header("If-Match", "\"1\"")
                .contentType(MediaType.APPLICATION_JSON)
                .body(
                    new UpdateEventRequest(
                        "A blind overwrite", "Asia/Kolkata", startsAt, endsAt, salesStartAt))
                .retrieve()
                .toBodilessEntity())
        .isInstanceOf(HttpClientErrorException.PreconditionFailed.class);

    assertThat(versionColumn()).isEqualTo(1); // unchanged - the write was refused
    assertThat(jdbc.queryForObject("select title from event", String.class))
        .isEqualTo("Aurora Nights (Rescheduled)"); // the stale write left no trace
  }

  // The isolation wipe empties the table before the test, so the one event
  // this test creates is the only row - no WHERE needed.
  private long versionColumn() {
    return jdbc.queryForObject("select version from event", Long.class);
  }
}
