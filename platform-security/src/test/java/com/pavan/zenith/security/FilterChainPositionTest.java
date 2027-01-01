package com.pavan.zenith.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;

// ============================================================================
// "WHERE EXACTLY IS YOUR JWT VALIDATED?" - ANSWERED BY POINTING.
//
// The security chain is not just something that appears in logs - it is an
// ordinary Spring bean, and this test injects it and reads its filter list
// like any other Java object. Three facts get pinned:
//
//   * the token check (BearerTokenAuthenticationFilter) IS in the chain -
//     that filter is the exact place every incoming JWT is verified:
//     signature against the published keys, issuer, audience, time window;
//   * our TenantContextFilter sits IMMEDIATELY after it - it reads the
//     caller's organization out of the verified token, so one position
//     earlier would mean trusting an unverified one. If anyone ever
//     reorders the chain, this test fails before any human notices;
//   * the door policy (AuthorizationFilter) comes LAST - authentication
//     ("who are you?") happens in the middle of the chain, authorization
//     ("may you enter?") at the very end. Different questions, different
//     filters.
//
// The first test also PRINTS the chain with positions, so a plain test run
// shows the same list the TRACE log shows on a live request.
// ============================================================================
@SpringBootTest(
    classes = SecurityTestApplication.class,
    properties = {
      // the guard switched on, with throwaway settings: no request in this
      // test carries a token, so the key page is never actually fetched
      "zenith.security.enabled=true",
      "zenith.security.jwks-uri=http://localhost:1/jwks",
      "zenith.security.issuer=http://test-issuer",
      "zenith.security.audience=test-service"
    })
class FilterChainPositionTest {

  // The chain, injected like any other bean.
  @Autowired private SecurityFilterChain chain;

  @Test
  void theTokenCheckIsANamedFilterAtAPrintablePosition() {
    final List<String> names = filterNames();
    // the same list the TRACE log prints, now produced from plain Java
    for (int i = 0; i < names.size(); i++) {
      System.out.printf("%2d/%d  %s%n", i + 1, names.size(), names.get(i));
    }
    assertThat(names).contains(BearerTokenAuthenticationFilter.class.getSimpleName());
  }

  @Test
  void ourTenantFilterSitsImmediatelyAfterTheTokenCheck() {
    final List<String> names = filterNames();
    final int tokenCheck = names.indexOf(BearerTokenAuthenticationFilter.class.getSimpleName());
    final int tenantFilter = names.indexOf(TenantContextFilter.class.getSimpleName());
    // one position earlier would mean reading an UNVERIFIED token
    assertThat(tenantFilter).isEqualTo(tokenCheck + 1);
  }

  @Test
  void theDoorPolicyComesLast() {
    final List<String> names = filterNames();
    // everything before it establishes WHO is calling; the final filter
    // decides whether that caller MAY enter
    assertThat(names.getLast()).isEqualTo(AuthorizationFilter.class.getSimpleName());
  }

  private List<String> filterNames() {
    return chain.getFilters().stream().map(filter -> filter.getClass().getSimpleName()).toList();
  }
}
