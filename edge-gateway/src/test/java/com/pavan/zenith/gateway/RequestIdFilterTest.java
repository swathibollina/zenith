package com.pavan.zenith.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

// ============================================================================
// THE TRACKING-NUMBER CONTRACT, PROVEN THROUGH A REAL GATEWAY.
//
// The gateway starts for real on a random port. Behind it stands a tiny
// stub service (a few lines of JDK web server) that does one thing: record
// the headers it receives and answer "pong". A test route points /ping/**
// at the stub, so we can watch both directions of the filter's work:
//
//   caller -> gateway: does the response carry X-Request-Id?
//   gateway -> service: did the stub RECEIVE X-Request-Id and traceparent?
//
// The promises:
//   * every response carries an X-Request-Id, and the service behind the
//     gateway received the very same id;
//   * two requests get two different ids;
//   * a caller who brings their own id keeps it - we do not replace it.
// ============================================================================
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RequestIdFilterTest {

  @LocalServerPort private int port;

  @Test
  void everyResponseCarriesAnIdAndTheServiceReceivedTheSameOne() throws Exception {
    final HttpResponse<String> reply = get("/ping", null);

    assertThat(reply.statusCode()).isEqualTo(200);

    // the caller got an id on the response...
    final String idOnResponse = reply.headers().firstValue("X-Request-Id").orElseThrow();
    assertThat(idOnResponse).isNotBlank();

    // ...and the service behind the gateway received the SAME id,
    // plus the standard trace header derived from it
    final Map<String, String> seenByService = LAST_HEADERS_SEEN_BY_STUB.get();
    assertThat(seenByService.get("X-request-id")).isEqualTo(idOnResponse);
    assertThat(seenByService.get("Traceparent")).startsWith("00-" + idOnResponse.replace("-", ""));
  }

  @Test
  void twoRequestsGetTwoDifferentIds() throws Exception {
    final String first = get("/ping", null).headers().firstValue("X-Request-Id").orElseThrow();
    final String second = get("/ping", null).headers().firstValue("X-Request-Id").orElseThrow();

    assertThat(first).isNotEqualTo(second);
  }

  @Test
  void aCallerWhoBringsTheirOwnIdKeepsIt() throws Exception {
    final HttpResponse<String> reply = get("/ping", "partner-ticket-4711");

    // echoed back unchanged, and forwarded to the service unchanged
    assertThat(reply.headers().firstValue("X-Request-Id")).contains("partner-ticket-4711");
    assertThat(LAST_HEADERS_SEEN_BY_STUB.get().get("X-request-id"))
        .isEqualTo("partner-ticket-4711");
  }

  // ---------------------------------------------------------------- helpers

  private HttpResponse<String> get(final String path, final String requestId) throws Exception {
    final HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET();
    if (requestId != null) {
      request.header("X-Request-Id", requestId);
    }
    return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  // The stub service: answers "pong" and keeps the headers of the last
  // request it saw, so tests can inspect what the gateway forwarded.
  static final HttpServer STUB;
  static final AtomicReference<Map<String, String>> LAST_HEADERS_SEEN_BY_STUB =
      new AtomicReference<>();

  static {
    try {
      STUB = HttpServer.create(new InetSocketAddress(0), 0);
      STUB.createContext(
          "/ping",
          exchange -> {
            final Map<String, String> flattened = new java.util.HashMap<>();
            exchange
                .getRequestHeaders()
                .forEach((name, values) -> flattened.put(name, values.getFirst()));
            LAST_HEADERS_SEEN_BY_STUB.set(flattened);
            final byte[] body = "pong".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
              out.write(body);
            }
          });
      STUB.start();
    } catch (final Exception e) {
      throw new IllegalStateException("could not start the stub service", e);
    }
  }

  // The route table FOR THIS SUITE: one route, /ping/** to the stub.
  // A settings list cannot be extended from a second source - whichever
  // source defines the list replaces it whole. So this suite deliberately
  // replaces the real route table with its own tiny one; the real routes
  // are not what is under test here, the filter is (it runs on every
  // route, whatever the table says).
  @DynamicPropertySource
  static void routeToTheStub(final DynamicPropertyRegistry registry) {
    registry.add("spring.cloud.gateway.server.webflux.routes[0].id", () -> "test-echo");
    registry.add(
        "spring.cloud.gateway.server.webflux.routes[0].uri",
        () -> "http://localhost:" + STUB.getAddress().getPort());
    registry.add(
        "spring.cloud.gateway.server.webflux.routes[0].predicates[0]", () -> "Path=/ping/**");
    // this suite tests the tracking number, not the token check - door open
    registry.add("zenith.security.enabled", () -> "false");
  }
}
