package com.pavan.zenith.gateway;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

// ============================================================================
// EVERY REQUEST GETS A TRACKING NUMBER.
//
// One user action will soon touch several services, and each writes its own
// logs. When something goes wrong ("it failed around 3 pm"), the question is:
// which log lines, across all those services, belong to THAT one request?
//
// The answer is decided here, at the front door. Every request that passes
// through gets a unique id in the X-Request-Id header:
//
//   * if the caller already sent one, we KEEP it (a partner system may have
//     its own number it wants to quote back to us);
//   * if not, we make one up (a random UUID).
//
// The id then travels three ways:
//   -> FORWARD to the service, as the X-Request-Id header - so every service
//      log line can carry it;
//   -> BACK to the caller, on the response - so a user reporting a problem
//      can quote the exact number ("request 7e57d004-... failed");
//   -> ALONGSIDE it, a `traceparent` header - the W3C-standard spelling of
//      the same idea, which professional tracing tools read. Setting it now
//      means distributed tracing later works without re-plumbing anything.
//
// This is a GlobalFilter: it runs for EVERY request on EVERY route. And it
// declares itself first in line (Ordered, highest precedence), because an id
// assigned late is an id missing from everything that ran before it.
//
// One deliberate absence, explained properly in the docs notes: the id is
// stored on the EXCHANGE (the object representing this one request's trip
// through the gateway), never in MDC or any other ThreadLocal - on an event
// loop, a request does not own its thread, so thread-glued storage silently
// attaches data to the wrong request.
// ============================================================================
@Component
public class RequestIdFilter implements GlobalFilter, Ordered {

  public static final String REQUEST_ID_HEADER = "X-Request-Id";
  public static final String TRACEPARENT_HEADER = "traceparent";

  private static final Logger log = LoggerFactory.getLogger(RequestIdFilter.class);

  @Override
  public Mono<Void> filter(final ServerWebExchange exchange, final GatewayFilterChain chain) {
    // keep the caller's id if they sent one; invent one if not
    final String incoming = exchange.getRequest().getHeaders().getFirst(REQUEST_ID_HEADER);
    final String requestId =
        (incoming == null || incoming.isBlank()) ? UUID.randomUUID().toString() : incoming;

    // per-request storage the event-loop-safe way: on the exchange itself
    exchange.getAttributes().put("requestId", requestId);

    // the same request, now carrying both headers onward to the service
    final ServerWebExchange mutated =
        exchange
            .mutate()
            .request(request ->
                request.headers(headers -> {
                  headers.set(REQUEST_ID_HEADER, requestId);
                  // only if the caller did not already carry a trace
                  if (!headers.containsHeader(TRACEPARENT_HEADER)) {
                    headers.set(TRACEPARENT_HEADER, traceparentFrom(requestId));
                  }
                }))
            .build();

    // and back to the caller, so problems can be reported by number
    mutated.getResponse().getHeaders().set(REQUEST_ID_HEADER, requestId);

    // the id is written INTO the message text on purpose - never via MDC here
    log.debug(
        "assigned requestId={} to {} {}",
        requestId,
        exchange.getRequest().getMethod(),
        exchange.getRequest().getPath());

    return chain.filter(mutated);
  }

  // The W3C trace header: version - trace id (32 hex) - span id (16 hex) -
  // flags. The trace id is our request id with the dashes removed, so the
  // two numbers are recognizably the same request.
  private static String traceparentFrom(final String requestId) {
    return "00-" + requestId.replace("-", "") + "-" + randomSpanId() + "-01";
  }

  private static String randomSpanId() {
    return String.format("%016x", ThreadLocalRandom.current().nextLong());
  }

  @Override
  public int getOrder() {
    return Ordered.HIGHEST_PRECEDENCE; // first in line: everyone after sees the id
  }
}
