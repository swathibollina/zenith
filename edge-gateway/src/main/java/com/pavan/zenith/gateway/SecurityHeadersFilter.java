package com.pavan.zenith.gateway;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

// ============================================================================
// SECURITY HEADERS ON EVERY RESPONSE THAT LEAVES THE GATEWAY.
//
// This is a WebFilter, not a gateway route filter, on purpose: route
// filters only run when a request matched a route and was forwarded. This
// filter runs for LITERALLY every response - including 401s from the token
// check, 404s for unknown paths, and 429s from the rate limiter. Armor
// belongs on refusals too. It runs first (highest precedence), stamps the
// headers, and lets everything else proceed.
//
// The headers:
//
// Strict-Transport-Security (HSTS) - tells the browser: "for the next
// year, only ever talk to me over HTTPS, never plain HTTP." Honesty about
// its limit: it protects from the SECOND visit onward - the browser must
// see the header once before it obeys it, so the very first visit could
// still be intercepted on plain HTTP. (Browser "preload" lists close that
// gap; out of scope here.) Locally we run plain HTTP, so the header lies
// dormant; it earns its keep in production behind TLS.
//
// X-Content-Type-Options: nosniff - forbids the browser from GUESSING a
// response's type. Without it, a browser may "sniff" a file claiming to
// be an image, decide it looks like a script, and execute it. One word
// switches that whole trick off.
//
// Content-Security-Policy (CSP) - a whitelist of where a page may load
// scripts and styles from. It only means something for HTML pages, and
// the only HTML this gateway will ever serve is API documentation - so
// the docs paths get a strict "everything from this origin only" policy,
// and pure-JSON responses are left alone.
// ============================================================================
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SecurityHeadersFilter implements WebFilter {

  @Override
  public Mono<Void> filter(final ServerWebExchange exchange, final WebFilterChain chain) {
    final HttpHeaders headers = exchange.getResponse().getHeaders();

    // a year of "HTTPS only", covering subdomains too
    headers.set("Strict-Transport-Security", "max-age=31536000; includeSubDomains");
    // never guess content types
    headers.set("X-Content-Type-Options", "nosniff");

    // the docs pages (HTML) additionally promise: scripts and styles load
    // from this origin only - nothing injected from anywhere else runs
    if (exchange.getRequest().getPath().value().startsWith("/docs")) {
      headers.set("Content-Security-Policy", "default-src 'self'");
    }

    return chain.filter(exchange);
  }
}
