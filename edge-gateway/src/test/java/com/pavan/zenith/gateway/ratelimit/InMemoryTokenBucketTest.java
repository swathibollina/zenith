package com.pavan.zenith.gateway.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

// ============================================================================
// THE BUCKET'S ARITHMETIC, PINNED WITH A HAND-CRANKED CLOCK.
//
// No sleeping: the test owns a clock it can wind forward by hand, so
// "two seconds later" is a constructed fact. The promises:
//   * a new caller starts with a full bucket (the burst);
//   * an empty bucket refuses, and says how long to wait;
//   * waiting actually earns tokens back at the drip rate;
//   * the bucket never fills past its capacity, however long the idle;
//   * two callers have two independent buckets;
//   * and the heist: one last token, fifty simultaneous threads, EXACTLY
//     one admitted (see the big comment further down).
// ============================================================================
class InMemoryTokenBucketTest {

  // a clock the test winds by hand
  private final AtomicReference<Instant> now =
      new AtomicReference<>(Instant.parse("2027-01-02T12:00:00Z"));

  private final Clock handCranked =
      new Clock() {
        @Override
        public Instant instant() {
          return now.get();
        }

        @Override
        public ZoneId getZone() {
          return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(final ZoneId zone) {
          return this;
        }
      };

  @Test
  void aNewCallerStartsWithAFullBucketAndEmptyMeansRefused() {
    final InMemoryTokenBucket bucket = new InMemoryTokenBucket(3, 1.0, handCranked);

    assertThat(bucket.tryConsume("caller").allowed()).isTrue();
    assertThat(bucket.tryConsume("caller").allowed()).isTrue();
    assertThat(bucket.tryConsume("caller").allowed()).isTrue();

    final RateLimiter.Decision refused = bucket.tryConsume("caller");
    assertThat(refused.allowed()).isFalse();
    assertThat(refused.remaining()).isZero();
    assertThat(refused.retryAfterSeconds()).isEqualTo(1); // one token per second
  }

  @Test
  void waitingEarnsTokensBackAtTheDripRate() {
    final InMemoryTokenBucket bucket = new InMemoryTokenBucket(3, 1.0, handCranked);
    drain(bucket, "caller", 3);
    assertThat(bucket.tryConsume("caller").allowed()).isFalse();

    // two seconds pass: two tokens dripped in
    now.updateAndGet(instant -> instant.plusSeconds(2));
    assertThat(bucket.tryConsume("caller").allowed()).isTrue();
    assertThat(bucket.tryConsume("caller").allowed()).isTrue();
    assertThat(bucket.tryConsume("caller").allowed()).isFalse(); // both spent
  }

  @Test
  void theBucketNeverFillsPastItsCapacity() {
    final InMemoryTokenBucket bucket = new InMemoryTokenBucket(3, 1.0, handCranked);
    drain(bucket, "caller", 3);

    // an hour idle earns 3600 drips - but the bucket holds only 3
    now.updateAndGet(instant -> instant.plusSeconds(3600));
    drain(bucket, "caller", 3);
    assertThat(bucket.tryConsume("caller").allowed()).isFalse();
  }

  @Test
  void twoCallersHaveTwoIndependentBuckets() {
    final InMemoryTokenBucket bucket = new InMemoryTokenBucket(1, 0.0, handCranked);

    assertThat(bucket.tryConsume("caller-a").allowed()).isTrue();
    assertThat(bucket.tryConsume("caller-a").allowed()).isFalse(); // a is broke
    assertThat(bucket.tryConsume("caller-b").allowed()).isTrue(); // b is not
  }

  // ==========================================================================
  // THE ONE-TOKEN HEIST.
  //
  // A bucket holds exactly ONE token, no drip. Fifty threads wait behind a
  // start gun, then all ask for it at the same instant. The law: exactly
  // one gets in, forty-nine are refused. Not "about one" - EXACTLY one.
  //
  // This is the test that earns the synchronized block inside the bucket.
  // Check ("is a token there?") and spend ("take it") must be ONE
  // indivisible step. If they were two steps, two threads could both see
  // "one token left" in the gap and BOTH get in - the bucket would wave
  // through more requests than it has tokens, exactly under heavy load,
  // which is the one moment a rate limiter exists for.
  //
  // A race hides well: one round of fifty threads often gets lucky. So we
  // run the heist 200 times and demand a perfect record. (With the guard
  // removed, this test catches the over-admission within a few rounds.)
  // ==========================================================================
  @Test
  void fiftySimultaneousRequestsForOneLastTokenAdmitExactlyOne() throws Exception {
    final InMemoryTokenBucket bucket = new InMemoryTokenBucket(1, 0.0, handCranked);

    for (int round = 0; round < 200; round++) {
      final String key = "vault-" + round; // a fresh one-token bucket per round
      final CountDownLatch startGun = new CountDownLatch(1);
      final AtomicInteger admitted = new AtomicInteger();

      final List<Thread> crew = new ArrayList<>();
      for (int i = 0; i < 50; i++) {
        final Thread thief =
            new Thread(() -> {
              try {
                startGun.await(); // everyone waits...
              } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
              }
              if (bucket.tryConsume(key).allowed()) {
                admitted.incrementAndGet();
              }
            });
        thief.start();
        crew.add(thief);
      }

      startGun.countDown(); // ...and all charge at once
      for (final Thread thief : crew) {
        thief.join();
      }

      assertThat(admitted.get())
          .as("round %d: one token must admit exactly one thread", round)
          .isEqualTo(1);
    }
  }

  private static void drain(final InMemoryTokenBucket bucket, final String key, final int count) {
    for (int i = 0; i < count; i++) {
      assertThat(bucket.tryConsume(key).allowed()).isTrue();
    }
  }
}
