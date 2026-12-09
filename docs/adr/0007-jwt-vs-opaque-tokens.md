# ADR-0007: JWT access tokens, not opaque tokens

## Context

Every zenith service must answer, on every single request: who is calling,
and may they do this? The caller proves itself with an access token issued
by identity-service (Task 2.1). Two token shapes exist, and the choice
decides how the WHOLE platform checks requests:

- An **opaque token** is a random string that means nothing by itself. The
  service receiving it must ask identity-service - "is this token good, and
  who is behind it?" - on every request. (The OAuth2 name for that call is
  *introspection*.)
- A **self-contained token (a JWT)** carries the facts themselves - `sub`,
  `org_id`, `roles`, `permissions`, `scope` (the Step 6 claim set) - signed
  by identity-service. Any service can check the signature against the
  public key published at `/oauth2/jwks` and read the facts locally. No
  call home.

## Options considered

1. **Opaque tokens + introspection.** The honest good side: revocation is
   instant - delete the token on the server and it is dead everywhere, at
   once; and a stolen token leaks nothing, since it is just a random
   string. Rejected because of what it costs on EVERY request: one extra
   network call from every service to identity-service. That makes
   identity-service the speed limit of the whole platform and a single
   point of failure - if it is down, nobody can serve anything. Caching the
   introspection answers would soften both, but a cached "yes" is exactly
   the staleness that instant revocation was supposed to buy; the advantage
   cancels itself.
2. **Self-contained JWTs** (chosen). Services verify and read tokens
   locally; identity-service is not on the hot path at all. The honest bad
   side: a signed token cannot be un-issued. Until its `exp` passes it
   keeps verifying - even if the user logged out or was banned the moment
   after it was issued.

## Decision

Access tokens are RS256-signed JWTs with the Step 6 claim set and a
10-minute life.

Refresh tokens (the long-lived ones, Step 3) STAY opaque and server-side -
deliberately, because they are exactly the tokens that must be revocable at
once, and their rotation + reuse detection already depends on the server
remembering them. Each shape where it fits.

## Consequences

- Bad, accepted, and named: **revocation latency**. A token issued to
  someone we then force-log-out keeps verifying for up to 10 minutes.
- Mitigation one: the short 10-minute life (Step 6) caps that window.
- Mitigation two: a **deny-list** for "stop NOW". Logout writes the
  token's id (`jti`) into it; token checking consults it before trusting
  any token. In-memory inside identity-service today (`POST /auth/logout`
  writes, the `JwtDecoder` reads); it moves to Redis in Phase 4 (Task 4.4)
  so every service shares one list.
- Good: no per-request call to identity-service - no added latency, no
  single point of failure; other services keep serving even while
  identity-service restarts, because verifying needs only the published
  public key.
- Good: the claims every service needs (`org_id` above all - the
  multi-tenancy key for Task 2.2) arrive inside the request, for free.
