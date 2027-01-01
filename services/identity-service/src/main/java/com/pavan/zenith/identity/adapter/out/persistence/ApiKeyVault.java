package com.pavan.zenith.identity.adapter.out.persistence;

import com.pavan.zenith.common.ids.UuidV7;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

// ============================================================================
// THE PARTNER-KEY DESK: ISSUES AND VERIFIES LONG-LIVED API KEYS.
//
// People log in and carry short-lived tokens. Partner SYSTEMS calling our
// API non-stop get something simpler instead: one long random key, e.g.
//
//     zk_9hTn3VxW4pQ...          (43 random characters after the tag)
//
// shown to the partner EXACTLY ONCE, at creation. After that moment the
// key exists in only two places: the partner's configuration, and this
// table AS A HASH. A database leak hands a thief fingerprints, not keys.
//
// WHY THE HASH HERE IS FAST (SHA-256) WHEN PASSWORD HASHES MUST BE SLOW:
// a password is short and human-chosen - a thief with the hash can guess
// billions of candidates, so the password hash is made deliberately slow
// (Argon2id) to price the guessing out. An API key is 256 random bits -
// there is nothing to guess; the fastest computer on earth cannot try
// even a visible fraction of 2^256 values. And the key is checked on
// EVERY request, so a deliberately-slow hash would only punish us.
//
// WHY A PREFIX: a hash cannot be searched. "Which row matches this key?"
// is unanswerable against a column of hashes (each was salted... or even
// unsalted, you would still hash-and-scan the whole table). So the first
// few characters of the key are ALSO stored in the clear, indexed: look up
// candidate rows by prefix, then compare the full hash. The prefix alone
// opens nothing.
//
// The comparison uses MessageDigest.isEqual, which takes the same time
// whether the first byte differs or the last - a normal equals() returns
// early at the first difference, and that tiny timing difference can be
// measured remotely and used to reconstruct a secret byte by byte.
// ============================================================================
public class ApiKeyVault {

  // every key starts with this tag - instantly recognizable in logs and
  // in leaked files (secret scanners key on exactly such tags)
  private static final String KEY_TAG = "zk_";

  // how much of the key is stored in the clear for the indexed lookup:
  // the tag plus eight random characters (~48 bits - plenty to make
  // prefix collisions astronomically rare, far too little to open anything)
  private static final int PREFIX_LENGTH = KEY_TAG.length() + 8;

  private static final SecureRandom RANDOM = new SecureRandom();

  private final JdbcTemplate jdbc;
  private final Clock clock;

  public ApiKeyVault(final JdbcTemplate jdbc, final Clock clock) {
    this.jdbc = jdbc;
    this.clock = clock;
  }

  // What creation hands back: the ONLY moment the real key ever exists
  // outside the partner's hands. It is not stored, and cannot be shown
  // again - "lost the key" means "issue a new one".
  public record IssuedKey(UUID id, String key) {}

  // What successful verification hands back: who the caller is (their
  // organization) and what the key may do.
  public record VerifiedKey(UUID organizationId, List<String> scopes) {
    public boolean may(final String scope) {
      return scopes.contains(scope);
    }
  }

  // Create a key for an organization. 32 bytes from SecureRandom (the
  // operating system's cryptographic randomness - never java.util.Random,
  // whose output is predictable), written out in URL-safe base64.
  public IssuedKey issue(
      final UUID organizationId,
      final String name,
      final List<String> scopes,
      final Instant expiresAt) {
    final byte[] secret = new byte[32];
    RANDOM.nextBytes(secret);
    final String key = KEY_TAG + Base64.getUrlEncoder().withoutPadding().encodeToString(secret);

    final UUID id = UuidV7.newId();
    jdbc.update(
        "insert into identity.api_keys "
            + "(id, organization_id, name, key_hash, key_prefix, scopes, expires_at) "
            + "values (?, ?, ?, ?, ?, ?, ?)",
        id,
        organizationId,
        name,
        sha256Hex(key),
        key.substring(0, PREFIX_LENGTH),
        String.join(" ", scopes),
        Timestamp.from(expiresAt));
    return new IssuedKey(id, key);
  }

  // Verify an incoming key: one indexed lookup by prefix, then a
  // constant-time hash comparison, then the liveness checks. Every way to
  // fail gives the same silent empty - a caller with a bad key learns
  // nothing about WHY it was bad.
  public Optional<VerifiedKey> verify(final String presentedKey) {
    if (presentedKey == null || presentedKey.length() <= PREFIX_LENGTH) {
      return Optional.empty();
    }
    final byte[] presentedHash = sha256(presentedKey);

    final List<Candidate> candidates =
        jdbc.query(
            "select id, organization_id, key_hash, scopes, expires_at, revoked_at "
                + "from identity.api_keys where key_prefix = ?",
            (row, rowNumber) ->
                new Candidate(
                    row.getObject("id", UUID.class),
                    row.getObject("organization_id", UUID.class),
                    row.getString("key_hash"),
                    row.getString("scopes"),
                    row.getTimestamp("expires_at").toInstant(),
                    row.getTimestamp("revoked_at")),
            presentedKey.substring(0, PREFIX_LENGTH));

    for (final Candidate candidate : candidates) {
      // constant-time comparison - see the class comment for why
      if (!MessageDigest.isEqual(HexFormat.of().parseHex(candidate.keyHash()), presentedHash)) {
        continue; // prefix matched, full key did not - not this row
      }
      if (candidate.revokedAt() != null) {
        return Optional.empty(); // the key was real once; it is dead now
      }
      if (!clock.instant().isBefore(candidate.expiresAt())) {
        return Optional.empty(); // the key was real once; it has aged out
      }
      // the footprint: unused keys can be found and retired later
      jdbc.update(
          "update identity.api_keys set last_used_at = ? where id = ?",
          Timestamp.from(clock.instant()),
          candidate.id());
      return Optional.of(
          new VerifiedKey(candidate.organizationId(), List.of(candidate.scopes().split(" "))));
    }
    return Optional.empty();
  }

  // one database row that MIGHT be the presented key (same prefix)
  private record Candidate(
      UUID id,
      UUID organizationId,
      String keyHash,
      String scopes,
      Instant expiresAt,
      Timestamp revokedAt) {}

  private static String sha256Hex(final String value) {
    return HexFormat.of().formatHex(sha256(value));
  }

  private static byte[] sha256(final String value) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
    } catch (final NoSuchAlgorithmException impossible) {
      // every Java platform is required to ship SHA-256
      throw new IllegalStateException("SHA-256 missing from the JVM", impossible);
    }
  }
}
