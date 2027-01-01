package com.pavan.zenith.security;

import java.util.List;

// ============================================================================
// THE AUTHENTICATED CALLER, AS A PLAIN JAVA OBJECT.
//
// A controller method that wants to know who is calling simply declares a
// parameter of this type:
//
//   @GetMapping("/something")
//   String something(CurrentUser caller) { ... }
//
// and receives it filled in - no token parsing, no SecurityContextHolder,
// no security imports in business code. The filling-in is done by
// CurrentUserArgumentResolver, which reads the verified token once and
// builds this record from it.
//
// Field by field:
//   username    - the token's sub field: who logged in.
//   orgId       - the caller's organization, or null for callers that have
//                 none (machine callers; services are not people). Code
//                 that MUST have an organization should rely on
//                 TenantContext.require() instead of null-checking here.
//   roles       - the hats the caller wears ("USER", "ADMIN", ...).
//   permissions - the exact actions those hats allow ("events:read", ...).
//                 Authorization rules check THESE, not role names.
// ============================================================================
public record CurrentUser(
    String username, String orgId, List<String> roles, List<String> permissions) {}
