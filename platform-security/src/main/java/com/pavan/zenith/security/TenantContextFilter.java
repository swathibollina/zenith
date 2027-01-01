package com.pavan.zenith.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

// ============================================================================
// THE ONE PLACE THAT FILLS TenantContext.
//
// A filter is a piece of code the web server runs on EVERY request, before
// (and around) the controller. This one is registered to run right AFTER
// the token check: by the time it runs, the token has already been
// verified and parked in SecurityContextHolder (Spring's own per-thread
// pocket for "who is calling"). We copy ONE field out of it - org_id, the
// caller's organization - into TenantContext, run the rest of the request,
// and ALWAYS empty the pocket afterwards.
//
// The try/finally is the most important part of the file. Server threads
// are reused: after this request ends, the same thread serves somebody
// else. Without the finally, a request that crashed halfway would leave
// its organization in the pocket - and the NEXT caller on that thread
// would silently inherit it. The finally runs on success, on error, on
// anything.
//
// Callers without an org_id (machine callers, tokens from before the claim
// existed) simply leave the pocket empty - and TenantContext.require()
// turns "empty" into a refusal wherever an organization is a must.
// ============================================================================
public final class TenantContextFilter extends OncePerRequestFilter {

  @Override
  protected void doFilterInternal(
      final HttpServletRequest request, final HttpServletResponse response, final FilterChain chain)
      throws ServletException, IOException {
    // What the token check left for us: the verified caller, or nothing.
    final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication instanceof JwtAuthenticationToken jwtAuthentication) {
      final String organizationId = jwtAuthentication.getToken().getClaimAsString("org_id");
      if (organizationId != null) {
        TenantContext.set(organizationId);
      }
    }
    try {
      // hand the request onwards - controller and everything below run here
      chain.doFilter(request, response);
    } finally {
      // always empty the pocket, crash or no crash (see header)
      TenantContext.clear();
    }
  }
}
