package com.pavan.zenith.identity.config;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AccessTokenAuthenticationToken;

// ============================================================================
// REFRESH-TOKEN REUSE DETECTION (Task 2.1, Step 3).
//
// Rotation means: every time a refresh token is used, it is swapped for a new
// one. The old value stops working. So at any moment exactly ONE refresh
// token per login should exist in the world.
//
// If an ALREADY-SWAPPED token shows up again, two parties are holding copies
// of the same login - the real app and a thief. We cannot tell which one just
// called. So we do the only safe thing: kill the whole family (the login's
// current tokens too). Both parties are logged out; the real user signs in
// again; the thief gains nothing.
//
// The library forgets an old token value the moment it rotates it, so it
// cannot recognize a replay by itself. This guard keeps the memory:
//
//   rememberedOldTokens:  old token value -> id of the login it belonged to
//
// In-memory for now, like every other store in this service. Step 9 moves
// identity data into Postgres.
// ============================================================================
public class RefreshTokenReuseGuard {

  private static final Logger log = LoggerFactory.getLogger(RefreshTokenReuseGuard.class);

  private final OAuth2AuthorizationService authorizations;
  private final Map<String, String> rememberedOldTokens = new ConcurrentHashMap<>();

  public RefreshTokenReuseGuard(final OAuth2AuthorizationService authorizations) {
    this.authorizations = authorizations;
  }

  // Called after every SUCCESSFUL token request. If it was a refresh, the
  // token the caller just handed in is now dead - remember its value and
  // which login it belonged to.
  public void afterTokenResponse(final HttpServletRequest request, final Authentication result) {
    if (!"refresh_token".equals(request.getParameter("grant_type"))) {
      return;
    }
    final String usedToken = request.getParameter("refresh_token");
    final OAuth2RefreshToken newToken =
        ((OAuth2AccessTokenAuthenticationToken) result).getRefreshToken();
    if (usedToken == null || newToken == null) {
      return;
    }
    final OAuth2Authorization login =
        authorizations.findByToken(newToken.getTokenValue(), OAuth2TokenType.REFRESH_TOKEN);
    if (login != null) {
      rememberedOldTokens.put(usedToken, login.getId());
    }
  }

  // Called before every FAILED token request. If the caller presented a
  // token we remember as already-swapped, that is a replay: revoke the
  // whole login it belonged to.
  public void beforeErrorResponse(final HttpServletRequest request) {
    if (!"refresh_token".equals(request.getParameter("grant_type"))) {
      return;
    }
    final String presented = request.getParameter("refresh_token");
    if (presented == null) {
      return;
    }
    final String loginId = rememberedOldTokens.get(presented);
    if (loginId == null) {
      return; // unknown garbage, not a replay of one of ours
    }
    final OAuth2Authorization login = authorizations.findById(loginId);
    if (login != null) {
      authorizations.remove(login); // the family dies: newest tokens included
    }
    rememberedOldTokens.values().removeIf(id -> id.equals(loginId));
    log.warn("Refresh token replay detected - revoked the whole session family {}", loginId);
  }
}
