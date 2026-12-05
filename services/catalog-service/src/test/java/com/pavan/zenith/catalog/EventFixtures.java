package com.pavan.zenith.catalog;

import com.pavan.zenith.catalog.domain.model.DateRange;
import com.pavan.zenith.catalog.domain.model.Event;
import com.pavan.zenith.catalog.domain.model.PriceTier;
import com.pavan.zenith.catalog.domain.model.TierCode;
import com.pavan.zenith.common.ids.UuidV7;
import com.pavan.zenith.common.values.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

// ============================================================================
// THE OBJECT MOTHER (Task 1.11)
//
// One named place that hands tests ready-made events. The rule it enforces is
// absolute: NO test ever builds an Event field by field. A test that needs an
// event asks for a named starting point and overrides ONLY what it actually
// cares about:
//
//     EventFixtures.anUnpublishedEvent().title("Comet Parade").build()
//
// Why it matters: before this class, twelve private helpers across ten test
// files each re-encoded the same knowledge (what a valid date pair looks
// like, which timezone, how sales-start relates to show-start). Every new
// Event field would have meant fixing all of them. Now that knowledge lives
// here, once.
//
// Note the fixtures build through Event.builder() - the reconstruction door -
// not Event.draft(). Builder-built events carry NO recorded domain facts,
// exactly like an event loaded from storage, so tests that assert "publishing
// records exactly [EventPublished]" need no pullDomainEvents() draining
// boilerplate first.
// ============================================================================
public final class EventFixtures {

  public static final ZoneId VENUE_ZONE = ZoneId.of("Asia/Kolkata");
  public static final Instant DEFAULT_STARTS_AT = Instant.parse("2027-03-01T12:00:00Z");
  public static final Instant DEFAULT_ENDS_AT = Instant.parse("2027-03-01T15:00:00Z");
  public static final Instant DEFAULT_SALES_START = Instant.parse("2027-01-01T00:00:00Z");

  private EventFixtures() {}

  // A draft with every field already sensible. Fresh id each call, so two
  // fixture events never collide unless a test pins the id itself.
  public static Event.Builder anUnpublishedEvent() {
    return Event.builder()
        .id(UuidV7.newId())
        .title("Aurora Nights")
        .venueZone(VENUE_ZONE)
        .dates(new DateRange(DEFAULT_STARTS_AT, DEFAULT_ENDS_AT))
        .salesStart(DEFAULT_SALES_START)
        .status(Event.Status.DRAFT);
  }

  // For ordering/pagination tests: a draft whose show starts at the given
  // moment (and runs three hours, like all fixture shows).
  public static Event.Builder anUnpublishedEventStartingAt(final Instant startsAt) {
    return anUnpublishedEvent().dates(new DateRange(startsAt, startsAt.plus(3, ChronoUnit.HOURS)));
  }

  // For tests of publish-time rules, whose clock is a parameter: the show is
  // 30 days after `now`, sales open 7 days after `now` - comfortably valid
  // against every publish rule, and easy to push past a rule on purpose
  // (e.g. .salesStart(now.minusSeconds(3600)) for "sales already started").
  public static Event.Builder aPublishableDraftAround(final Instant now) {
    final Instant showStart = now.plus(30, ChronoUnit.DAYS);
    return anUnpublishedEvent()
        .dates(new DateRange(showStart, showStart.plus(3, ChronoUnit.HOURS)))
        .salesStart(now.plus(7, ChronoUnit.DAYS));
  }

  // A published event, complete with the tier a published event must have.
  public static Event.Builder aPublishedEvent() {
    return anUnpublishedEvent().status(Event.Status.PUBLISHED).addTier(premium());
  }

  public static PriceTier premium() {
    return new PriceTier(new TierCode("GOLD"), new Money(new BigDecimal("1500.00"), "INR"));
  }

  public static PriceTier standard() {
    return new PriceTier(new TierCode("SILVER"), new Money(new BigDecimal("900.00"), "INR"));
  }
}
