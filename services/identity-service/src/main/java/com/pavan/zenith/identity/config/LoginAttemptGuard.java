package com.pavan.zenith.identity.config;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.security.authentication.LockedException;

// ============================================================================
// THE BRUTE-FORCE BRAKE (Task 2.1, Step 8).
//
// Argon2id (PasswordConfig) protects a STOLEN DATABASE. This class protects
// the LOGIN PAGE itself: a robot typing guesses into the form as fast as it
// can. The brake: after every wrong password the account must WAIT before
// the next attempt is even looked at - and the wait DOUBLES each time.
//
//   wrong #1 -> wait 1 s        wrong #5  -> wait 16 s
//   wrong #2 -> wait 2 s        wrong #10 -> wait ~8.5 min
//   wrong #3 -> wait 4 s        (capped at 10 minutes)
//
// A human who fat-fingers twice waits two seconds - barely noticeable. A
// robot's million guesses now cost weeks instead of minutes.
//
// During the wait EVERYTHING is refused, even the correct password: the
// check runs BEFORE the password is looked at, so the answer is "too
// soon", not "wrong". Attempts made during the wait do NOT extend it -
// otherwise anyone could lock you out of your own account forever just by
// hammering your username. A successful login resets the count to zero.
//
// In-memory: one instance, empty after a restart - the same honest
// limitation as everything else here until Step 9. The Clock is handed in
// so tests can move time by hand instead of sleeping.
// ============================================================================
public class LoginAttemptGuard {

  private static final Duration MAX_WAIT = Duration.ofMinutes(10);
  private static final Duration FORGET_AFTER = Duration.ofHours(1);

  private final Clock clock;

  // username -> how many wrong passwords in a row, and until when the
  // account must wait. ConcurrentHashMap: many login threads at once.
  private final Map<String, Attempt> attempts = new ConcurrentHashMap<>();

  public LoginAttemptGuard(final Clock clock) {
    this.clock = clock;
  }

  // Called BEFORE the password is checked. Inside the wait window the
  // login is refused outright - being right is no help when you are too
  // soon.
  public void checkAllowed(final String username) {
    final Attempt attempt = attempts.get(username);
    if (attempt == null) {
      return;
    }
    final Instant now = clock.instant();
    if (now.isBefore(attempt.lockedUntil())) {
      final long seconds = Duration.between(now, attempt.lockedUntil()).toSeconds() + 1;
      throw new LockedException("too many failed logins - try again in about " + seconds + " s");
    }
  }

  // Called after a WRONG password (only that - "too soon" refusals never
  // reach the password check, so they cannot land here). Each consecutive
  // failure doubles the wait: 1 s, 2 s, 4 s ... capped at 10 minutes.
  public void recordFailure(final String username) {
    if (username == null || username.isBlank()) {
      return;
    }
    forgetStale();
    final Instant now = clock.instant();
    attempts.merge(
        username,
        new Attempt(1, now.plusSeconds(1), now),
        (previous, ignored) -> {
          final int failures = previous.failures() + 1;
          final long wait = Math.min(MAX_WAIT.toSeconds(), 1L << Math.min(failures - 1, 30));
          return new Attempt(failures, now.plusSeconds(wait), now);
        });
  }

  // A correct login wipes the slate clean.
  public void reset(final String username) {
    attempts.remove(username);
  }

  // Entries nobody has touched for an hour are stale noise - drop them so
  // the map cannot grow forever.
  private void forgetStale() {
    final Instant cutoff = clock.instant().minus(FORGET_AFTER);
    attempts.values().removeIf(attempt -> attempt.lastFailureAt().isBefore(cutoff));
  }

  private record Attempt(int failures, Instant lockedUntil, Instant lastFailureAt) {}
}
