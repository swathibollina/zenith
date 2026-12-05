package com.pavan.zenith.common.ids;

import java.security.SecureRandom;
import java.util.Random;
import java.util.UUID;

// Mints UUIDv7 identifiers: the first 48 bits are the birth time in
// milliseconds, the rest is random noise (minus the 6 fixed bits every UUID
// spends declaring its version and variant). Why time-first matters:
// Postgres keeps primary keys in a B-tree - a sorted structure of fixed-size
// pages - so ids born close in time land on the same few pages instead of
// all over the tree. UUID.randomUUID() is v4 (pure noise) and is exactly
// what database keys should avoid; v4 stays fine for values nobody sorts or
// indexes, like trace ids.
public final class UuidV7 {

  private static final SecureRandom RANDOM = new SecureRandom();

  private UuidV7() {}

  public static UUID newId() {
    return newId(System.currentTimeMillis(), RANDOM);
  }

  // Visible for tests: the same recipe, but the caller chooses the moment
  // and the randomness, so a test can pin both and assert exact bits.
  static UUID newId(final long unixMillis, final Random random) {
    // High 64 bits: [48 bits of time][0111 = version 7][12 random bits].
    final long high =
        ((unixMillis & 0xFFFF_FFFF_FFFFL) << 16) | 0x7000L | (random.nextLong() & 0x0FFFL);
    // Low 64 bits: [10 = the standard variant][62 random bits]. The 0x8000...
    // mask sets those two variant bits; as a signed Java literal it is a
    // negative number, which looks alarming and is completely fine.
    final long low = 0x8000_0000_0000_0000L | (random.nextLong() & 0x3FFF_FFFF_FFFF_FFFFL);
    return new UUID(high, low);
  }

  // Reads the birth moment back out of a v7 id (the tests' truth-check).
  static long millisOf(final UUID id) {
    return id.getMostSignificantBits() >>> 16;
  }
}
