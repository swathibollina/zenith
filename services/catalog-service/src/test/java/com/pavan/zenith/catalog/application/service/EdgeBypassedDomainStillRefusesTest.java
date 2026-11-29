package com.pavan.zenith.catalog.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.pavan.zenith.catalog.adapter.out.persistence.InMemoryEventRepository;
import com.pavan.zenith.catalog.application.port.in.CreateEventCommand;
import com.pavan.zenith.catalog.application.port.in.PublishEventCommand;
import com.pavan.zenith.catalog.application.port.out.DomainEventPublisher;
import com.pavan.zenith.catalog.domain.exception.SalesStartInPastException;
import com.pavan.zenith.catalog.domain.model.DateRange;
import com.pavan.zenith.catalog.domain.model.Event;
import com.pavan.zenith.catalog.domain.model.PriceTier;
import com.pavan.zenith.catalog.domain.model.TierCode;
import com.pavan.zenith.common.values.Money;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Test;

// Task 1.7 Step 4's proof: the edge's checks are a courtesy, the inner
// guards are the guarantee. Every test here reaches the rules WITHOUT a
// controller, without @Valid, without HTTP - the routes a message consumer,
// a scheduled job, another use case, or a bug would take.
class EdgeBypassedDomainStillRefusesTest {

  private static final Instant FROZEN_NOW = Instant.parse("2026-11-29T10:00:00Z");
  private static final Clock CLOCK = Clock.fixed(FROZEN_NOW, ZoneOffset.UTC);
  private static final UUID ID = UUID.fromString("0f8fad5b-d9cb-469f-a165-70867728950e");

  private final InMemoryEventRepository repository = new InMemoryEventRepository();
  private final DomainEventPublisher publisher = mock(DomainEventPublisher.class);
  private final PublishEventService publishEvent =
      new PublishEventService(repository, publisher, CLOCK);

  @Test
  void aBlankTitleStillDiesWithNoNotBlankAnywhereInSight() {
    IllegalArgumentException refusal =
        assertThrows(
            IllegalArgumentException.class,
            () ->
                new CreateEventCommand(
                    "   ", ZoneId.of("Asia/Kolkata"), futureDates(), FROZEN_NOW.plusSeconds(3600)));

    assertEquals("title must not be blank", refusal.getMessage());
  }

  @Test
  void aBackwardsDateRangeStillDiesWithNoFutureDateRangeAnywhereInSight() {
    Instant later = FROZEN_NOW.plus(30, ChronoUnit.DAYS);

    assertThrows(
        IllegalArgumentException.class, () -> new DateRange(later, later.minusSeconds(3600)));
  }

  @Test
  void aRuleTheEdgeCannotEvenSeeDiesInTheAggregate() {
    // No annotation checks salesStart against the clock - only the domain
    // knows that rule, and it needs stored state plus the current moment.
    repository.save(draftWithSalesAlreadyStarted(ID));

    assertThrows(
        SalesStartInPastException.class, () -> publishEvent.publish(new PublishEventCommand(ID)));

    assertEquals(1, repository.versionOf(ID)); // nothing saved
    verifyNoInteractions(publisher); // nothing announced
  }

  private static Event draftWithSalesAlreadyStarted(final UUID id) {
    Event event =
        Event.draft(
            id,
            "Aurora Nights",
            ZoneId.of("Asia/Kolkata"),
            futureDates(),
            FROZEN_NOW.minusSeconds(3600));
    event.addPriceTier(
        new PriceTier(new TierCode("GOLD"), new Money(new BigDecimal("1500.00"), "INR")),
        FROZEN_NOW);
    event.pullDomainEvents();
    return event;
  }

  private static DateRange futureDates() {
    Instant showStart = FROZEN_NOW.plus(30, ChronoUnit.DAYS);
    return new DateRange(showStart, showStart.plus(3, ChronoUnit.HOURS));
  }
}
