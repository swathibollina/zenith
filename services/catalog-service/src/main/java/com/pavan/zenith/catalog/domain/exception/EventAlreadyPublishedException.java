package com.pavan.zenith.catalog.domain.exception;

import com.pavan.zenith.common.error.ProblemKind;
import java.util.UUID;

public class EventAlreadyPublishedException extends DomainException {

  public EventAlreadyPublishedException(final UUID eventId) {
    super("event is already published: " + eventId);
  }

  @Override
  public ProblemKind kind() {
    return ProblemKind.STATE_CONFLICT;
  }

  @Override
  public String code() {
    return "EVENT_ALREADY_PUBLISHED";
  }
}
