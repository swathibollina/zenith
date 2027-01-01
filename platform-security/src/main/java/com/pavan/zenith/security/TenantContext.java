package com.pavan.zenith.security;

import java.util.Optional;
import org.springframework.security.access.AccessDeniedException;

// ============================================================================
// "WHICH ORGANIZATION IS THIS REQUEST FOR?" - ASKABLE FROM ANYWHERE.
//
// Every token minted for a human carries an org_id field: the customer
// organization the caller belongs to. Controllers could read it from the
// token - but the code that NEEDS it most (repositories keeping one
// organization's rows away from another's) lives far from anything
// HTTP-shaped. This class is the hand-off point: a small pocket, filled
// once per request by TenantContextFilter, readable from any layer
// without touching HTTP or tokens.
//
// WHY A ThreadLocal: a web server handles many requests at the same time,
// one thread per request. A ThreadLocal is a variable with a SEPARATE
// value per thread - so two requests running side by side can never see
// each other's organization. One plain static variable here would be a
// catastrophic bug: tenants would bleed into each other under load.
//
// THE RULES:
//   * only TenantContextFilter fills and empties the pocket (set/clear are
//     deliberately not public - business code can read, never write);
//   * the pocket is ALWAYS emptied when the request ends, even if the
//     request died with an exception - threads are reused for later
//     requests, and a leftover value would hand the next caller somebody
//     else's organization;
//   * require() fails CLOSED: code that needs an organization and finds
//     none refuses the request (403), it never guesses one.
// ============================================================================
public final class TenantContext {

  // One value per thread. The generic type is the organization id.
  private static final ThreadLocal<String> CURRENT_ORGANIZATION = new ThreadLocal<>();

  private TenantContext() {
    // never built - the class is just a named pocket with rules
  }

  // Package-private on purpose: only the filter (same package) may write.
  static void set(final String organizationId) {
    CURRENT_ORGANIZATION.set(organizationId);
  }

  // Package-private on purpose: only the filter may empty the pocket.
  // remove() (not set(null)) tells the JVM to fully detach the value from
  // the thread - important because server threads live for hours.
  static void clear() {
    CURRENT_ORGANIZATION.remove();
  }

  // For code that can sensibly handle "no organization" (e.g. an endpoint
  // that serves both humans and machines).
  public static Optional<String> get() {
    return Optional.ofNullable(CURRENT_ORGANIZATION.get());
  }

  // For code that MUST have an organization (anything touching
  // tenant-owned data). No organization -> the request is refused with
  // 403, never served with guessed data. Machine callers have no
  // organization, so they land here if they stray into tenant endpoints -
  // which is exactly right.
  public static String require() {
    final String organizationId = CURRENT_ORGANIZATION.get();
    if (organizationId == null) {
      throw new AccessDeniedException("this request carries no organization");
    }
    return organizationId;
  }
}
