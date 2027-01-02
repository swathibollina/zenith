package com.pavan.zenith.gateway.ratelimit;

// ============================================================================
// THE RATE-LIMITER PORT: AN INTERFACE WE OWN.
//
// The gateway filter talks ONLY to this interface. It has no idea where the
// tokens live - in a map in this process today, in Redis (a shared memory
// store) when the gateway grows to several copies later. Swapping that
// implementation will not touch a single caller. This is the same
// port-and-adapter move the catalog made for its database: depend on an
// interface you own, hide the machinery behind it.
//
// One method: "may the caller with this key have one request?" The key
// names whose bucket to charge - "api-key:abc123" for a known partner,
// "ip:203.0.113.7" for an anonymous caller - so one caller starving their
// own bucket never hurts anyone else's.
//
// The answer carries the numbers a polite refusal needs (the allowance,
// what is left, how long to wait), so the filter can set proper headers
// without ever peeking inside a bucket.
// ============================================================================
public interface RateLimiter {

  Decision tryConsume(String key);

  // allowed        - may this request pass?
  // limit          - the caller's full allowance (bucket capacity)
  // remaining      - tokens left after this decision
  // retryAfterSeconds - on refusal: how long until a token exists again
  record Decision(boolean allowed, long limit, long remaining, long retryAfterSeconds) {}
}
