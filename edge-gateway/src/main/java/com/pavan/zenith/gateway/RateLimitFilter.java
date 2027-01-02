package com.pavan.zenith.gateway;

import com.pavan.zenith.gateway.ratelimit.RateLimiter;
import java.net.InetSocketAddress;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

// ============================================================================
// THE DOORMAN WITH THE BUCKETS.
//
// Runs on every request, right after the tracking-number filter. It works
// out WHOSE bucket to charge, asks the limiter for one token, and either
// lets the request through or refuses it politely.
//
// Whose bucket (the key):
//   * a caller presenting an X-API-Key header is charged by that key -
//     each partner has their own bucket;
//   * everyone else is charged by network address (ip:...) - anonymous
//     callers share only if they share an address.
//
// Which bucket:
//   * order-WRITING (POST toward /api/v1/orders) uses the stricter
//     limiter - the money path gets a tighter allowance;
//   * everything else uses the everyday limiter.
//
// The filter only ever speaks to the RateLimiter INTERFACE - it neither
// knows nor cares that the tokens currently live in a map in this process.
//
// The polite refusal: 429 plus headers that tell a well-behaved client
// exactly what to do -
//   Retry-After            wait this many seconds, then a token exists
//   X-RateLimit-Limit      your full allowance
//   X-RateLimit-Remaining  what is left right now (0, when refused)
//   X-RateLimit-Reset      the clock second a token exists again
// Without Retry-After, clients retry instantly and make the overload worse.
// ============================================================================
@Component
public class RateLimitFilter implements GlobalFilter, Ordered {

  private final RateLimiter everydayLimiter;
  private final RateLimiter ordersLimiter;

  public RateLimitFilter(
      @Qualifier("defaultRateLimiter") final RateLimiter everydayLimiter,
      @Qualifier("ordersRateLimiter") final RateLimiter ordersLimiter) {
    this.everydayLimiter = everydayLimiter;
    this.ordersLimiter = ordersLimiter;
  }

  @Override
  public Mono<Void> filter(final ServerWebExchange exchange, final GatewayFilterChain chain) {
    final RateLimiter limiter = isOrderWriting(exchange) ? ordersLimiter : everydayLimiter;
    final RateLimiter.Decision decision = limiter.tryConsume(callerKey(exchange));

    // the allowance headers ride on every response, allowed or not, so a
    // well-behaved client can pace itself BEFORE hitting the wall
    final HttpHeaders headers = exchange.getResponse().getHeaders();
    headers.set("X-RateLimit-Limit", String.valueOf(decision.limit()));
    headers.set("X-RateLimit-Remaining", String.valueOf(decision.remaining()));

    if (decision.allowed()) {
      return chain.filter(exchange);
    }

    // refused - politely: status, how long to wait, when a token returns
    exchange.getResponse().setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
    headers.set("Retry-After", String.valueOf(decision.retryAfterSeconds()));
    headers.set(
        "X-RateLimit-Reset",
        String.valueOf(System.currentTimeMillis() / 1000 + decision.retryAfterSeconds()));
    return exchange.getResponse().setComplete(); // answered here; nothing is forwarded
  }

  // Whose bucket: the API key when one is presented, the caller's network
  // address otherwise.
  private static String callerKey(final ServerWebExchange exchange) {
    final String apiKey = exchange.getRequest().getHeaders().getFirst("X-API-Key");
    if (apiKey != null && !apiKey.isBlank()) {
      return "api-key:" + apiKey;
    }
    final InetSocketAddress remote = exchange.getRequest().getRemoteAddress();
    return "ip:" + (remote == null ? "unknown" : remote.getAddress().getHostAddress());
  }

  // The money path: writing toward orders. The rule exists before the
  // endpoint does, on purpose.
  private static boolean isOrderWriting(final ServerWebExchange exchange) {
    return HttpMethod.POST.equals(exchange.getRequest().getMethod())
        && exchange.getRequest().getPath().value().startsWith("/api/v1/orders");
  }

  @Override
  public int getOrder() {
    return Ordered.HIGHEST_PRECEDENCE + 1; // right after the tracking number
  }
}
