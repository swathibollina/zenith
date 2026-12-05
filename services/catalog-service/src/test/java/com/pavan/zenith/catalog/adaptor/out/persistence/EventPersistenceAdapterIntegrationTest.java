package com.pavan.zenith.catalog.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.pavan.zenith.catalog.EventFixtures;
import com.pavan.zenith.catalog.application.port.in.EventPage;
import com.pavan.zenith.catalog.application.port.in.SearchEventsCriteria;
import com.pavan.zenith.catalog.application.port.out.EventRepository;
import com.pavan.zenith.catalog.domain.model.Event;
import com.pavan.zenith.common.ids.UuidV7;
import com.pavan.zenith.testing.integration.PostgresIntegrationTest;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

// The persistence adapter against REAL Postgres - the first automated tests
// ever to exercise the JPA adapter, the Flyway schema, and the @Version
// column together. Until now this code was proven only by hand (curl + psql);
// from now on every build re-proves it.
//
// Note what these tests DON'T contain: no container setup, no datasource
// config, no cleanup, no hand-built events. The harness (PostgresIntegration-
// Test) and the Object Mother (EventFixtures) carry all of it - which is why
// writing the second test here took two minutes, not an afternoon.
class EventPersistenceAdapterIntegrationTest extends PostgresIntegrationTest {

  // Injected by the PORT interface: Spring hands us the production bean
  // (EventPersistenceAdapter) - the same wiring the live application uses.
  @Autowired private EventRepository repository;

  @Test
  void aSavedEventRoundTripsIntactThroughRealPostgres() {
    final UUID id = UuidV7.newId();
    final Event original = EventFixtures.aPublishedEvent().id(id).build();

    repository.save(original);
    final Event reloaded = repository.findById(id).orElseThrow();

    // Every field survived the trip Java -> SQL -> Java: scalars, the
    // timezone as text, both timestamps, the status enum as text, and the
    // tier child rows written by the cascade.
    assertThat(reloaded.id()).isEqualTo(id);
    assertThat(reloaded.title()).isEqualTo("Aurora Nights");
    assertThat(reloaded.venueZone()).isEqualTo(EventFixtures.VENUE_ZONE);
    assertThat(reloaded.dates().start()).isEqualTo(EventFixtures.DEFAULT_STARTS_AT);
    assertThat(reloaded.dates().end()).isEqualTo(EventFixtures.DEFAULT_ENDS_AT);
    assertThat(reloaded.salesStart()).isEqualTo(EventFixtures.DEFAULT_SALES_START);
    assertThat(reloaded.status()).isEqualTo(Event.Status.PUBLISHED);
    assertThat(reloaded.tiers()).hasSize(1);
    assertThat(reloaded.tiers().getFirst().code().value()).isEqualTo("GOLD");
    assertThat(reloaded.tiers().getFirst().price().amount())
        .isEqualByComparingTo(new BigDecimal("1500.00"));
    assertThat(reloaded.tiers().getFirst().price().currency()).isEqualTo("INR");
  }

  @Test
  void versionCountsSavesAndIgnoresNoChangeSaves() {
    final UUID id = UuidV7.newId();

    // Unknown id -> 0, the port's contract.
    assertThat(repository.versionOf(id)).isZero();

    // First save -> 1 (the real @Version column holds 0; the adapter's +1
    // translation keeps the promise clients see as the ETag).
    repository.save(EventFixtures.anUnpublishedEvent().id(id).build());
    assertThat(repository.versionOf(id)).isEqualTo(1);

    // Saving the IDENTICAL state again must change nothing: Hibernate's
    // dirty check sees no difference, writes no UPDATE, bumps no version.
    // This is the idempotent-PUT promise, now proven against real SQL.
    repository.save(repository.findById(id).orElseThrow());
    assertThat(repository.versionOf(id)).isEqualTo(1);

    // A REAL change -> UPDATE -> 2.
    repository.save(
        EventFixtures.anUnpublishedEvent().id(id).title("Aurora Nights (Rescheduled)").build());
    assertThat(repository.versionOf(id)).isEqualTo(2);
  }

  @Test
  void keysetPaginationBreaksTiesByIdAcrossRealSqlPages() {
    // Two events at the SAME moment: only the id can decide their order.
    // This pins the one behaviour no automated test had proven yet - that
    // Postgres walking `(starts_at, id)` and the cursor condition
    // `e.id > :afterId` agree with the port's promised order.
    final Instant sameMoment = Instant.parse("2027-04-01T18:00:00Z");
    final UUID smallerId = UUID.fromString("00000000-0000-0000-0000-000000000001");
    final UUID largerId = UUID.fromString("00000000-0000-0000-0000-000000000002");

    repository.save(
        EventFixtures.anUnpublishedEventStartingAt(sameMoment)
            .id(largerId)
            .title("Twin Beta")
            .build());
    repository.save(
        EventFixtures.anUnpublishedEventStartingAt(sameMoment)
            .id(smallerId)
            .title("Twin Alpha")
            .build());

    final EventPage pageOne = repository.search(new SearchEventsCriteria(null, null, null, 1));
    assertThat(pageOne.events()).extracting(Event::title).containsExactly("Twin Alpha");
    assertThat(pageOne.next()).isNotNull();

    final EventPage pageTwo =
        repository.search(new SearchEventsCriteria(null, null, pageOne.next(), 1));
    assertThat(pageTwo.events()).extracting(Event::title).containsExactly("Twin Beta");
    assertThat(pageTwo.next()).isNull();
  }
}
