package com.pavan.zenith.identity.adapter.in.web;

import com.pavan.zenith.identity.config.TokenDenyList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

// ============================================================================
// TWO SMALL TOKEN-FACING ENDPOINTS (Task 2.1, Step 7).
//
// Both demand a VALID ACCESS TOKEN in the Authorization header - they are
// this service's first "show me your token" endpoints, checked exactly the
// way every other zenith service will check tokens in Task 2.2.
//
//   GET  /me           - the mirror: shows what YOUR token says about you.
//   POST /auth/logout  - "this token must stop working NOW": puts the
//                        token's id on the deny-list (so the still-unexpired
//                        token is refused from the next request on) and
//                        deletes the server's memory of the login behind it
//                        (so its refresh token dies too).
// ============================================================================
@RestController
public class AuthController {

  private final TokenDenyList denyList;
  private final OAuth2AuthorizationService authorizations;

  public AuthController(
      final TokenDenyList denyList, final OAuth2AuthorizationService authorizations) {
    this.denyList = denyList;
    this.authorizations = authorizations;
  }

  // Whatever the (already checked) token claims, reflected back. The
  // simplest possible protected endpoint - and a handy live view of the
  // Step 6 claim set.
  @GetMapping("/me")
  Map<String, Object> me(@AuthenticationPrincipal final Jwt token) {
    final Map<String, Object> view = new LinkedHashMap<>();
    view.put("sub", token.getSubject());
    for (final String claim : List.of("org_id", "roles", "permissions", "scope")) {
      if (token.hasClaim(claim)) {
        view.put(claim, token.getClaim(claim));
      }
    }
    return view;
  }

  // Forced logout, in two moves:
  //   1. deny-list this token's id until its natural death - from the next
  //      request on, the token checker refuses it (ADR-0007's mitigation);
  //   2. erase the stored login behind it, if one exists - that kills the
  //      refresh token too, so the caller cannot simply mint a fresh
  //      access token and walk back in.
  @PostMapping("/auth/logout")
  ResponseEntity<Void> logout(@AuthenticationPrincipal final Jwt token) {
    denyList.deny(token.getId(), token.getExpiresAt());
    final OAuth2Authorization login =
        authorizations.findByToken(token.getTokenValue(), OAuth2TokenType.ACCESS_TOKEN);
    if (login != null) {
      authorizations.remove(login);
    }
    return ResponseEntity.noContent().build();
  }
}
