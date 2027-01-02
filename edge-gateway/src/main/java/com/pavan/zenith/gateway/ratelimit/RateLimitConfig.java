package com.pavan.zenith.gateway.ratelimit;

import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

// Two limiter instances, each with its own buckets:
//
//   * the everyday limiter for all traffic;
//   * a STRICTER one for order-writing - the endpoint that will one day
//     take money deserves a tighter allowance, and configuring it now
//     means the rule exists before the endpoint does.
//
// Both are built against the real clock here; unit tests build their own
// buckets with a hand-cranked clock instead of sleeping.
@Configuration
@EnableConfigurationProperties(RateLimitProperties.class)
public class RateLimitConfig {

  @Bean
  RateLimiter defaultRateLimiter(final RateLimitProperties properties) {
    return new InMemoryTokenBucket(
        properties.defaultCapacity(), properties.defaultRefillPerSecond(), Clock.systemUTC());
  }

  @Bean
  RateLimiter ordersRateLimiter(final RateLimitProperties properties) {
    return new InMemoryTokenBucket(
        properties.ordersCapacity(), properties.ordersRefillPerSecond(), Clock.systemUTC());
  }
}
