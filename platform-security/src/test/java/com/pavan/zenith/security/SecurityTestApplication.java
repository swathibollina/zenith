package com.pavan.zenith.security;

import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

// A throwaway app, existing ONLY so the module's tests have something to
// guard. It contains - deliberately - not one line of security
// configuration: everything protecting these endpoints comes from
// platform-security's auto-configuration. That absence IS the thing under
// test.
@SpringBootApplication
@RestController
class SecurityTestApplication {

  @GetMapping("/ping")
  String ping() {
    return "pong";
  }

  // The whole point of CurrentUser: the method just DECLARES the parameter
  // and receives the verified caller - no lookup code anywhere.
  @GetMapping("/whoami")
  String whoami(final CurrentUser caller) {
    return caller.username() + " @ " + caller.orgId() + " roles=" + caller.roles();
  }

  // And the whole point of TenantContext: code far from HTTP can ask
  // "which organization is this request for?". require() refuses callers
  // that have no organization instead of guessing one.
  @GetMapping("/tenant")
  String tenant() {
    return TenantContext.require();
  }

  // An observation window into SecurityContextHolder - the per-thread
  // pocket where the token check parks the verified caller. This endpoint
  // reads the pocket TWO ways at once:
  //   * by hand, straight out of SecurityContextHolder;
  //   * via @AuthenticationPrincipal, Spring's built-in shortcut that hands
  //     a controller the principal (for a JWT login: the token object).
  // It then reports whether both ways produced THE SAME object (== compares
  // object identity, not equality) - proving the shortcut is just a
  // convenient reader of the very same pocket.
  @GetMapping("/context")
  String context(@AuthenticationPrincipal final Jwt principal) {
    final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    final boolean sameObject = principal == authentication.getPrincipal();
    return authentication.getClass().getSimpleName()
        + " name="
        + authentication.getName()
        + " sameObject="
        + sameObject;
  }
}
