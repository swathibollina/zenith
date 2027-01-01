package com.pavan.zenith.security;

import java.util.List;
import org.springframework.core.MethodParameter;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

// ============================================================================
// HOW A CurrentUser PARAMETER GETS FILLED IN.
//
// Spring MVC builds the arguments for every controller method call, and it
// lets us teach it new parameter types through this hook (a
// HandlerMethodArgumentResolver). Registered once, it means: "whenever a
// controller method declares a CurrentUser parameter, call me - I will
// produce the value."
//
// The value comes from SecurityContextHolder, Spring's per-thread pocket
// where the token check parked the verified caller earlier in the request.
// So this class is the ONLY place in the platform that digs the caller out
// by hand; every controller gets it as a ready-made object.
// ============================================================================
public final class CurrentUserArgumentResolver implements HandlerMethodArgumentResolver {

  // "Is this parameter mine to fill?" - yes, exactly for CurrentUser.
  @Override
  public boolean supportsParameter(final MethodParameter parameter) {
    return CurrentUser.class.equals(parameter.getParameterType());
  }

  // Build the CurrentUser from the verified token of this request.
  @Override
  public Object resolveArgument(
      final MethodParameter parameter,
      final ModelAndViewContainer mavContainer,
      final NativeWebRequest webRequest,
      final WebDataBinderFactory binderFactory) {
    final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    // With the guard on, no request reaches a controller without a verified
    // token - this refusal only fires if someone wires CurrentUser into an
    // endpoint that was deliberately left open. Fail closed, never guess.
    if (!(authentication instanceof JwtAuthenticationToken jwtAuthentication)) {
      throw new AccessDeniedException("no authenticated caller on this request");
    }
    final Jwt token = jwtAuthentication.getToken();
    return new CurrentUser(
        token.getSubject(),
        token.getClaimAsString("org_id"), // null for callers without one
        stringList(token, "roles"),
        stringList(token, "permissions"));
  }

  // Absent list claims (machine tokens carry no roles/permissions) become
  // empty lists - nicer for callers than null.
  private static List<String> stringList(final Jwt token, final String claim) {
    final List<String> values = token.getClaimAsStringList(claim);
    return values == null ? List.of() : values;
  }
}
