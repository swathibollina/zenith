package com.pavan.zenith.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.pavan.zenith.catalog.adapter.in.web.dto.CreateEventRequest;
import com.pavan.zenith.catalog.adapter.in.web.dto.EventResponse;
import com.pavan.zenith.catalog.application.port.out.EventRepository;
import com.pavan.zenith.catalog.domain.model.DateRange;
import com.pavan.zenith.catalog.domain.model.Event;
import com.pavan.zenith.testing.integration.PostgresIntegrationTest;
import java.net.URI;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

// ============================================================================
// THE GOLDEN-PATH TEST - the project's heartbeat.
//
// One test that walks the one journey the system exists for, as far as the
// system can walk it today: create an event, publish it, read it back. From
// now on, THIS TEST PASSING is the definition of "the project still works".
// It runs through `make smoke`, and it grows one assertion at a time as the
// project grows (holds, orders, payments ... each phase extends the path).
//
// Unlike every other test in this service, it talks to the application the
// way the outside world does: REAL HTTP against a REAL running server. The
// base class boots Spring; `webEnvironment = RANDOM_PORT` below upgrades
// that boot to a real embedded web server on a free port; @LocalServerPort
// tells us which port it got. Declaring @SpringBootTest here on the
// subclass overrides the plain one inherited from the base class -
// everything else (the Postgres container, the live datasource wiring, the
// table wipe before each test) is inherited unchanged.
//
// The client is RestClient - the same HTTP client production Spring code
// uses - pointed at the test server. One behaviour to know: on any 4xx/5xx
// answer it throws, so if a step of the journey breaks, the test fails
// right there with the offending status in the message.
//
// Why real HTTP matters: these requests are served on the SERVER's threads
// and commit in the SERVER's transactions. No test-side transaction could
// ever roll that back - which is exactly why this suite isolates by wiping
// tables before each test instead of rolling back (see the base class).
//
// ONE HONEST BACKSTAGE STEP: the journey needs a price tier (publishing an
// event without one is refused - a domain rule), but the HTTP API has no
// door for tiers yet; that endpoint belongs to a later task. Until it
// exists, this test plants the tier through the repository port - the same
// port the application itself uses - and marks the spot. When the tier
// endpoint lands, this step becomes an HTTP call and the path is pure.
// ============================================================================
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GoldenPathSmokeTest extends PostgresIntegrationTest {

  // The port the embedded server actually got - known only at runtime, so
  // it is injected, same idea as the container's JDBC URL in the base class.
  @LocalServerPort private int port;

  // Backstage door, used once (see header). Same bean the application uses.
  @Autowired private EventRepository repository;

  @Test
  void createPublishReadBack() {
    // Dates must be genuinely in the future (the API validates them against
    // the real clock), so they are computed from now - and truncated to
    // whole seconds, because Postgres stores microseconds while Java's
    // Instant.now() carries nanoseconds: sub-second digits would survive the
    // trip only partially and the final equality check would fail for a
    // reason that has nothing to do with the application.
    final Instant base = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    final Instant startsAt = base.plus(30, ChronoUnit.DAYS);
    final Instant endsAt = startsAt.plus(3, ChronoUnit.HOURS);
    final Instant salesStartAt = base.plus(7, ChronoUnit.DAYS);

    final RestClient http = RestClient.create("http://localhost:" + port);

    // --- Step 1: CREATE over HTTP. The request body is the service's own
    // published DTO - the test speaks the exact contract clients speak.
    final ResponseEntity<Void> created =
        http.post()
            .uri("/api/events")
            .contentType(MediaType.APPLICATION_JSON)
            .body(
                new CreateEventRequest(
                    "Aurora Nights", "Asia/Kolkata", startsAt, endsAt, salesStartAt))
            .retrieve()
            .toBodilessEntity();

    assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    final URI location = created.getHeaders().getLocation();
    assertThat(location).isNotNull(); // "your new event lives here"
    final String path = location.getPath();
    final UUID id = UUID.fromString(path.substring(path.lastIndexOf('/') + 1));

    // --- Step 2: first READ. A fresh event is a DRAFT, and its ETag is "1":
    // one save so far (the create).
    final ResponseEntity<EventResponse> draft =
        http.get().uri(path).retrieve().toEntity(EventResponse.class);
    assertThat(draft.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(draft.getBody().status()).isEqualTo("DRAFT");
    assertThat(draft.getHeaders().getETag()).isEqualTo("\"1\"");

    // --- Step 3 (backstage, see header): give the draft one price tier so
    // the domain will allow publishing. Rebuilt from the same values the
    // POST sent; save() through the port upserts it.
    repository.save(
        Event.builder()
            .id(id)
            .title("Aurora Nights")
            .venueZone(ZoneId.of("Asia/Kolkata"))
            .dates(new DateRange(startsAt, endsAt))
            .salesStart(salesStartAt)
            .status(Event.Status.DRAFT)
            .addTier(EventFixtures.premium()) // GOLD, 1500.00 INR
            .build());

    // --- Step 4: PUBLISH over HTTP - the "go on sale" action.
    final ResponseEntity<Void> published =
        http.post().uri(path + "/publish").retrieve().toBodilessEntity();
    assertThat(published.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

    // --- Step 5: final READ. What comes back is what went in, now live:
    // same fields, status PUBLISHED, the tier present - and ETag "2", a
    // number this test measured rather than guessed: the version column
    // counts updates to the EVENT ROW itself. Create wrote it (1), publish
    // changed its status (2); the tier save in between inserted only child
    // rows in price_tier and left the event row untouched, so no bump. Worth
    // remembering the day tiers get their own HTTP endpoint: a tiers-only
    // change would not move the ETag, and cached reads would not notice it.
    final ResponseEntity<EventResponse> live =
        http.get().uri(path).retrieve().toEntity(EventResponse.class);
    assertThat(live.getStatusCode()).isEqualTo(HttpStatus.OK);

    final EventResponse event = live.getBody();
    assertThat(event.id()).isEqualTo(id);
    assertThat(event.title()).isEqualTo("Aurora Nights");
    assertThat(event.status()).isEqualTo("PUBLISHED");
    assertThat(event.venueTimezone()).isEqualTo("Asia/Kolkata");
    assertThat(event.startsAt()).isEqualTo(startsAt);
    assertThat(event.endsAt()).isEqualTo(endsAt);
    assertThat(event.salesStartAt()).isEqualTo(salesStartAt);
    assertThat(event.tiers()).hasSize(1);
    assertThat(event.tiers().getFirst().code()).isEqualTo("GOLD");
    assertThat(event.tiers().getFirst().amount())
        .isEqualByComparingTo(new java.math.BigDecimal("1500.00"));
    assertThat(event.tiers().getFirst().currency()).isEqualTo("INR");
    assertThat(live.getHeaders().getETag()).isEqualTo("\"2\"");
  }
}
