package com.pavan.zenith.gateway.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;

// The rate-limit numbers, read from application.yml (and overridable per
// test, which is how the test suites use tiny deterministic buckets).
// Two buckets exist: the everyday one, and a deliberately stricter one for
// the endpoint that will someday take money.
@ConfigurationProperties(prefix = "zenith.gateway.rate-limit")
public record RateLimitProperties(
    long defaultCapacity,
    double defaultRefillPerSecond,
    long ordersCapacity,
    double ordersRefillPerSecond) {}
