package com.pavan.zenith.catalog.domain.exception;

import com.pavan.zenith.common.error.ProblemKind;
import java.util.UUID;

public class EventNotFoundException extends DomainException {

  public EventNotFoundException(final UUID eventId) {
    super("no event exists with id: " + eventId); // the note, written for the caller
  }

  @Override // answering the parent's forced question: what kind am I?
  public ProblemKind kind() {
    return ProblemKind.NOT_FOUND;
  }

  @Override
  public String code() {
    return "EVENT_NOT_FOUND"; // published once, frozen forever
  }
}
