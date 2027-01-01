package com.pavan.zenith.common.web.error;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Pins one random identifier to every request before any controller runs.
 *
 * <p>The id is stored in the MDC (Mapped Diagnostic Context) - a per-thread pocket that SLF4J
 * carries alongside every log line written while this request is being handled. The error handler
 * reads the same pocket, so a support ticket quoting a response's traceId leads straight to the
 * matching server log. Real cross-service tracing arrives in Phase 11; the field exists from day
 * one so the error contract never has to change shape.
 */
public class TraceIdFilter extends OncePerRequestFilter {
  // ^ OncePerRequestFilter: Spring's base class for "run me around every
  //   request, exactly once per request".

  /** The pocket's key name; the error handler reads this exact name. */
  public static final String TRACE_ID = "traceId";

  /** Response header name, so even successful replies can be matched to logs. */
  public static final String TRACE_ID_HEADER = "X-Trace-Id";

  @Override
  protected void doFilterInternal(
      final HttpServletRequest request,
      final HttpServletResponse response,
      final FilterChain filterChain)
      throws ServletException, IOException {
    // 1. mint a fresh ticket for THIS request
    final String traceId = UUID.randomUUID().toString();

    // 2. put it in the pocket (log lines + error handler can now see it)
    MDC.put(TRACE_ID, traceId);

    // 3. also expose it as a response header - a key:value line in the
    //    reply's envelope, outside the JSON body
    response.setHeader(TRACE_ID_HEADER, traceId);

    try {
      // 4. run the rest of the application (controllers and all)
      filterChain.doFilter(request, response);
    } finally {
      // 5. ALWAYS empty the pocket afterwards - "finally" runs even if
      //    everything inside exploded. Threads are reused for later
      //    requests; leaving the id behind would stamp a stranger's log
      //    lines with ours.
      MDC.remove(TRACE_ID);
    }
  }
}
