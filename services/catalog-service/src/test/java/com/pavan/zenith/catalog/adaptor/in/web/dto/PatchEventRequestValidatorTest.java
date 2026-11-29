package com.pavan.zenith.catalog.adapter.in.web.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import org.junit.jupiter.api.Test;

// The PATCH DTO's contract: absence is always fine, presence must be sound.
class PatchEventRequestValidationTest {

  private static final Instant FROZEN_NOW = Instant.parse("2026-11-29T10:00:00Z");

  private final Validator validator =
      Validation.byDefaultProvider()
          .configure()
          .clockProvider(() -> Clock.fixed(FROZEN_NOW, ZoneOffset.UTC))
          .buildValidatorFactory()
          .getValidator();

  @Test
  void anEntirelyEmptyPatchIsValidBecauseAbsentMeansLeaveUnchanged() {
    PatchEventRequest request = new PatchEventRequest(null, null, null, null, null);

    assertTrue(validator.validate(request).isEmpty());
  }

  @Test
  void aBlankTitleIsRejectedEvenThoughANullOneIsFine() {
    PatchEventRequest request = new PatchEventRequest("   ", null, null, null, null);

    Set<ConstraintViolation<PatchEventRequest>> violations = validator.validate(request);

    assertEquals(1, violations.size());
    ConstraintViolation<PatchEventRequest> violation = violations.iterator().next();
    assertEquals("title", violation.getPropertyPath().toString());
    assertEquals("must not be blank when present", violation.getMessage());
  }

  @Test
  void pastDatesAreRejectedWhenBothArePresent() {
    PatchEventRequest request =
        new PatchEventRequest(
            null, null, FROZEN_NOW.minusSeconds(7200), FROZEN_NOW.minusSeconds(3600), null);

    assertEquals(1, validator.validate(request).size());
  }
}
