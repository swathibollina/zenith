package com.pavan.zenith.common.web.error;

import com.pavan.zenith.common.error.DomainException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * The one error contract for the whole platform: every exception that escapes any controller in any
 * service lands here and leaves as the same JSON shape - the standard problem fields plus two of
 * ours: a stable {@code code} machines branch on, and a {@code traceId} that finds the matching
 * server log.
 *
 * <p>Security stance: only messages written for the caller are quoted (DomainException subclasses,
 * InvalidRequestException, validation messages). Anything else is unexpected, so the body carries a
 * traceId and nothing more - no exception names, no class names, no stack frames. The full stack
 * trace goes to the server log, where it belongs.
 */
@RestControllerAdvice
public class GlobalErrorHandler extends ResponseEntityExceptionHandler {

  // this class's pen for writing into the server log
  private static final Logger LOG = LoggerFactory.getLogger(GlobalErrorHandler.class);
  private static final String CODE = "code";

  /** Any broken business rule, from any service: the exception says what kind and which code. */
  @ExceptionHandler(DomainException.class)
  ProblemDetail handleDomainRule(final DomainException exception) {
    final HttpStatus status =
        switch (exception.kind()) {
          case NOT_FOUND -> HttpStatus.NOT_FOUND; // 404
          case STATE_CONFLICT -> HttpStatus.CONFLICT; // 409
          case UNPROCESSABLE -> HttpStatus.UNPROCESSABLE_ENTITY; // 422
          case PRECONDITION_FAILED -> HttpStatus.PRECONDITION_FAILED;
        };
    return problem(status, exception.code(), exception.getMessage());
  }

  /** A request the adapter could not translate: unknown enum, bad timezone, lone date. */
  @ExceptionHandler(InvalidRequestException.class)
  ProblemDetail handleInvalidRequest(final InvalidRequestException exception) {
    return problem(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", exception.getMessage());
  }

  /** Everything nobody named: say nothing to the stranger, everything to the log. */
  @ExceptionHandler(Exception.class)
  ProblemDetail handleUnexpected(final Exception exception) {
    final String traceId = currentTraceId();
    // the id AND the full stack trace go to the server log - passing the
    // exception as the last argument is what prints the whole trail
    LOG.error("unexpected failure, traceId={}", traceId, exception);
    final ProblemDetail body = ProblemDetail.forStatus(HttpStatus.INTERNAL_SERVER_ERROR);
    body.setTitle(titleFor(HttpStatus.INTERNAL_SERVER_ERROR));
    body.setType(typeFor("UNEXPECTED_ERROR"));
    body.setProperty(CODE, "UNEXPECTED_ERROR");
    body.setProperty(TraceIdFilter.TRACE_ID, traceId);
    return body; // deliberately no detail: internals never leak
  }

  /** Field-check failures: 400 plus an errors[] array naming each offending field. */
  @Override
  protected ResponseEntity<Object> handleMethodArgumentNotValid(
      final MethodArgumentNotValidException exception,
      final HttpHeaders headers,
      final HttpStatusCode status,
      final WebRequest request) {
    final ProblemDetail body =
        problem(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "one or more fields are invalid");
    final List<Map<String, String>> errors = new ArrayList<>();
    for (final FieldError fieldError : exception.getBindingResult().getFieldErrors()) {
      errors.add(Map.of("field", fieldError.getField(), "message", message(fieldError)));
    }
    for (final ObjectError objectError : exception.getBindingResult().getGlobalErrors()) {
      // rules that judge several fields together blame the whole "request"
      errors.add(Map.of("field", "request", "message", message(objectError)));
    }
    body.setProperty("errors", errors);
    return handleExceptionInternal(exception, body, headers, HttpStatus.BAD_REQUEST, request);
  }

  /**
   * The standard exit door: every reply body that Spring's base class builds for framework-level
   * faults (unreadable JSON, wrong media type...) passes through here. We stamp our two fields on
   * so even those bodies keep the full contract.
   */
  @Override
  protected ResponseEntity<Object> handleExceptionInternal(
      final Exception exception,
      final Object body,
      final HttpHeaders headers,
      final HttpStatusCode statusCode,
      final WebRequest request) {
    if (body instanceof ProblemDetail problemDetail) {
      final Map<String, Object> properties = problemDetail.getProperties();
      if (properties == null || !properties.containsKey(CODE)) {
        problemDetail.setProperty(CODE, "REQUEST_REJECTED");
        problemDetail.setType(typeFor("REQUEST_REJECTED"));
      }
      problemDetail.setProperty(TraceIdFilter.TRACE_ID, currentTraceId());
    }
    return super.handleExceptionInternal(exception, body, headers, statusCode, request);
  }

  // --- helpers ---

  private ProblemDetail problem(final HttpStatus status, final String code, final String detail) {
    final ProblemDetail body = ProblemDetail.forStatusAndDetail(status, detail);
    body.setTitle(titleFor(status));
    body.setType(typeFor(code));
    body.setProperty(CODE, code);
    body.setProperty(TraceIdFilter.TRACE_ID, currentTraceId()); // the ticket, on every body
    return body;
  }

  private static String titleFor(final HttpStatus status) {
    return switch (status) {
      case NOT_FOUND -> "Resource not found";
      case CONFLICT -> "Conflicts with current state";
      case UNPROCESSABLE_ENTITY -> "Request can never be processed";
      case BAD_REQUEST -> "Invalid request";
      case PRECONDITION_FAILED -> "Resource has changed";
      default -> "Unexpected error";
    };
  }

  private static URI typeFor(final String code) {
    return URI.create("urn:zenith:problem:" + code);
  }

  // read the ticket from the pocket the filter filled
  private static String currentTraceId() {
    final String fromRequest = MDC.get(TraceIdFilter.TRACE_ID);
    // the filter always sets one during real requests; the fallback only
    // exists for direct unit-test calls where no filter ran
    return fromRequest != null ? fromRequest : UUID.randomUUID().toString();
  }

  private static String message(final ObjectError error) {
    final String text = error.getDefaultMessage();
    return text != null ? text : "invalid";
  }
}
