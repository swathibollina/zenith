package com.pavan.zenith.common.web.error;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pavan.zenith.common.error.DomainException;
import com.pavan.zenith.common.error.ProblemKind;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.context.request.ServletWebRequest;

// Plain unit tests: the handler is just a class with methods, so we call the
// methods with hand-made exceptions and inspect the ProblemDetail they build.
// The full over-HTTP proof lives in catalog-service's slice tests.
class GlobalErrorHandlerTest {

  private final GlobalErrorHandler handler = new GlobalErrorHandler();

  @BeforeEach
  void pinTraceId() {
    MDC.put(TraceIdFilter.TRACE_ID, "test-trace-1");
  }

  @AfterEach
  void clearTraceId() {
    MDC.remove(TraceIdFilter.TRACE_ID);
  }

  // Three throwaway rules, one per refusal kind, so the test does not need
  // any real service's exceptions.
  private static final class SeatNotFound extends DomainException {
    SeatNotFound() {
      super("no seat exists with number: 42");
    }

    @Override
    public String code() {
      return "SEAT_NOT_FOUND";
    }

    @Override
    public ProblemKind kind() {
      return ProblemKind.NOT_FOUND;
    }
  }

  private static final class SeatAlreadyTaken extends DomainException {
    SeatAlreadyTaken() {
      super("seat 42 is already taken");
    }

    @Override
    public String code() {
      return "SEAT_ALREADY_TAKEN";
    }

    @Override
    public ProblemKind kind() {
      return ProblemKind.STATE_CONFLICT;
    }
  }

  private static final class SeatNumberNegative extends DomainException {
    SeatNumberNegative() {
      super("a seat number can never be negative");
    }

    @Override
    public String code() {
      return "SEAT_NUMBER_NEGATIVE";
    }

    @Override
    public ProblemKind kind() {
      return ProblemKind.UNPROCESSABLE;
    }
  }

  private static final class SeatMapChanged extends DomainException {
    SeatMapChanged() {
      super("the seat map was changed after you read it; fetch it again and retry");
    }

    @Override
    public String code() {
      return "SEAT_MAP_CHANGED";
    }

    @Override
    public ProblemKind kind() {
      return ProblemKind.PRECONDITION_FAILED;
    }
  }

  @Test
  void notFoundKindBecomes404WithTheExceptionsOwnCode() {
    ProblemDetail body = handler.handleDomainRule(new SeatNotFound());

    assertEquals(404, body.getStatus());
    assertEquals("Resource not found", body.getTitle());
    assertEquals("no seat exists with number: 42", body.getDetail());
    assertEquals("urn:zenith:problem:SEAT_NOT_FOUND", body.getType().toString());
    assertEquals("SEAT_NOT_FOUND", body.getProperties().get("code"));
    assertEquals("test-trace-1", body.getProperties().get("traceId"));
  }

  @Test
  void stateConflictKindBecomes409() {
    ProblemDetail body = handler.handleDomainRule(new SeatAlreadyTaken());

    assertEquals(409, body.getStatus());
    assertEquals("Conflicts with current state", body.getTitle());
    assertEquals("SEAT_ALREADY_TAKEN", body.getProperties().get("code"));
  }

  @Test
  void unprocessableKindBecomes422() {
    ProblemDetail body = handler.handleDomainRule(new SeatNumberNegative());

    assertEquals(422, body.getStatus());
    assertEquals("Request can never be processed", body.getTitle());
    assertEquals("SEAT_NUMBER_NEGATIVE", body.getProperties().get("code"));
  }

  @Test
  void preconditionFailedKindBecomes412() {
    ProblemDetail body = handler.handleDomainRule(new SeatMapChanged());

    assertEquals(412, body.getStatus());
    assertEquals("Resource has changed", body.getTitle());
    assertEquals(
        "the seat map was changed after you read it; fetch it again and retry", body.getDetail());
    assertEquals("SEAT_MAP_CHANGED", body.getProperties().get("code"));
  }

  @Test
  void untranslatableRequestsBecome400WithTheCallerSafeMessage() {
    ProblemDetail body =
        handler.handleInvalidRequest(new InvalidRequestException("unknown timezone: Mars/Crater"));

    assertEquals(400, body.getStatus());
    assertEquals("Invalid request", body.getTitle());
    assertEquals("INVALID_REQUEST", body.getProperties().get("code"));
    assertEquals("unknown timezone: Mars/Crater", body.getDetail());
  }

  @Test
  void unexpectedFailuresCarryOnlyATraceIdNeverTheMessage() {
    ProblemDetail body =
        handler.handleUnexpected(new NullPointerException("password for events_db is hunter2"));

    assertEquals(500, body.getStatus());
    assertEquals("Unexpected error", body.getTitle());
    assertEquals("UNEXPECTED_ERROR", body.getProperties().get("code"));
    assertEquals("test-trace-1", body.getProperties().get("traceId"));
    assertNull(body.getDetail(), "an unexpected failure must never quote the exception");
  }

  @Test
  void validationFailureNamesEveryOffendingField() throws Exception {
    BeanPropertyBindingResult binding =
        new BeanPropertyBindingResult(new Object(), "createEventRequest");
    binding.addError(new FieldError("createEventRequest", "title", "must not be blank"));
    binding.addError(new ObjectError("createEventRequest", "event dates must lie in the future"));
    MethodParameter parameter =
        new MethodParameter(getClass().getDeclaredMethod("sampleMethod", String.class), 0);

    ResponseEntity<Object> response =
        handler.handleMethodArgumentNotValid(
            new MethodArgumentNotValidException(parameter, binding),
            new HttpHeaders(),
            HttpStatus.BAD_REQUEST,
            new ServletWebRequest(new MockHttpServletRequest()));

    ProblemDetail body = (ProblemDetail) response.getBody();
    assertNotNull(body);
    assertEquals(400, body.getStatus());
    assertEquals("VALIDATION_FAILED", body.getProperties().get("code"));
    @SuppressWarnings("unchecked")
    List<Map<String, String>> errors =
        (List<Map<String, String>>) body.getProperties().get("errors");
    assertEquals(2, errors.size());
    assertTrue(errors.contains(Map.of("field", "title", "message", "must not be blank")));
    assertTrue(
        errors.contains(
            Map.of("field", "request", "message", "event dates must lie in the future")));
  }

  @Test
  void frameworkFaultBodiesGetTheSharedFieldsStampedOn() {
    // Spring's base class builds bodies for faults like unreadable JSON and
    // routes them through handleExceptionInternal; those bodies must leave
    // with a code and a traceId too.
    ProblemDetail sparse = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);

    ResponseEntity<Object> response =
        handler.handleExceptionInternal(
            new RuntimeException("unused"),
            sparse,
            new HttpHeaders(),
            HttpStatus.BAD_REQUEST,
            new ServletWebRequest(new MockHttpServletRequest()));

    ProblemDetail body = (ProblemDetail) response.getBody();
    assertNotNull(body);
    assertEquals("REQUEST_REJECTED", body.getProperties().get("code"));
    assertEquals("test-trace-1", body.getProperties().get("traceId"));
  }

  @SuppressWarnings("unused")
  private void sampleMethod(final String ignored) {
    // exists only so the validation test can build a real MethodParameter
  }
}
