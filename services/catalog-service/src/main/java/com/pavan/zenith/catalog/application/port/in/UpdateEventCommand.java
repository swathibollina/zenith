package com.pavan.zenith.catalog.application.port.in;

import com.pavan.zenith.catalog.domain.model.DateRange;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;

// The inputs of "replace this event": the id of the one to change plus the
// COMPLETE new desired state. Nothing is optional - that is what makes it a
// full replacement rather than a tweak.
public record UpdateEventCommand(
    UUID eventId,
    long expectedVersion,
    String title,
    ZoneId venueZone,
    DateRange dates,
    Instant salesStart) {

  public UpdateEventCommand {
    if (eventId == null) {
      throw new IllegalArgumentException("eventId must not be null");
    }
    if (expectedVersion < 1) {
      throw new IllegalArgumentException("expectedVersion must be at least 1");
    }
    if (title == null || title.isBlank()) {
      throw new IllegalArgumentException("title must not be blank");
    }
    if (venueZone == null) {
      throw new IllegalArgumentException("venueZone must not be null");
    }
    if (dates == null) {
      throw new IllegalArgumentException("dates must not be null");
    }
    if (salesStart == null) {
      throw new IllegalArgumentException("salesStart must not be null");
    }
  }
}
