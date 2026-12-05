package com.pavan.zenith.common.ids;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import java.util.TreeSet;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class UuidV7Test {

  @Test
  void carriesVersion7AndTheStandardVariant() {
    UUID id = UuidV7.newId();
    assertEquals(7, id.version());
    assertEquals(2, id.variant()); // 2 = the standard "10" bit pattern
  }

  @Test
  void embedsTheBirthMomentInTheLeadingBits() {
    long moment = 1_765_000_000_000L; // a pinned millisecond
    UUID id = UuidV7.newId(moment, new Random(42));
    assertEquals(moment, UuidV7.millisOf(id));
  }

  @Test
  void laterMomentsMakeLargerIds() {
    Random random = new Random(42);
    UUID earlier = UuidV7.newId(1_765_000_000_000L, random);
    UUID later = UuidV7.newId(1_765_000_000_001L, random);
    assertTrue(
        earlier.toString().compareTo(later.toString()) < 0,
        "one millisecond apart must already sort in birth order");
  }

  @Test
  void aBurstInTheSameMillisecondStaysUniqueAndKeepsItsTimePrefix() {
    Random random = new Random(42);
    TreeSet<String> seen = new TreeSet<>();
    for (int i = 0; i < 1000; i++) {
      UUID id = UuidV7.newId(1_765_000_000_000L, random);
      assertEquals(1_765_000_000_000L, UuidV7.millisOf(id));
      assertTrue(seen.add(id.toString()), "no duplicates expected");
    }
  }
}
