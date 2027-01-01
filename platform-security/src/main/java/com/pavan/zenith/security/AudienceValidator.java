package com.pavan.zenith.security;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

// ============================================================================
// "WAS THIS TOKEN MINTED FOR *THIS* SERVICE?" (Task 2.2, Step 1).
//
// A token's `aud` (audience) field lists the services it may be shown to.
// Without this check, ANY valid token from our identity-service would open
// EVERY service's door - a token meant for a low-stakes service could be
// replayed against a high-stakes one. With it, a token is a key to the
// doors it names, not a master key.
//
// Spring ships validators for issuer and timestamps but leaves the
// audience rule to each system (audiences are system-specific), so this
// tiny class is ours.
// ============================================================================
final class AudienceValidator implements OAuth2TokenValidator<Jwt> {

  private final String expectedAudience;

  AudienceValidator(final String expectedAudience) {
    this.expectedAudience = expectedAudience;
  }

  @Override
  public OAuth2TokenValidatorResult validate(final Jwt token) {
    // getAudience() is never null - an absent claim gives an empty list,
    // which correctly fails the check: no audience = minted for nobody.
    if (token.getAudience().contains(expectedAudience)) {
      return OAuth2TokenValidatorResult.success();
    }
    return OAuth2TokenValidatorResult.failure(
        new OAuth2Error(
            "invalid_token",
            "the token was not minted for this service (aud lacks '" + expectedAudience + "')",
            null));
  }
}
