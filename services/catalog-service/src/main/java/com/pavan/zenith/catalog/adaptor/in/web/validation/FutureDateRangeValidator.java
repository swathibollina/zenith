package com.pavan.zenith.catalog.adapter.in.web.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.time.Instant;

// The checker behind @FutureDateRange. One rule, one job: it judges the
// relationship between the two dates. Missing dates are not its business -
// @NotNull owns those - so nulls pass here to avoid double-reporting.
public class FutureDateRangeValidator
    implements ConstraintValidator<FutureDateRange, HasEventDates> {

  @Override
  public boolean isValid(final HasEventDates request, final ConstraintValidatorContext context) {
    if (request == null || request.startsAt() == null || request.endsAt() == null) {
      return true;
    }
    // Even the validation standard knows time must be swappable: the clock
    // comes from the context, never from a bare Instant.now().
    Instant now = Instant.now(context.getClockProvider().getClock());
    return request.startsAt().isAfter(now) && request.startsAt().isBefore(request.endsAt());
  }
}
