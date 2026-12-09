package com.pavan.zenith.identity.config;

import java.util.HashMap;
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.NoOpPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

// ============================================================================
// HOW PASSWORDS ARE STORED (Task 2.1, Step 8).
//
// Rule one of passwords: NEVER store the password itself. Store only a HASH
// of it - a fingerprint computed from it. Checking a login = hash what the
// user just typed, compare fingerprints. If the database is ever stolen,
// the thief holds fingerprints, not passwords - and a good hash cannot be
// run backwards.
//
// But thieves do not run hashes backwards - they GUESS: hash billions of
// candidate passwords and compare. Two defenses, both built into Argon2id:
//
//   SLOW on purpose - one hash costs tens of milliseconds and a chunk of
//       memory. A user logging in never notices; a thief trying billions
//       of guesses needs years and a warehouse of RAM. (Fast hashes like
//       SHA-256 are WRONG for passwords for exactly this reason.)
//   SALTED - a fresh random value is mixed into every hash, so the same
//       password gives a different stored value every time. Precomputed
//       guess tables become useless, and two users who happen to share a
//       password do not expose each other.
//
// The bean below is a DELEGATING encoder: every stored value names its
// scheme in a prefix, e.g. "{argon2}$argon2id$...". New hashes are always
// argon2. Values marked {noop} (plain text) can still be READ - the three
// OAuth2 clients' local-dev secrets still use that until clients move into
// the database (a later task). The prefix is what lets a real system change
// schemes gradually without locking everyone out.
//
// The method is public so tests (and one-off tooling) can build the exact
// same encoder directly instead of inventing their own settings.
// ============================================================================
@Configuration
public class PasswordConfig {

  @Bean
  @SuppressWarnings("deprecation") // NoOpPasswordEncoder: see the comment on it below
  public PasswordEncoder passwordEncoder() {
    final Map<String, PasswordEncoder> readable = new HashMap<>();
    // Spring's recommended Argon2id settings: 16-byte random salt, 16 MB of
    // memory, 2 passes. Tens of milliseconds per hash - the deliberate cost.
    readable.put("argon2", Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8());
    // Deprecated on purpose - Spring wants plain text to feel wrong. It only
    // stays readable for the local-dev client secrets; it leaves when the
    // clients move into the database.
    readable.put("noop", NoOpPasswordEncoder.getInstance());
    return new DelegatingPasswordEncoder("argon2", readable);
  }
}
