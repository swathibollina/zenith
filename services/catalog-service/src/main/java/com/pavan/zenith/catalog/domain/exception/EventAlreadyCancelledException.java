package com.pavan.zenith.catalog.domain.exception;

import com.pavan.zenith.common.error.ProblemKind;
import java.util.UUID;

public class EventAlreadyCancelledException extends DomainException {

  public EventAlreadyCancelledException(final UUID eventId) {
    super("a cancelled event stays cancelled: " + eventId);
  }

  @Override
  public ProblemKind kind() {
    return ProblemKind.STATE_CONFLICT;
  }

  @Override
  public String code() {
    return "EVENT_ALREADY_CANCELLED";
  }
}
