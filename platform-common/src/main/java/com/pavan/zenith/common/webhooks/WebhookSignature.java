package com.pavan.zenith.common.webhooks;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

// ============================================================================
// PROOF THAT A WEBHOOK REALLY CAME FROM US - AND RECENTLY.
//
// A webhook is an HTTP call WE make to a customer's server when something
// happens ("your event sold out"). The customer's problem: their webhook
// URL is reachable by the whole internet - anyone can POST a convincing
// fake to it. They need proof of two things about every delivery:
//
//   1. it really came from us (nobody else could have produced it), and
//   2. it is fresh (it is not an old, genuine delivery captured once and
//      resent over and over - a REPLAY).
//
// Both come from one small trick: a shared secret (agreed with that one
// customer when they set up webhooks) and a keyed fingerprint called HMAC.
//
// HMAC = hash-based message authentication code: a fingerprint computed
// from the message AND a secret together. A plain hash (no key) proves
// nothing here - any forger can hash their own fake message. An HMAC can
// only be produced by someone holding the secret. We compute
//
//     signature = HMAC-SHA256(secret, timestamp + "." + body)
//
// and send two extra headers with the delivery:
//
//     X-Timestamp: 1767263400            (when we sent it, epoch seconds)
//     X-Signature: 7f9c2ba4e88f82...     (the fingerprint, hex)
//
// The receiver recomputes the same fingerprint with their copy of the
// secret and compares. Tamper with one byte of the body - or with the
// timestamp - and the fingerprints no longer match, because BOTH are
// inside the signed text. That is exactly why the timestamp is signed
// rather than just sent: an attacker replaying an old capture cannot
// freshen its timestamp without breaking the signature.
//
// The replay window: the receiver refuses any delivery whose timestamp is
// more than a few minutes away from its own clock, even with a perfect
// signature. A captured genuine request therefore dies of old age in
// minutes. The window is a tolerance, not an exact match, because the
// sender's clock and receiver's clock are never perfectly in step.
//
// One object serves both sides (they share the algorithm and the secret):
// we SIGN outbound deliveries today; the receiving side of this exact
// pattern - verifying - is what our own payment-webhook inbox will do to
// deliveries from the payment provider later.
// ============================================================================
public final class WebhookSignature {

  public static final String SIGNATURE_HEADER = "X-Signature";
  public static final String TIMESTAMP_HEADER = "X-Timestamp";

  private final byte[] secret;
  private final Clock clock;
  private final Duration replayWindow;

  public WebhookSignature(
      final String sharedSecret, final Clock clock, final Duration replayWindow) {
    this.secret = sharedSecret.getBytes(StandardCharsets.UTF_8);
    this.clock = clock;
    this.replayWindow = replayWindow;
  }

  // The two header values for one outbound delivery.
  public record Headers(String timestamp, String signature) {}

  // Sign a delivery: stamp the current moment, fingerprint it together
  // with the body. The caller puts these into the HTTP headers above.
  public Headers sign(final String rawBody) {
    final String timestamp = String.valueOf(clock.instant().getEpochSecond());
    return new Headers(timestamp, hmacHex(timestamp + "." + rawBody));
  }

  // The receiving side: does this delivery check out? True only when the
  // timestamp is within the replay window of OUR clock (in either
  // direction - clocks drift both ways) AND the signature matches a
  // fingerprint we compute ourselves. Every failure is a plain false: a
  // forger learns nothing about WHICH check refused them.
  public boolean accepts(final String timestamp, final String signature, final String rawBody) {
    final Instant sentAt;
    try {
      sentAt = Instant.ofEpochSecond(Long.parseLong(timestamp));
    } catch (final NumberFormatException garbage) {
      return false; // not even a timestamp
    }
    final Duration age = Duration.between(sentAt, clock.instant()).abs();
    if (age.compareTo(replayWindow) > 0) {
      return false; // too old (a replay) or too far in the future
    }
    final byte[] presented;
    try {
      presented = HexFormat.of().parseHex(signature);
    } catch (final IllegalArgumentException garbage) {
      return false; // not even hex
    }
    // constant-time comparison: a normal equals() stops at the first
    // differing byte, and that timing difference can be measured remotely
    // and used to forge a signature byte by byte
    return MessageDigest.isEqual(presented, hmac(timestamp + "." + rawBody));
  }

  private String hmacHex(final String text) {
    return HexFormat.of().formatHex(hmac(text));
  }

  private byte[] hmac(final String text) {
    try {
      final Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret, "HmacSHA256"));
      return mac.doFinal(text.getBytes(StandardCharsets.UTF_8));
    } catch (final NoSuchAlgorithmException | InvalidKeyException impossible) {
      // every Java platform is required to ship HmacSHA256, and the key
      // spec above is always valid
      throw new IllegalStateException("HmacSHA256 unavailable in the JVM", impossible);
    }
  }
}
