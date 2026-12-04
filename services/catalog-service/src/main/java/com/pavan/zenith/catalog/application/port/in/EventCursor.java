package com.pavan.zenith.catalog.application.port.in;

import java.time.Instant;
import java.util.UUID;

// A bookmark into the event list: the exact sort position (startsAt, id) of
// the last row a client has already seen. "Give me what comes after this."
//
// Why two fields: startsAt alone is ambiguous - two events can start at the
// same instant, and then "the next row" would be a coin flip. The id is the
// tie-breaker that makes the ordering total: every event has exactly one
// place in line, so a page boundary can never lose or repeat a row.
//
// This is the DECODED form, typed and honest. The web adapter wraps it in
// Base64 before a client ever sees it; this layer knows nothing about that.
public record EventCursor(Instant startsAt, UUID id) {

  public EventCursor {
    if (startsAt == null) {
      throw new IllegalArgumentException("cursor startsAt is required");
    }
    if (id == null) {
      throw new IllegalArgumentException("cursor id is required");
    }
  }
}
