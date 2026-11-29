package com.pavan.zenith.catalog.application.port.in;

import com.pavan.zenith.catalog.domain.model.DateRange;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;

// The inputs of "change part of this event". Unlike UpdateEventCommand,
// every field except the id may be null, and null has a meaning here:
// "leave this one as it is".
public record PatchEventCommand(
    UUID eventId, String title, ZoneId venueZone, DateRange dates, Instant salesStart) {

  public PatchEventCommand {
    if (eventId == null) {
      throw new IllegalArgumentException("eventId must not be null");
    }
    if (title != null && title.isBlank()) {
      throw new IllegalArgumentException("title must be null or non-blank");
    }
  }
}
