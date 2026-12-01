package com.pavan.zenith.catalog.adapter.in.web;

import com.pavan.zenith.catalog.adapter.in.web.dto.CreateEventRequest;
import com.pavan.zenith.catalog.adapter.in.web.dto.EventResponse;
import com.pavan.zenith.catalog.adapter.in.web.dto.PatchEventRequest;
import com.pavan.zenith.catalog.adapter.in.web.dto.PriceTierResponse;
import com.pavan.zenith.catalog.adapter.in.web.dto.UpdateEventRequest;
import com.pavan.zenith.catalog.application.port.in.CancelEventCommand;
import com.pavan.zenith.catalog.application.port.in.CreateEventCommand;
import com.pavan.zenith.catalog.application.port.in.PatchEventCommand;
import com.pavan.zenith.catalog.application.port.in.SearchEventsCriteria;
import com.pavan.zenith.catalog.application.port.in.UpdateEventCommand;
import com.pavan.zenith.catalog.domain.model.DateRange;
import com.pavan.zenith.catalog.domain.model.Event;
import com.pavan.zenith.catalog.domain.model.PriceTier;
import com.pavan.zenith.catalog.domain.model.Reason;
import com.pavan.zenith.common.web.error.InvalidRequestException;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;

// The translator between wire shapes (DTOs) and inner shapes (commands and
// domain objects). MapStruct writes the copying code during compilation -
// read its handwriting in target/generated-sources/annotations. The ERROR
// policy makes the build refuse any target field left without a source.
@Mapper(
    componentModel = "spring",
    unmappedTargetPolicy = ReportingPolicy.ERROR,
    imports = DateRange.class)
public interface EventWebMapper {

  // Request record -> command record: generated. Two fields change name,
  // two combine into a DateRange, and the timezone text becomes a ZoneId
  // via the toZoneId method below.
  @Mapping(target = "venueZone", source = "venueTimezone")
  @Mapping(
      target = "dates",
      expression = "java(new DateRange(request.startsAt(), request.endsAt()))")
  @Mapping(target = "salesStart", source = "salesStartAt")
  CreateEventCommand toCommand(CreateEventRequest request);

  // Tier record -> tier DTO: generated, reaching into the nested records.
  @Mapping(target = "code", source = "code.value")
  @Mapping(target = "amount", source = "price.amount")
  @Mapping(target = "currency", source = "price.currency")
  PriceTierResponse toResponse(PriceTier tier);

  List<PriceTierResponse> toResponses(List<PriceTier> tiers);

  // Aggregate -> response: written by hand. Event's accessors follow our
  // domain style (id(), not getId()), which MapStruct does not read - and
  // we do not rename domain methods to please a library. The field-coverage
  // test guards this method exactly like the generated ones.
  default EventResponse toResponse(Event event) {
    return new EventResponse(
        event.id(),
        event.title(),
        event.status().name(),
        event.venueZone().getId(),
        event.dates().start(),
        event.dates().end(),
        event.salesStart(),
        toResponses(event.tiers()));
  }

  // MapStruct finds this by matching types (String -> ZoneId) and uses it
  // wherever that conversion is needed. A made-up timezone is a client
  // mistake, so we name it in caller-safe words: InvalidRequestException
  // messages are the only raw-conversion text the error handler will quote.
  default ZoneId toZoneId(String zoneId) {
    try {
      return ZoneId.of(zoneId); // explodes on "Mars/Olympus-Mons"
    } catch (java.time.DateTimeException exception) {
      // swap the raw object for ours, with a note safe to send back
      throw new InvalidRequestException("unknown timezone: " + zoneId);
    }
  }

  // Query-string filters -> criteria record. Lives here so the controller
  // never touches the domain's Status enum. An unknown status name is again
  // a client mistake, translated into words safe to send back.
  default SearchEventsCriteria toCriteria(String titleContains, String status) {
    if (status == null) {
      return new SearchEventsCriteria(titleContains, null);
    }
    try {
      return new SearchEventsCriteria(titleContains, Event.Status.valueOf(status));
    } catch (IllegalArgumentException exception) {
      // valueOf explodes on "published" (it only knows PUBLISHED);
      // tell the caller the exact menu instead of showing them a 500
      throw new InvalidRequestException(
          "unknown status: " + status + " (valid values: DRAFT, PUBLISHED, CANCELLED)");
    }
  }

  // Two sources this time: the id from the URL, the new state from the body.
  @Mapping(target = "eventId", source = "id")
  @Mapping(target = "title", source = "request.title")
  @Mapping(target = "venueZone", source = "request.venueTimezone")
  @Mapping(
      target = "dates",
      expression = "java(new DateRange(request.startsAt(), request.endsAt()))")
  @Mapping(target = "salesStart", source = "request.salesStartAt")
  UpdateEventCommand toCommand(UUID id, UpdateEventRequest request);

  // Hand-written: every field is optional, so each conversion must first ask
  // "was this even sent?". The dates travel as a pair - sending one without
  // the other is a client mistake we refuse loudly (a 400 with these exact
  // words) rather than guess silently.
  default PatchEventCommand toPatchCommand(UUID id, PatchEventRequest request) {
    if ((request.startsAt() == null) != (request.endsAt() == null)) {
      throw new InvalidRequestException("startsAt and endsAt must be provided together");
    }
    DateRange dates =
        request.startsAt() == null ? null : new DateRange(request.startsAt(), request.endsAt());
    ZoneId zone = request.venueTimezone() == null ? null : toZoneId(request.venueTimezone());
    return new PatchEventCommand(id, request.title(), zone, dates, request.salesStartAt());
  }

  // DELETE carries no body, but the command insists on a reason - so a
  // client that gives none gets an honest default recorded instead.
  default CancelEventCommand toCancelCommand(UUID id, String reason) {
    return new CancelEventCommand(
        id,
        new Reason(
            reason == null || reason.isBlank() ? "cancelled without a stated reason" : reason));
  }
}
