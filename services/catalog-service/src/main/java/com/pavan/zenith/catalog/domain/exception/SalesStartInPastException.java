package com.pavan.zenith.catalog.domain.exception;

import com.pavan.zenith.common.error.ProblemKind;
import java.time.Instant;
import java.util.UUID;

public class SalesStartInPastException extends DomainException {

  public SalesStartInPastException(final UUID eventId, final Instant salesStart) {
    super("sales start must be in the future to publish event " + eventId + ": " + salesStart);
  }

  @Override
  public ProblemKind kind() {
    // Conflicts with the resource's current state: move salesStart forward
    // (or publish sooner) and the same request succeeds.
    return ProblemKind.STATE_CONFLICT;
  }

  @Override
  public String code() {
    return "SALES_START_IN_PAST";
  }
}
