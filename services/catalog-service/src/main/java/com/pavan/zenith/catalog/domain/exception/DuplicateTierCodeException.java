package com.pavan.zenith.catalog.domain.exception;

import com.pavan.zenith.catalog.domain.model.TierCode;
import com.pavan.zenith.common.error.ProblemKind;
import java.util.UUID;

public class DuplicateTierCodeException extends DomainException {

  public DuplicateTierCodeException(final UUID eventId, final TierCode code) {
    super("tier code already exists on event " + eventId + ": " + code.value());
  }

  @Override
  public ProblemKind kind() {
    return ProblemKind.STATE_CONFLICT;
  }

  @Override
  public String code() {
    return "DUPLICATE_TIER_CODE";
  }
}
