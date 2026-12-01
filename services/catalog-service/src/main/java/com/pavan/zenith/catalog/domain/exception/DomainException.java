package com.pavan.zenith.catalog.domain.exception;

// Shared parent of every broken-business-rule exception in this service.
// Abstract on purpose: a bare DomainException names no rule, so it can never
// be thrown directly - only subclasses whose names state the exact rule.
// Names and messages speak business language, never technology.
//
// Since Task 1.8 it extends the platform-wide base, so the one shared web
// handler in platform-common can catch every service's refusals without
// knowing any of them by name. Each subclass states its ProblemKind -
// still pure business language, no HTTP in sight.
public abstract class DomainException extends com.pavan.zenith.common.error.DomainException {

  protected DomainException(final String message) {
    super(message);
  }
}
