package com.pavan.zenith.identity.config;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

// ============================================================================
// THE DENY-LIST (Task 2.1, Step 7) - the answer to "a signed token cannot
// be taken back".
//
// A signed access token works until its exp - that is the deal we accepted
// in ADR-0007. But "log out NOW" must still mean something. So: logging out
// writes the token's id in here (the jti claim - every token carries its
// own unique serial number), and the token checker refuses any token whose
// id is on the list. Such a token is still VALID (signature fine, not yet
// expired) - it is just no longer WELCOME.
//
// An entry only needs to live as long as its token: after exp the normal
// expiry check refuses the token anyway. So every write first sweeps out
// entries whose time has passed - the map can never hold more than "tokens
// revoked in the last 10 minutes".
//
// In-memory on purpose, which means: one instance only, empty again after a
// restart. Fine today. When every zenith service must share one list, it
// moves to Redis (Phase 4) - same two methods, different storage.
// ============================================================================
public class TokenDenyList {

  // token id -> when that token dies on its own anyway. ConcurrentHashMap
  // because many request threads read and write this at the same time.
  private final Map<String, Instant> denied = new ConcurrentHashMap<>();

  public void deny(final String tokenId, final Instant tokenExpiry) {
    sweepExpired();
    if (tokenId != null && tokenExpiry != null) {
      denied.put(tokenId, tokenExpiry);
    }
  }

  public boolean isDenied(final String tokenId) {
    return tokenId != null && denied.containsKey(tokenId);
  }

  private void sweepExpired() {
    final Instant now = Instant.now();
    denied.values().removeIf(expiry -> expiry.isBefore(now));
  }
}
