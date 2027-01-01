package com.pavan.zenith.common.webhooks;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

// ============================================================================
// THE WEBHOOK-SIGNING CONTRACT, PINNED.
//
// Sender and receiver are modelled honestly as TWO objects: each has its
// own clock (real clocks are never perfectly in step) and its own copy of
// the shared secret. The clocks here are frozen test clocks, so "five
// minutes later" is a constructed fact, not a sleep.
//
// The promises:
//   * a fresh, untampered delivery verifies;
//   * one changed byte in the body is refused (the fingerprint breaks);
//   * a replayed old delivery is refused even though its signature is
//     PERFECT - it simply aged out of the window;
//   * freshening a captured delivery's timestamp is refused - the
//     timestamp is inside the signed text, so changing it breaks the
//     signature;
//   * a forger without the secret is refused, body and timestamp intact.
// ============================================================================
class WebhookSignatureTest {

  private static final String SECRET = "dev-webhook-secret"; // clearly fake, test-only
  private static final Instant SENDING_MOMENT = Instant.parse("2027-01-01T12:00:00Z");
  private static final Duration WINDOW = Duration.ofMinutes(5);

  private static final String BODY = "{\"event\":\"tickets.sold_out\",\"eventId\":\"abc123\"}";

  // the sender, frozen at noon
  private final WebhookSignature sender =
      new WebhookSignature(SECRET, Clock.fixed(SENDING_MOMENT, ZoneOffset.UTC), WINDOW);

  // a receiver whose clock shows the given moment
  private static WebhookSignature receiverAt(final Instant now) {
    return new WebhookSignature(SECRET, Clock.fixed(now, ZoneOffset.UTC), WINDOW);
  }

  @Test
  void aFreshUntamperedDeliveryVerifies() {
    final WebhookSignature.Headers headers = sender.sign(BODY);

    // the receiver's clock is 90 seconds ahead - normal network delay and
    // clock drift - and the delivery still checks out
    final WebhookSignature receiver = receiverAt(SENDING_MOMENT.plusSeconds(90));
    assertThat(receiver.accepts(headers.timestamp(), headers.signature(), BODY)).isTrue();
  }

  @Test
  void oneChangedByteInTheBodyIsRefused() {
    final WebhookSignature.Headers headers = sender.sign(BODY);
    final String tamperedBody = BODY.replace("abc123", "abc124"); // one character

    final WebhookSignature receiver = receiverAt(SENDING_MOMENT.plusSeconds(90));
    assertThat(receiver.accepts(headers.timestamp(), headers.signature(), tamperedBody)).isFalse();
  }

  @Test
  void aReplayedOldDeliveryIsRefusedDespiteItsPerfectSignature() {
    final WebhookSignature.Headers headers = sender.sign(BODY);

    // an attacker captured the delivery and resends it - six minutes
    // later, one minute past the window. Signature still perfect; the
    // timestamp alone kills it.
    final WebhookSignature receiver = receiverAt(SENDING_MOMENT.plus(Duration.ofMinutes(6)));
    assertThat(receiver.accepts(headers.timestamp(), headers.signature(), BODY)).isFalse();
  }

  @Test
  void fresheningACapturedDeliverysTimestampBreaksItsSignature() {
    final WebhookSignature.Headers headers = sender.sign(BODY);

    // the smarter replay: resend six minutes later but UPDATE the
    // timestamp header to look fresh. The receiver's window check passes
    // now - but the timestamp is part of the signed text, so the old
    // signature no longer matches.
    final Instant sixMinutesLater = SENDING_MOMENT.plus(Duration.ofMinutes(6));
    final String freshenedTimestamp = String.valueOf(sixMinutesLater.getEpochSecond());

    final WebhookSignature receiver = receiverAt(sixMinutesLater);
    assertThat(receiver.accepts(freshenedTimestamp, headers.signature(), BODY)).isFalse();
  }

  @Test
  void aForgerWithoutTheSecretIsRefused() {
    // the forger signs a perfectly plausible delivery - with the WRONG
    // secret, because the real one is the one thing they do not have
    final WebhookSignature forger =
        new WebhookSignature(
            "guessed-wrong-secret", Clock.fixed(SENDING_MOMENT, ZoneOffset.UTC), WINDOW);
    final WebhookSignature.Headers forged = forger.sign(BODY);

    final WebhookSignature receiver = receiverAt(SENDING_MOMENT.plusSeconds(30));
    assertThat(receiver.accepts(forged.timestamp(), forged.signature(), BODY)).isFalse();
  }

  @Test
  void garbageHeadersAreRefusedNotCrashedOn() {
    final WebhookSignature receiver = receiverAt(SENDING_MOMENT);
    // a public endpoint gets junk; the verifier answers false, never throws
    assertThat(receiver.accepts("not-a-number", "abcdef", BODY)).isFalse();
    final String now = String.valueOf(SENDING_MOMENT.getEpochSecond());
    assertThat(receiver.accepts(now, "not-even-hex!", BODY)).isFalse();
  }
}
