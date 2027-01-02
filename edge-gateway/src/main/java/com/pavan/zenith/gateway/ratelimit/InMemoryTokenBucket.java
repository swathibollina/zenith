package com.pavan.zenith.gateway.ratelimit;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

// ============================================================================
// THE TOKEN BUCKET, IN MEMORY.
//
// One bucket per caller key. Three rules, the whole algorithm:
//
//   1. tokens DRIP in at a steady rate (refillPerSecond), but the bucket
//      never holds more than its capacity - overflow spills away;
//   2. each request SPENDS one token;
//   3. empty bucket -> refused.
//
// capacity  = the burst a caller is forgiven (save up while idle);
// refill    = the sustained rate they may keep up forever.
//
// The refill is computed lazily: nobody tops up buckets in the background.
// The bucket sleeps between requests and only does math when one knocks.
// To make that work it remembers two things: the tokens it had at the last
// knock, and WHEN that last knock was. Mathematically identical to a
// steady drip, and free.
//
// At every knock, three steps, always in this order:
//   1. TOP UP:  seconds since last knock x refill rate = tokens earned,
//               added on, but never above capacity. Fractions count:
//               0.4 s at 1 token/s earns 0.4 of a token.
//   2. CHECK:   is at least 1 WHOLE token there? (0.6 is not enough)
//   3. SPEND or REFUSE: yes -> take 1 and let the request in;
//               no -> refuse, and spend NOTHING (the fraction is kept).
//
// A worked timeline (capacity 3, refill 1 per second):
//
//   time         gap     earned          before check  enough?   after
//   12:00:00.0   (first knock: born full)  3.0         spend 1   2.0
//   12:00:00.2   0.2s    0.2               2.2         spend 1   1.2
//   12:00:00.4   0.2s    0.2               1.4         spend 1   0.4
//   12:00:00.6   0.2s    0.2               0.6         REFUSED   0.6 kept
//   12:00:02.6   2.0s    2.0               2.6         spend 1   1.6
//   12:01:00.0   57.4s   capped at 3       3.0 (not 59!) spend 1 2.0
//
// The last row is the whole point of capacity: a long idle earns at most
// one bucketful - a small saved-up burst, never a giant one.
//
// Retry-After, from the refused row: the bucket held 0.6, so 0.4 of a
// token is missing; at 1 token/s that takes 0.4 s; headers carry whole
// seconds, so round UP -> "Retry-After: 1". Never round down: "wait 0
// seconds" invites an instant retry that fails again.
//
// THE SYNCHRONIZED BLOCK IS LOAD-BEARING. Checking "is a token there?" and
// spending it must be ONE indivisible step - two simultaneous requests must
// never both see "one token left" and both get in. Why that guard is
// life-or-death (and the many-threads test that proves it) is the next
// piece's whole story. The lock is per bucket, so different callers never
// wait on each other.
//
// In-memory honestly means: one gateway process, one set of buckets. Counts
// reset on restart, and a second gateway copy would keep its own private
// buckets (silently doubling every limit) - that is exactly why the
// interface exists, and why a shared store replaces this class later.
// ============================================================================
public final class InMemoryTokenBucket implements RateLimiter {

  private static final class Bucket {
    private double tokens;
    private Instant lastLook;
  }

  private final ConcurrentHashMap<String, Bucket> buckets = new ConcurrentHashMap<>();
  private final long capacity;
  private final double refillPerSecond;
  private final Clock clock;

  public InMemoryTokenBucket(final long capacity, final double refillPerSecond, final Clock clock) {
    this.capacity = capacity;
    this.refillPerSecond = refillPerSecond;
    this.clock = clock;
  }

  @Override
  public Decision tryConsume(final String key) {
    // first visit: a full bucket - a new caller starts with their burst
    final Bucket bucket =
        buckets.computeIfAbsent(
            key,
            ignored -> {
              final Bucket fresh = new Bucket();
              fresh.tokens = capacity;
              fresh.lastLook = clock.instant();
              return fresh;
            });

    // check-and-spend as ONE indivisible step (see the class comment)
    synchronized (bucket) {
      // step 1: TOP UP - credit what the passing time earned
      creditTokensEarnedSinceLastLook(bucket);
      // step 2: CHECK - a full 1.0 is needed; a fraction like 0.6 is not enough
      if (bucket.tokens >= 1.0) {
        // step 3a: SPEND - take one token, let the request in.
        // (long) drops the fraction for the remaining-count header: with
        // 1.6 left the caller is promised 1, what they can actually spend.
        bucket.tokens -= 1.0;
        return new Decision(true, capacity, (long) bucket.tokens, 0);
      }
      // step 3b: REFUSE - and spend nothing; the fraction stays and keeps
      // growing, so the caller's wait is never wasted
      return new Decision(false, capacity, 0, secondsUntilNextToken(bucket));
    }
  }

  // The lazy drip: tokens earned = seconds elapsed x refill rate, added on
  // but capped at the bucket's capacity (overflow spills away). Example:
  // 0.2 s at 1 token/s earns 0.2; after a 57-second idle the math says
  // 57 earned, but the bucket still tops out at its capacity.
  private void creditTokensEarnedSinceLastLook(final Bucket bucket) {
    final Instant now = clock.instant();
    final double secondsElapsed = Duration.between(bucket.lastLook, now).toMillis() / 1000.0;
    if (secondsElapsed > 0) {
      bucket.tokens = Math.min(capacity, bucket.tokens + secondsElapsed * refillPerSecond);
      bucket.lastLook = now;
    }
  }

  // How long must a refused caller wait for one token to drip in?
  // missing part of a token / refill rate = seconds to wait, rounded UP to
  // whole seconds. Example: 0.6 held -> 0.4 missing -> 0.4 s -> rounds to 1.
  private long secondsUntilNextToken(final Bucket bucket) {
    if (refillPerSecond <= 0) {
      return 1; // no drip configured (test setups): suggest a short wait
    }
    final double missing = 1.0 - bucket.tokens;
    return (long) Math.ceil(missing / refillPerSecond);
  }
}
