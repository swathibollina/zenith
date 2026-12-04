package com.pavan.zenith.catalog.adapter.in.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.pavan.zenith.catalog.adapter.in.web.dto.CreateEventRequest;
import com.pavan.zenith.catalog.adapter.in.web.dto.EventResponse;
import com.pavan.zenith.catalog.adapter.in.web.dto.PatchEventRequest;
import com.pavan.zenith.catalog.adapter.in.web.dto.PriceTierResponse;
import com.pavan.zenith.catalog.adapter.in.web.dto.UpdateEventRequest;
import com.pavan.zenith.catalog.application.port.in.CancelEventCommand;
import com.pavan.zenith.catalog.application.port.in.CreateEventCommand;
import com.pavan.zenith.catalog.application.port.in.PatchEventCommand;
import com.pavan.zenith.catalog.application.port.in.UpdateEventCommand;
import com.pavan.zenith.catalog.domain.model.DateRange;
import com.pavan.zenith.catalog.domain.model.Event;
import com.pavan.zenith.catalog.domain.model.PriceTier;
import com.pavan.zenith.catalog.domain.model.TierCode;
import com.pavan.zenith.common.values.Money;
import com.pavan.zenith.common.web.error.InvalidRequestException;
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
  void everyReplaceFieldReachesTheCommand() {
    UpdateEventRequest request =
        new UpdateEventRequest(
            "Aurora Nights (Rescheduled)",
            "Europe/London",
            Instant.parse("2027-06-01T18:00:00Z"),
            Instant.parse("2027-06-01T21:00:00Z"),
            Instant.parse("2027-02-01T00:00:00Z"));

    UpdateEventCommand command =
        mapper.toCommand(UUID.fromString("7e57d004-2b97-0e7a-b45f-5387367791cd"), 3L, request);

    assertEquals(UUID.fromString("7e57d004-2b97-0e7a-b45f-5387367791cd"), command.eventId());
    assertEquals(3L, command.expectedVersion());
    assertEquals("Aurora Nights (Rescheduled)", command.title());
    assertEquals(ZoneId.of("Europe/London"), command.venueZone());
    assertEquals(Instant.parse("2027-06-01T18:00:00Z"), command.dates().start());
    assertEquals(Instant.parse("2027-06-01T21:00:00Z"), command.dates().end());
    assertEquals(Instant.parse("2027-02-01T00:00:00Z"), command.salesStart());
  }

  @Test
  void ifMatchQuotesAreStrippedToTheBareVersion() {
    assertEquals(3L, mapper.toExpectedVersion("\"3\""));
  }

  @Test
  void aMissingOrNonsenseIfMatchIsRefusedInCallerSafeWords() {
    assertThrows(InvalidRequestException.class, () -> mapper.toExpectedVersion(null));
    assertThrows(InvalidRequestException.class, () -> mapper.toExpectedVersion("not-a-version"));
    assertThrows(InvalidRequestException.class, () -> mapper.toExpectedVersion("\"0\""));
  }

  @Test
  void patchMapsOnlyWhatWasSentAndLeavesTheRestNull() {
    PatchEventRequest request =
        new PatchEventRequest("Aurora Nights - Encore", null, null, null, null);

    PatchEventCommand command =
        mapper.toPatchCommand(UUID.fromString("7e57d004-2b97-0e7a-b45f-5387367791cd"), request);

    assertEquals("Aurora Nights - Encore", command.title());
    assertNull(command.venueZone());
    assertNull(command.dates());
    assertNull(command.salesStart());
  }

  @Test
  void patchRefusesALoneDateBecauseTheyTravelAsAPair() {
    PatchEventRequest request =
        new PatchEventRequest(null, null, Instant.parse("2027-06-01T18:00:00Z"), null, null);

    assertThrows(
        InvalidRequestException.class,
        () ->
            mapper.toPatchCommand(
                UUID.fromString("7e57d004-2b97-0e7a-b45f-5387367791cd"), request));
  }

  @Test
  void cancelGetsAnHonestDefaultReasonWhenTheClientGaveNone() {
    CancelEventCommand command =
        mapper.toCancelCommand(UUID.fromString("7e57d004-2b97-0e7a-b45f-5387367791cd"), null);

    assertEquals("cancelled without a stated reason", command.reason().text());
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
