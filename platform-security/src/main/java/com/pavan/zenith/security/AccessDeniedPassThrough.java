package com.pavan.zenith.security;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

// ============================================================================
// A SECURITY REFUSAL MUST STAY A SECURITY REFUSAL.
//
// Every zenith service carries a catch-all error handler (platform-common's
// GlobalErrorHandler) that turns unexpected exceptions into a tidy 500
// response. Good for bugs - poison for refusals: when a method rule like
// @PreAuthorize says no, it throws AccessDeniedException, and the catch-all
// would dress that up as "internal server error". Wrong on both counts: the
// server is fine, and the caller deserves the honest answer (403).
//
// This advice runs FIRST (highest precedence) and simply throws the refusal
// onwards, out of the controller machinery and back into the filter chain -
// where ExceptionTranslationFilter, the chain's refusal interpreter, turns
// it into the proper 403. Registered only while the security module is
// switched on; without security there is nothing to refuse.
// ============================================================================
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class AccessDeniedPassThrough {

  @ExceptionHandler(AccessDeniedException.class)
  public void letTheSecurityChainAnswer(final AccessDeniedException refusal) {
    // not handled here - re-thrown so the chain answers with a clean 403
    throw refusal;
  }
}
