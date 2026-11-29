package com.pavan.zenith.catalog.adapter.in.web.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

// A custom class-level constraint: a label you can stick on a whole request
// record when one field alone cannot express the rule. @Constraint wires
// the label to the checker class that does the actual work.
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = FutureDateRangeValidator.class)
@Documented
public @interface FutureDateRange {

  // The three members below are required by the Bean Validation standard.
  String message() default "event dates must lie in the future, with startsAt before endsAt";

  Class<?>[] groups() default {}; // advanced on/off grouping - unused here

  Class<? extends Payload>[] payload() default {}; // metadata hook - unused here
}
