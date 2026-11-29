package com.pavan.zenith.catalog.adapter.in.web.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

public class NullOrNotBlankValidator implements ConstraintValidator<NullOrNotBlank, String> {

  @Override
  public boolean isValid(final String value, final ConstraintValidatorContext context) {
    return value == null || !value.isBlank();
  }
}
