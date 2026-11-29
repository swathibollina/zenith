package com.pavan.zenith.catalog.adapter.in.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.pavan.zenith.catalog.adapter.in.web.dto.CreateEventRequest;
import com.pavan.zenith.catalog.adapter.in.web.dto.EventResponse;
import com.pavan.zenith.catalog.adapter.in.web.dto.PriceTierResponse;
import com.pavan.zenith.catalog.application.port.in.CreateEventCommand;
import com.pavan.zenith.catalog.domain.model.DateRange;
import com.pavan.zenith.catalog.domain.model.Event;
import com.pavan.zenith.catalog.domain.model.PriceTier;
import com.pavan.zenith.catalog.domain.model.TierCode;
import com.pavan.zenith.common.values.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.Test;

// MapStruct's one failure mode is a field that quietly doesn't map.
// Defence 1 sits in the mapper (unmappedTargetPolicy = ERROR, at compile
// time). Defence 2 is this test: every source field populated, every
// target field asserted - it also catches a mapping wired to the WRONG
// source, which the compile-time check cannot see.
class EventWebMapperTest {

  private final EventWebMapper mapper = new EventWebMapperImpl();

  @Test
  void everyEventFieldReachesTheResponse() {
    Event event =
        Event.builder()
            .id(UUID.fromString("7e57d004-2b97-0e7a-b45f-5387367791cd"))
            .title("Aurora Nights")
            .venueZone(ZoneId.of("Asia/Kolkata"))
            .dates(
                new DateRange(
                    Instant.parse("2027-03-01T12:00:00Z"), Instant.parse("2027-03-01T15:00:00Z")))
            .salesStart(Instant.parse("2027-01-01T00:00:00Z"))
            .status(Event.Status.PUBLISHED)
            .addTier(
                new PriceTier(new TierCode("GOLD"), new Money(new BigDecimal("1500.00"), "INR")))
            .build();

    EventResponse response = mapper.toResponse(event);

    assertEquals(UUID.fromString("7e57d004-2b97-0e7a-b45f-5387367791cd"), response.id());
    assertEquals("Aurora Nights", response.title());
    assertEquals("PUBLISHED", response.status());
    assertEquals("Asia/Kolkata", response.venueTimezone());
    assertEquals(Instant.parse("2027-03-01T12:00:00Z"), response.startsAt());
    assertEquals(Instant.parse("2027-03-01T15:00:00Z"), response.endsAt());
    assertEquals(Instant.parse("2027-01-01T00:00:00Z"), response.salesStartAt());
    assertEquals(1, response.tiers().size());
    PriceTierResponse tier = response.tiers().get(0);
    assertEquals("GOLD", tier.code());
    assertEquals(new BigDecimal("1500.00"), tier.amount());
    assertEquals("INR", tier.currency());
  }

  @Test
  void everyRequestFieldReachesTheCommand() {
    CreateEventRequest request =
        new CreateEventRequest(
            "Aurora Nights",
            "Asia/Kolkata",
            Instant.parse("2027-03-01T12:00:00Z"),
            Instant.parse("2027-03-01T15:00:00Z"),
            Instant.parse("2027-01-01T00:00:00Z"));

    CreateEventCommand command = mapper.toCommand(request);

    assertEquals("Aurora Nights", command.title());
    assertEquals(ZoneId.of("Asia/Kolkata"), command.venueZone());
    assertEquals(Instant.parse("2027-03-01T12:00:00Z"), command.dates().start());
    assertEquals(Instant.parse("2027-03-01T15:00:00Z"), command.dates().end());
    assertEquals(Instant.parse("2027-01-01T00:00:00Z"), command.salesStart());
  }
}
