package com.pavan.zenith.catalog.application.port.in;

import com.pavan.zenith.catalog.domain.model.Reason;
import java.util.UUID;

// The inputs of "cancel this event". The reason is required here: whoever
// turns a bodyless DELETE into this command must supply one.
public record CancelEventCommand(UUID eventId, Reason reason) {

  public CancelEventCommand {
    if (eventId == null) {
      throw new IllegalArgumentException("eventId must not be null");
    }
    if (reason == null) {
      throw new IllegalArgumentException("reason must not be null");
    }
  }
}
