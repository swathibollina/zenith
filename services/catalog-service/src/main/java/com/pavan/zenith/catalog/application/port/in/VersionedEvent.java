package com.pavan.zenith.catalog.application.port.in;

import com.pavan.zenith.catalog.domain.model.Event;

// The answer to "show me one event": the event itself, plus the storage
// version - how many times this event has been saved. The web layer prints
// the version as the ETag fingerprint (Task 1.9); storage owns counting it,
// and in Task 1.10 the counter becomes a real database column.
public record VersionedEvent(Event event, long version) {

  public VersionedEvent {
    if (event == null) {
      throw new IllegalArgumentException("event is required");
    }
    if (version < 1) {
      throw new IllegalArgumentException("a stored event has been saved at least once");
    }
  }
}
