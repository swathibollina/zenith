package com.pavan.zenith.identity.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.jwk.RSAKey;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

// ============================================================================
// Proves the Step 4 and Step 5 promises at their core. No Spring here - the
// tests call the loaders directly.
//
// Each test makes its own key file first, with the same `keytool` command a
// developer runs (keytool ships inside every JDK), into a throwaway temp
// folder. Nothing touches the real keystore and nothing lands in git.
// ============================================================================
class JwtKeyConfigTest {

  @TempDir Path tempDir;

  @Test
  void sameKeyFileGivesTheSameKidEveryTime() throws Exception {
    final Path store = tempDir.resolve("test-keystore.p12");
    addKeyPair(store, "test-jwt");

    final RSAKey first = JwtKeyConfig.loadRsaKey(store.toString(), "test-password", "test-jwt");
    final RSAKey second = JwtKeyConfig.loadRsaKey(store.toString(), "test-password", "test-jwt");

    // The kid is a fingerprint of the key, not a random number: stable
    // across loads, restarts and machines. This is what lets tokens
    // survive a restart - and what rotation leans on.
    assertThat(first.getKeyID()).isNotBlank();
    assertThat(first.getKeyID()).isEqualTo(second.getKeyID());
    assertThat(first.isPrivate()).isTrue(); // the signing half really is in there
  }

  @Test
  void retiredKeyLoadsAsPublicOnlyAndCannotSign() throws Exception {
    // Rotation setup: one file, two key pairs - the new signer and the old
    // retired key.
    final Path store = tempDir.resolve("two-keys.p12");
    addKeyPair(store, "key-new");
    addKeyPair(store, "key-old");

    final RSAKey signer = JwtKeyConfig.loadRsaKey(store.toString(), "test-password", "key-new");
    final RSAKey retired =
        JwtKeyConfig.loadPublicOnly(store.toString(), "test-password", "key-old");

    // The signer holds its private half; the retired key does NOT - it can
    // verify old tokens but can never sign a new one. And the token encoder
    // only signs with a key that has a private half, so the first alias is
    // always the one that signs.
    assertThat(signer.isPrivate()).isTrue();
    assertThat(retired.isPrivate()).isFalse();
    assertThat(retired.getKeyID()).isNotEqualTo(signer.getKeyID());
  }

  // Runs keytool to add one key pair under the given name. Calling it twice
  // on the same file gives a keystore with two keys - the rotation shape.
  private static void addKeyPair(final Path store, final String alias) throws Exception {
    final String keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString();
    final Process process =
        new ProcessBuilder(
                keytool,
                "-genkeypair",
                "-alias",
                alias,
                "-keyalg",
                "RSA",
                "-keysize",
                "2048",
                "-storetype",
                "PKCS12",
                "-keystore",
                store.toString(),
                "-storepass",
                "test-password",
                "-dname",
                "CN=test",
                "-validity",
                "1")
            .redirectErrorStream(true)
            .start();
    assertThat(process.waitFor()).isZero();
  }
}
