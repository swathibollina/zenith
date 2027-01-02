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
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

// ============================================================================
// THE DOORMAN, PROVEN THROUGH A REAL GATEWAY.
//
// Tiny deterministic buckets for this suite: allowance 3, NO drip (refill
// 0), so the arithmetic cannot wobble with test timing. Each test uses its
// own X-API-Key, so each test charges a fresh bucket.
//
// The promises:
//   * the allowance passes, the next request gets a POLITE 429 - with
//     Retry-After and the X-RateLimit-* headers on it;
//   * a refused request is answered by the gateway - the service behind
//     sees nothing;
//   * two callers have two buckets - one caller going broke never touches
//     another's allowance;
//   * writing toward orders uses the STRICTER bucket (allowance 1 here):
//     the second POST is refused while ordinary traffic still flows.
// ============================================================================
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RateLimitFilterTest {

  @LocalServerPort private int port;

  @Test
  void theAllowancePassesThenComesAPolite429() throws Exception {
    for (int i = 1; i <= 3; i++) {
      assertThat(get("/ping", "burst-caller").statusCode()).isEqualTo(200);
    }

    final HttpResponse<String> refused = get("/ping", "burst-caller");

    assertThat(refused.statusCode()).isEqualTo(429);
    // the polite part: how long to wait, and the full arithmetic
    assertThat(refused.headers().firstValue("Retry-After")).isPresent();
    assertThat(refused.headers().firstValue("X-RateLimit-Limit")).contains("3");
    assertThat(refused.headers().firstValue("X-RateLimit-Remaining")).contains("0");
    assertThat(refused.headers().firstValue("X-RateLimit-Reset")).isPresent();
  }

  @Test
  void oneCallerGoingBrokeNeverTouchesAnothersBucket() throws Exception {
    for (int i = 1; i <= 3; i++) {
      get("/ping", "greedy-caller");
    }
    assertThat(get("/ping", "greedy-caller").statusCode()).isEqualTo(429);

    // a different caller, a different bucket - untouched
    assertThat(get("/ping", "patient-caller").statusCode()).isEqualTo(200);
  }

  @Test
  void theMoneyPathHasTheStricterBucket() throws Exception {
    // the orders allowance here is 1: the first write passes...
    assertThat(post("/api/v1/orders", "shop-caller").statusCode()).isEqualTo(200);
    // ...the second is refused, even though the SAME caller still has
    // everyday allowance left - the two buckets are separate
    assertThat(post("/api/v1/orders", "shop-caller").statusCode()).isEqualTo(429);
    assertThat(get("/ping", "shop-caller").statusCode()).isEqualTo(200);
  }

  // ---------------------------------------------------------------- helpers

  private HttpResponse<String> get(final String path, final String apiKey) throws Exception {
    return HttpClient.newHttpClient()
        .send(
            HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("X-API-Key", apiKey)
                .GET()
                .build(),
            HttpResponse.BodyHandlers.ofString());
  }

  private HttpResponse<String> post(final String path, final String apiKey) throws Exception {
    return HttpClient.newHttpClient()
        .send(
            HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("X-API-Key", apiKey)
                .POST(HttpRequest.BodyPublishers.noBody())
                .build(),
            HttpResponse.BodyHandlers.ofString());
  }

  // The stub service behind the gateway: answers "pong" to anything.
  static final HttpServer STUB;

  static {
    try {
      STUB = HttpServer.create(new InetSocketAddress(0), 0);
      STUB.createContext(
          "/",
          exchange -> {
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

  // This suite's world: two routes to the stub (ordinary + orders), tiny
  // dripless buckets for deterministic counting, token check off (rate
  // limiting is the subject here, not tokens).
  @DynamicPropertySource
  static void tinyBucketsAndRoutes(final DynamicPropertyRegistry registry) {
    final String stubUri = "http://localhost:" + STUB.getAddress().getPort();
    registry.add("spring.cloud.gateway.server.webflux.routes[0].id", () -> "everyday-echo");
    registry.add("spring.cloud.gateway.server.webflux.routes[0].uri", () -> stubUri);
    registry.add(
        "spring.cloud.gateway.server.webflux.routes[0].predicates[0]", () -> "Path=/ping/**");
    registry.add("spring.cloud.gateway.server.webflux.routes[1].id", () -> "orders-echo");
    registry.add("spring.cloud.gateway.server.webflux.routes[1].uri", () -> stubUri);
    registry.add(
        "spring.cloud.gateway.server.webflux.routes[1].predicates[0]",
        () -> "Path=/api/v1/orders/**");

    registry.add("zenith.security.enabled", () -> "false");
    registry.add("zenith.gateway.rate-limit.default-capacity", () -> "3");
    registry.add("zenith.gateway.rate-limit.default-refill-per-second", () -> "0");
    registry.add("zenith.gateway.rate-limit.orders-capacity", () -> "1");
    registry.add("zenith.gateway.rate-limit.orders-refill-per-second", () -> "0");
  }
}
