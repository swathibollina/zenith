package com.pavan.zenith.identity.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

// ============================================================================
// WHAT A STORED PASSWORD LOOKS LIKE (Task 2.1, Step 8).
//
// No Spring context needed - the encoder is just an object. These tests pin
// the three properties the whole step rests on: the stored value is an
// Argon2id hash (never the password itself), the hash still recognizes the
// right password, and the salt makes every hash unique.
// ============================================================================
class PasswordEncoderTest {

  private final PasswordEncoder encoder = new PasswordConfig().passwordEncoder();

  @Test
  void storedValueIsAnArgon2idHashNeverThePassword() {
    final String stored = encoder.encode("demo-dev-password");
    // the {argon2} prefix names the scheme; $argon2id$ is the hash itself
    assertThat(stored).startsWith("{argon2}$argon2id$");
    assertThat(stored).doesNotContain("demo-dev-password");
  }

  @Test
  void theHashStillRecognizesTheRightPassword() {
    final String stored = encoder.encode("demo-dev-password");
    assertThat(encoder.matches("demo-dev-password", stored)).isTrue();
    assertThat(encoder.matches("wrong-guess", stored)).isFalse();
  }

  @Test
  void saltMakesTheSamePasswordHashDifferentlyEveryTime() {
    final String first = encoder.encode("demo-dev-password");
    final String second = encoder.encode("demo-dev-password");
    // different random salt -> different stored value, yet both verify
    assertThat(first).isNotEqualTo(second);
    assertThat(encoder.matches("demo-dev-password", first)).isTrue();
    assertThat(encoder.matches("demo-dev-password", second)).isTrue();
  }
}
