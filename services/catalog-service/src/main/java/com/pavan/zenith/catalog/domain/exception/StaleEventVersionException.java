package com.pavan.zenith.catalog.domain.exception;

import com.pavan.zenith.common.error.ProblemKind;
import java.util.UUID;

// Thrown when a replace arrives carrying a version that is no longer the
// current one: someone else saved the event after this client read it.
// Overwriting silently would throw away that person's work, so we refuse
// and ask the client to read the fresh state and try again.
public class StaleEventVersionException extends DomainException {

  public StaleEventVersionException(final UUID eventId) {
    super("event " + eventId + " was changed after you read it; GET it again and retry");
  }

  @Override
  public String code() {
    return "EVENT_VERSION_STALE";
  }

  @Override
  public ProblemKind kind() {
    return ProblemKind.PRECONDITION_FAILED;
  }
}
