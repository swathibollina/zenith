package com.pavan.zenith.catalog.application.port.in;

import com.pavan.zenith.catalog.domain.model.Event;

// The optional filters of "find events", plus where to start reading (after)
// and how much to read (limit). A null filter means "do not filter by this";
// a null after means "from the beginning". That meaning is the contract, so
// a blank title filter (which can only be a mistake) is refused.
//
// The limit guard is the inner wall: the web edge politely clamps whatever
// the client asked for, and this constructor refuses anything out of range
// in case some future code path skips the edge.
public record SearchEventsCriteria(
    String titleContains, Event.Status status, EventCursor after, int limit) {

  public static final int DEFAULT_LIMIT = 20;
  public static final int MAX_LIMIT = 100;

  public SearchEventsCriteria {
    if (titleContains != null && titleContains.isBlank()) {
      throw new IllegalArgumentException("titleContains must be null or non-blank");
    }
    if (limit < 1 || limit > MAX_LIMIT) {
      throw new IllegalArgumentException("limit must be between 1 and " + MAX_LIMIT);
    }
  }

  public static SearchEventsCriteria unfiltered() {
    return new SearchEventsCriteria(null, null, null, DEFAULT_LIMIT);
  }
}
