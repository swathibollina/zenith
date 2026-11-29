package com.pavan.zenith.catalog.adapter.in.web.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

// The validation engine used directly - no Spring, no HTTP. A frozen clock
// goes in through the standard's own ClockProvider, so even the "is this in
// the future?" rule is testable at an exact chosen moment.
class CreateEventRequestValidationTest {

  private static final Instant FROZEN_NOW = Instant.parse("2026-11-29T10:00:00Z");

  private final Validator validator =
      Validation.byDefaultProvider()
          .configure()
          .clockProvider(() -> Clock.fixed(FROZEN_NOW, ZoneOffset.UTC))
          .buildValidatorFactory()
          .getValidator();

  @Test
  void aFullyValidRequestProducesNoViolations() {
    Set<ConstraintViolation<CreateEventRequest>> violations = validator.validate(valid());

    assertTrue(violations.isEmpty());
  }

  @Test
  void aBlankTitleIsRejectedAndTheViolationNamesTheField() {
    CreateEventRequest request =
        new CreateEventRequest(
            "   ",
            "Asia/Kolkata",
            FROZEN_NOW.plusSeconds(3600),
            FROZEN_NOW.plusSeconds(7200),
            FROZEN_NOW);

    Set<ConstraintViolation<CreateEventRequest>> violations = validator.validate(request);

    assertEquals(1, violations.size());
    ConstraintViolation<CreateEventRequest> violation = violations.iterator().next();
    assertEquals("title", violation.getPropertyPath().toString());
    assertEquals("must not be blank", violation.getMessage());
  }

  @Test
  void aMissingDateIsRejectedByNotNullAloneNotByTheRangeRule() {
    CreateEventRequest request =
        new CreateEventRequest(
            "Aurora Nights", "Asia/Kolkata", null, FROZEN_NOW.plusSeconds(7200), FROZEN_NOW);

    Set<ConstraintViolation<CreateEventRequest>> violations = validator.validate(request);

    assertEquals(1, violations.size());
    assertEquals("startsAt", violations.iterator().next().getPropertyPath().toString());
  }

  @Test
  void startAfterEndIsRejectedByTheRangeRule() {
    CreateEventRequest request =
        new CreateEventRequest(
            "Aurora Nights",
            "Asia/Kolkata",
            FROZEN_NOW.plusSeconds(7200),
            FROZEN_NOW.plusSeconds(3600),
            FROZEN_NOW);

    List<String> messages = messagesFor(request);

    assertEquals(
        List.of("event dates must lie in the future, with startsAt before endsAt"), messages);
  }

  @Test
  void datesInThePastAreRejectedByTheRangeRule() {
    CreateEventRequest request =
        new CreateEventRequest(
            "Aurora Nights",
            "Asia/Kolkata",
            FROZEN_NOW.minusSeconds(7200),
            FROZEN_NOW.minusSeconds(3600),
            FROZEN_NOW);

    assertEquals(1, messagesFor(request).size());
  }

  @Test
  void startExactlyAtThisMomentIsRejectedTheFrozenClockMakesTheBoundaryTestable() {
    CreateEventRequest request =
        new CreateEventRequest(
            "Aurora Nights", "Asia/Kolkata", FROZEN_NOW, FROZEN_NOW.plusSeconds(3600), FROZEN_NOW);

    assertEquals(1, messagesFor(request).size());
  }

  private List<String> messagesFor(final CreateEventRequest request) {
    return validator.validate(request).stream().map(ConstraintViolation::getMessage).toList();
  }

  private static CreateEventRequest valid() {
    return new CreateEventRequest(
        "Aurora Nights",
        "Asia/Kolkata",
        FROZEN_NOW.plusSeconds(3600),
        FROZEN_NOW.plusSeconds(7200),
        FROZEN_NOW);
  }
}
