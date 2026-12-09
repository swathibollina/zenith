package com.pavan.zenith.identity.config;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.LockedException;

// ============================================================================
// THE BACKOFF MATH (Task 2.1, Step 8).
//
// No HTTP and no sleeping: the guard takes its idea of "now" from a Clock,
// and this test hands it one that moves by hand. Wait 1 s after the first
// wrong password, 2 s after the second, 4 s after the third; being right is
// no help inside the window; a correct login resets everything.
// ============================================================================
class LoginAttemptGuardTest {

  private final SteppingClock clock = new SteppingClock();
  private final LoginAttemptGuard guard = new LoginAttemptGuard(clock);

  @Test
  void firstWrongPasswordLocksForOneSecond() {
    guard.recordFailure("demo");
    assertThatThrownBy(() -> guard.checkAllowed("demo")).isInstanceOf(LockedException.class);

    clock.advanceMillis(1100);
    assertThatCode(() -> guard.checkAllowed("demo")).doesNotThrowAnyException();
  }

  @Test
  void everyFurtherFailureDoublesTheWait() {
    guard.recordFailure("demo"); // failure #1: wait 1 s
    clock.advanceMillis(1100);

    guard.recordFailure("demo"); // failure #2: wait 2 s
    clock.advanceMillis(1900); // 1.9 s - not enough
    assertThatThrownBy(() -> guard.checkAllowed("demo")).isInstanceOf(LockedException.class);
    clock.advanceMillis(200); // 2.1 s - open again
    assertThatCode(() -> guard.checkAllowed("demo")).doesNotThrowAnyException();

    guard.recordFailure("demo"); // failure #3: wait 4 s
    clock.advanceMillis(3900); // 3.9 s - not enough
    assertThatThrownBy(() -> guard.checkAllowed("demo")).isInstanceOf(LockedException.class);
    clock.advanceMillis(200); // 4.1 s - open again
    assertThatCode(() -> guard.checkAllowed("demo")).doesNotThrowAnyException();
  }

  @Test
  void aCorrectLoginResetsTheCount() {
    guard.recordFailure("demo");
    guard.recordFailure("demo"); // two failures: a third would wait 4 s
    guard.reset("demo"); // ...but the user logged in correctly

    guard.recordFailure("demo"); // so this counts as failure #1 again
    clock.advanceMillis(1100); // 1 s window, not 4 s
    assertThatCode(() -> guard.checkAllowed("demo")).doesNotThrowAnyException();
  }

  @Test
  void unknownUsersAreNeverLocked() {
    assertThatCode(() -> guard.checkAllowed("nobody")).doesNotThrowAnyException();
  }

  // a clock the test moves by hand
  private static final class SteppingClock extends Clock {
    private Instant now = Instant.parse("2026-01-01T00:00:00Z");

    void advanceMillis(final long millis) {
      now = now.plusMillis(millis);
    }

    @Override
    public Instant instant() {
      return now;
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(final ZoneId zone) {
      return this;
    }
  }
}
