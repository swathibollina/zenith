package com.pavan.zenith.catalog.adapter.in.web;

import com.pavan.zenith.catalog.adapter.in.web.dto.CreateEventRequest;
import com.pavan.zenith.catalog.adapter.in.web.dto.EventPageResponse;
import com.pavan.zenith.catalog.adapter.in.web.dto.EventResponse;
import com.pavan.zenith.catalog.adapter.in.web.dto.PatchEventRequest;
import com.pavan.zenith.catalog.adapter.in.web.dto.PriceTierResponse;
import com.pavan.zenith.catalog.adapter.in.web.dto.UpdateEventRequest;
import com.pavan.zenith.catalog.application.port.in.CancelEventCommand;
import com.pavan.zenith.catalog.application.port.in.CreateEventCommand;
import com.pavan.zenith.catalog.application.port.in.EventCursor;
import com.pavan.zenith.catalog.application.port.in.EventPage;
import com.pavan.zenith.catalog.application.port.in.PatchEventCommand;
import com.pavan.zenith.catalog.application.port.in.SearchEventsCriteria;
import com.pavan.zenith.catalog.application.port.in.UpdateEventCommand;
import com.pavan.zenith.catalog.domain.model.DateRange;
import com.pavan.zenith.catalog.domain.model.Event;
import com.pavan.zenith.catalog.domain.model.PriceTier;
import com.pavan.zenith.catalog.domain.model.Reason;
import com.pavan.zenith.common.web.error.InvalidRequestException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Base64;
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
      return ZoneId.of(zoneId);
    } catch (java.time.DateTimeException exception) {
      throw new InvalidRequestException("unknown timezone: " + zoneId);
    }
  }

  // Query-string filters -> criteria record. Lives here so the controller
  // never touches the domain's Status enum or the cursor's insides.
  default SearchEventsCriteria toCriteria(
      String titleContains, String status, String cursor, Integer limit) {
    return new SearchEventsCriteria(
        titleContains, toStatus(status), toCursor(cursor), toLimit(limit));
  }

  // An unknown status name is a client mistake, translated into words safe
  // to send back.
  default Event.Status toStatus(String status) {
    if (status == null) {
      return null;
    }
    try {
      return Event.Status.valueOf(status);
    } catch (IllegalArgumentException exception) {
      throw new InvalidRequestException(
          "unknown status: " + status + " (valid values: DRAFT, PUBLISHED, CANCELLED)");
    }
  }

  // The cap policy lives at the edge: no limit means 20, too small is a
  // mistake worth naming, too big is quietly clamped to 100 - the server
  // protects itself without failing the request.
  default int toLimit(Integer limit) {
    if (limit == null) {
      return SearchEventsCriteria.DEFAULT_LIMIT;
    }
    if (limit < 1) {
      throw new InvalidRequestException("limit must be at least 1");
    }
    return Math.min(limit, SearchEventsCriteria.MAX_LIMIT);
  }

  // Opaque cursor -> typed bookmark. The wire format is Base64 of
  // "startsAt|id" - but that is OUR secret: clients just echo the string
  // back. Anything that does not decode is a client mistake, and we never
  // reveal what the inside should have looked like.
  default EventCursor toCursor(String cursor) {
    if (cursor == null) {
      return null;
    }
    try {
      String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
      int separator = raw.lastIndexOf('|');
      return new EventCursor(
          Instant.parse(raw.substring(0, separator)),
          UUID.fromString(raw.substring(separator + 1)));
    } catch (RuntimeException exception) {
      // Bad Base64, bad instant, bad UUID, missing separator - all the same
      // story: this is not a cursor one of our responses handed out.
      throw new InvalidRequestException(
          "cursor is not a valid page marker; use the nextCursor from a previous response");
    }
  }

  // Typed bookmark -> opaque cursor. URL-safe Base64 (hyphens and
  // underscores instead of + and /) with no padding, so the text pastes
  // into a query string untouched.
  default String toCursorText(EventCursor cursor) {
    if (cursor == null) {
      return null;
    }
    String raw = cursor.startsAt() + "|" + cursor.id();
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
  }

  // Inner page -> wire page: map every event, wrap the bookmark.
  default EventPageResponse toPageResponse(EventPage page) {
    return new EventPageResponse(
        page.events().stream().map(this::toResponse).toList(), toCursorText(page.next()));
  }

  // The If-Match header carries the fingerprint the client read earlier,
  // quotes included: If-Match: "3". No header means the client skipped the
  // read-before-write ritual, and we refuse: a blind overwrite is exactly
  // what this guard exists to stop. (The standard also offers status 428
  // for "you forgot the precondition"; we picked a 400 with a clear message
  // - either is fine, as long as the whole API does one thing.)
  default long toExpectedVersion(String ifMatch) {
    if (ifMatch == null || ifMatch.isBlank()) {
      throw new InvalidRequestException(
          "If-Match header is required: GET the event, read its ETag, send that value back");
    }
    try {
      long version = Long.parseLong(ifMatch.replace("\"", "").trim());
      if (version < 1) {
        throw new NumberFormatException();
      }
      return version;
    } catch (NumberFormatException exception) {
      throw new InvalidRequestException(
          "If-Match must be the ETag from a previous GET of this event");
    }
  }

  // Three sources: the id from the URL, the expected version from the
  // If-Match header, the new state from the body.
  @Mapping(target = "eventId", source = "id")
  @Mapping(target = "expectedVersion", source = "expectedVersion")
  @Mapping(target = "title", source = "request.title")
  @Mapping(
      target = "dates",
      expression = "java(new DateRange(request.startsAt(), request.endsAt()))")
  @Mapping(target = "venueZone", source = "request.venueTimezone")
  @Mapping(target = "salesStart", source = "request.salesStartAt")
  UpdateEventCommand toCommand(UUID id, long expectedVersion, UpdateEventRequest request);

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
