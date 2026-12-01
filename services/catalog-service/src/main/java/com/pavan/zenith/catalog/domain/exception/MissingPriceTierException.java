package com.pavan.zenith.catalog.domain.exception;

import com.pavan.zenith.common.error.ProblemKind;
import java.util.UUID;

public class MissingPriceTierException extends DomainException {

  public MissingPriceTierException(final UUID eventId) {
    super("an event cannot be published without at least one price tier: " + eventId);
  }

  @Override
  public ProblemKind kind() {
    return ProblemKind.STATE_CONFLICT;
  }

  @Override
  public String code() {
    return "EVENT_HAS_NO_PRICE_TIER";
  }
}
