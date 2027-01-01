package com.pavan.zenith.identity.config;

import com.pavan.zenith.identity.adapter.out.persistence.IdentityDirectory;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;

// ============================================================================
// WHAT GOES INSIDE THE ACCESS TOKEN (Task 2.1, Step 6; values from the
// database since Step 9).
//
// A JWT access token is a signed list of FIELDS (each field is called a
// "claim"). The library already writes the basics: sub (who), iss (who made
// it), exp (when it dies), scope (what was asked for). This class adds the
// fields OUR services will need on every request:
//
//   org_id      - which customer organization the caller belongs to. Every
//                 tenant-owned table in zenith has an org_id column; services
//                 use THIS field to keep one organization's data away from
//                 another's (the multi-tenancy story, Task 2.2).
//   roles       - the hats the user wears ("USER", "ADMIN", ...).
//   permissions - the exact actions those hats allow. Services check these,
//                 not the role names, so a role can gain or lose an action
//                 WITHOUT code changes in every service - and since Step 9
//                 that is literally one database row, no restart needed.
//   aud         - which services may ACCEPT this token (Task 2.2 Step 1).
//                 Every resource server compares this list with its own
//                 name and refuses tokens minted for somebody else.
//
// TWO RULES that shaped this:
//   1. Nothing secret goes in. A JWT is SIGNED (nobody can change it) but
//      NOT ENCRYPTED (anybody can read it). Billboard rule: if a claim
//      would hurt printed on a billboard, it stays out.
//   2. Machine tokens (client_credentials) stay lean: a service is not a
//      person - it has no organization and no roles. It keeps sub + scope.
//
// WHERE THE VALUES COME FROM (Step 9): the identity tables, through
// IdentityDirectory. org_id from the user's membership; permissions from
// the role_permissions links of the user's hats. Roles themselves ride
// along from the login. Cost: two small indexed SELECTs per token signing
// - once per 10 minutes per user, not per request.
// ============================================================================
@Configuration
public class TokenClaimsConfig {

  // The library calls this hook once for EVERY token it is about to sign,
  // handing over a context: what kind of token, which flow asked for it,
  // who the user is. We add our claims; the library signs the result.
  @Bean
  OAuth2TokenCustomizer<JwtEncodingContext> accessTokenClaims(final IdentityDirectory directory) {
    return context -> {
      // Only access tokens. (The same hook would also fire for other
      // signable tokens, e.g. OIDC id tokens if we ever enable them.)
      if (!OAuth2TokenType.ACCESS_TOKEN.equals(context.getTokenType())) {
        return;
      }
      // Which services may ACCEPT this token (Task 2.2 Step 1). One entry
      // today; the list grows as more services join the platform. This sits
      // BEFORE the machine-flow return on purpose: machine tokens visit
      // services too, so they need doors named just the same.
      context.getClaims().audience(List.of("catalog-service"));

      // Machine flow: no human behind the call -> no human claims (rule 2).
      if (AuthorizationGrantType.CLIENT_CREDENTIALS.equals(context.getAuthorizationGrantType())) {
        return;
      }

      // The logged-in user. Spring stores roles as "ROLE_USER"; the token
      // carries the plain name "USER".
      final String username = context.getPrincipal().getName();
      final List<String> roles =
          context.getPrincipal().getAuthorities().stream()
              .map(GrantedAuthority::getAuthority)
              .filter(authority -> authority.startsWith("ROLE_"))
              .map(authority -> authority.substring("ROLE_".length()))
              .toList();

      context
          .getClaims()
          .claim("roles", roles)
          .claim("permissions", directory.permissionsOf(roles));

      // A user without any membership gets NO org_id claim at all - better
      // an obviously missing field than an invented organization. Services
      // that require org_id will refuse such a token, which is correct for
      // a half-set-up account.
      directory
          .organizationOf(username)
          .ifPresent(orgId -> context.getClaims().claim("org_id", orgId));
    };
  }
}
