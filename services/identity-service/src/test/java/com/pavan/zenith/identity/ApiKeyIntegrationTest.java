package com.pavan.zenith.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.pavan.zenith.identity.adapter.out.persistence.ApiKeyVault;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

// ============================================================================
// THE API-KEY CONTRACT, PINNED AGAINST A REAL DATABASE.
//
// Four promises, one test each:
//   * a freshly issued key verifies - and leaves a last-used footprint;
//   * a TAMPERED key (right prefix, wrong tail) is refused by the hash;
//   * an expired key and a revoked key are refused even though the hash
//     is perfect - dead keys stay dead;
//   * the table itself contains nothing a thief could authenticate with:
//     not the key, and no column value that verifies.
//
// The base class wipes every table before each test and seeds the demo
// organization these keys are issued under.
// ============================================================================
@SpringBootTest
class ApiKeyIntegrationTest extends IdentityIntegrationTestBase {

  private static final UUID DEMO_ORG = UUID.fromString("11111111-1111-1111-1111-111111111111");

  @Autowired private ApiKeyVault vault;

  @Test
  void aFreshKeyVerifiesAndLeavesAFootprint() {
    final ApiKeyVault.IssuedKey issued =
        vault.issue(
            DEMO_ORG,
            "partner-feed",
            List.of("events:read"),
            Instant.now().plus(Duration.ofDays(30)));

    final ApiKeyVault.VerifiedKey verified = vault.verify(issued.key()).orElseThrow();

    // the key answers WHO (which organization) and WHAT (which scopes)
    assertThat(verified.organizationId()).isEqualTo(DEMO_ORG);
    assertThat(verified.may("events:read")).isTrue();
    assertThat(verified.may("orders:write")).isFalse(); // not granted

    // and the successful use left its footprint in the table
    final Object lastUsed =
        jdbc.queryForObject(
            "select last_used_at from identity.api_keys where id = ?", Object.class, issued.id());
    assertThat(lastUsed).isNotNull();
  }

  @Test
  void aTamperedKeyIsRefusedByTheHash() {
    final ApiKeyVault.IssuedKey issued =
        vault.issue(
            DEMO_ORG,
            "partner-feed",
            List.of("events:read"),
            Instant.now().plus(Duration.ofDays(30)));

    // same prefix - the indexed lookup WILL find the row. Only the last
    // character differs, so the hash comparison is the only thing left
    // standing between the forger and a yes.
    final String key = issued.key();
    final char last = key.charAt(key.length() - 1);
    final String tampered = key.substring(0, key.length() - 1) + (last == 'x' ? 'y' : 'x');

    assertThat(vault.verify(tampered)).isEmpty();
  }

  @Test
  void anExpiredKeyIsRefusedEvenWithAPerfectHash() {
    final ApiKeyVault.IssuedKey issued =
        vault.issue(
            DEMO_ORG,
            "forgotten-integration",
            List.of("events:read"),
            Instant.now().minus(Duration.ofMinutes(1))); // born already expired

    assertThat(vault.verify(issued.key())).isEmpty();
  }

  @Test
  void aRevokedKeyIsRefusedEvenWithAPerfectHash() {
    final ApiKeyVault.IssuedKey issued =
        vault.issue(
            DEMO_ORG,
            "leaked-key",
            List.of("events:read"),
            Instant.now().plus(Duration.ofDays(30)));
    jdbc.update("update identity.api_keys set revoked_at = now() where id = ?", issued.id());

    assertThat(vault.verify(issued.key())).isEmpty();
  }

  @Test
  void theTableHoldsNothingAThiefCanAuthenticateWith() {
    final ApiKeyVault.IssuedKey issued =
        vault.issue(
            DEMO_ORG,
            "partner-feed",
            List.of("events:read"),
            Instant.now().plus(Duration.ofDays(30)));

    final Map<String, Object> row =
        jdbc.queryForMap(
            "select key_hash, key_prefix from identity.api_keys where id = ?", issued.id());
    final String storedHash = (String) row.get("key_hash");
    final String storedPrefix = (String) row.get("key_prefix");

    // the real key is nowhere in the row: the hash is not the key, and the
    // secret part of the key (everything after the prefix) appears in no
    // stored value
    final String secretTail = issued.key().substring(storedPrefix.length());
    assertThat(storedHash).isNotEqualTo(issued.key()).doesNotContain(secretTail);
    assertThat(issued.key()).startsWith(storedPrefix); // the prefix IS the start...

    // ...and presenting what the thief actually has opens nothing
    assertThat(vault.verify(storedHash)).isEmpty();
    assertThat(vault.verify(storedPrefix)).isEmpty();
  }
}
