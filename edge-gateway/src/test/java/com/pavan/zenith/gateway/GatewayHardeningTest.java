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
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

// ============================================================================
// THE FOUR SHIELDS ON THE FRONT DOOR, PROVEN.
//
//   * security headers (HSTS + nosniff) ride on every response, and the
//     docs paths additionally carry a Content-Security-Policy;
//   * a deliberately huge request body dies at the edge with 413 - the
//     service behind never sees it;
//   * a service that dawdles past the response timeout is cut off and the
//     caller gets 504 instead of hanging forever (the stub's /slow
//     endpoint sleeps on purpose; the timeout here is shortened to 500ms
//     so the test stays fast);
//   * CORS: a browser asking "may website X call this API?" gets yes for
//     the allowed origin and no green light for a foreign one.
// ============================================================================
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewayHardeningTest {

  @LocalServerPort private int port;

  @Test
  void securityHeadersRideOnEveryResponse() throws Exception {
    final HttpResponse<String> response = get("/ping");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.headers().firstValue("Strict-Transport-Security"))
        .contains("max-age=31536000; includeSubDomains");
    assertThat(response.headers().firstValue("X-Content-Type-Options")).contains("nosniff");
    // CSP is for HTML pages; plain API responses are left alone
    assertThat(response.headers().firstValue("Content-Security-Policy")).isEmpty();
  }

  @Test
  void evenARefusalWearsTheArmor() throws Exception {
    // no route matches /nowhere - the gateway itself answers 404,
    // and even that refusal carries the headers
    final HttpResponse<String> response = get("/nowhere");

    assertThat(response.statusCode()).isEqualTo(404);
    assertThat(response.headers().firstValue("Strict-Transport-Security")).isPresent();
    assertThat(response.headers().firstValue("X-Content-Type-Options")).contains("nosniff");
  }

  @Test
  void theDocsPathAlsoCarriesAContentSecurityPolicy() throws Exception {
    final HttpResponse<String> response = get("/docs");

    assertThat(response.headers().firstValue("Content-Security-Policy"))
        .contains("default-src 'self'");
  }

  @Test
  void aDeliberatelyHugeBodyDiesAtTheEdgeWith413() throws Exception {
    // two megabytes against a one-megabyte cap
    final byte[] hugeBody = new byte[2_000_000];

    final HttpResponse<String> response =
        HttpClient.newHttpClient()
            .send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/ping"))
                    .POST(HttpRequest.BodyPublishers.ofByteArray(hugeBody))
                    .build(),
                HttpResponse.BodyHandlers.ofString());

    assertThat(response.statusCode()).isEqualTo(413); // "payload too large"
  }

  @Test
  void aDawdlingServiceIsCutOffWith504InsteadOfHangingForever() throws Exception {
    // the stub's /slow endpoint sleeps 2s; the timeout here is 500ms
    final HttpResponse<String> response = get("/slow");

    assertThat(response.statusCode()).isEqualTo(504); // gateway timeout
  }

  @Test
  void theAllowedWebsiteGetsTheBrowserGreenLightAForeignOneDoesNot() throws Exception {
    // a browser "preflight": before calling from JavaScript, it asks the
    // server whether the page's website may do so
    final HttpResponse<String> friend = preflightFrom("http://localhost:3000");
    assertThat(friend.statusCode()).isEqualTo(200);
    assertThat(friend.headers().firstValue("Access-Control-Allow-Origin"))
        .contains("http://localhost:3000");

    // a foreign website gets no permission header - its browser will
    // refuse to make the real call
    final HttpResponse<String> stranger = preflightFrom("http://evil.example");
    assertThat(stranger.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
  }

  // ---------------------------------------------------------------- helpers

  private HttpResponse<String> get(final String path) throws Exception {
    return HttpClient.newHttpClient()
        .send(
            HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build(),
            HttpResponse.BodyHandlers.ofString());
  }

  private HttpResponse<String> preflightFrom(final String origin) throws Exception {
    return HttpClient.newHttpClient()
        .send(
            HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/ping"))
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .header("Origin", origin)
                .header("Access-Control-Request-Method", "GET")
                .build(),
            HttpResponse.BodyHandlers.ofString());
  }

  // The stub service behind the gateway: instant "pong" everywhere, except
  // /slow, which dawdles for 2 seconds on purpose.
  static final HttpServer STUB;

  static {
    try {
      STUB = HttpServer.create(new InetSocketAddress(0), 0);
      // several stub threads, NOT the default single one: a /slow request
      // keeps sleeping in the stub even after the gateway gave up on it,
      // and must not block the next test's instant /ping
      STUB.setExecutor(Executors.newCachedThreadPool());
      STUB.createContext(
          "/",
          exchange -> {
            if (exchange.getRequestURI().getPath().startsWith("/slow")) {
              try {
                Thread.sleep(2000); // the dawdle (fine here: stub, not gateway)
              } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
              }
            }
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

  // This suite's world: three routes to the stub, token check off (the
  // shields are the subject, not tokens), a generous bucket so rate
  // limiting never interferes, and the response timeout shortened to
  // 500ms so the slow-service test finishes quickly.
  @DynamicPropertySource
  static void routesAndShortTimeout(final DynamicPropertyRegistry registry) {
    final String stubUri = "http://localhost:" + STUB.getAddress().getPort();
    registry.add("spring.cloud.gateway.server.webflux.routes[0].id", () -> "echo");
    registry.add("spring.cloud.gateway.server.webflux.routes[0].uri", () -> stubUri);
    registry.add(
        "spring.cloud.gateway.server.webflux.routes[0].predicates[0]", () -> "Path=/ping/**");
    registry.add("spring.cloud.gateway.server.webflux.routes[1].id", () -> "slow-echo");
    registry.add("spring.cloud.gateway.server.webflux.routes[1].uri", () -> stubUri);
    registry.add(
        "spring.cloud.gateway.server.webflux.routes[1].predicates[0]", () -> "Path=/slow/**");
    registry.add("spring.cloud.gateway.server.webflux.routes[2].id", () -> "docs-echo");
    registry.add("spring.cloud.gateway.server.webflux.routes[2].uri", () -> stubUri);
    registry.add(
        "spring.cloud.gateway.server.webflux.routes[2].predicates[0]", () -> "Path=/docs/**");

    registry.add("zenith.security.enabled", () -> "false");
    registry.add("zenith.gateway.rate-limit.default-capacity", () -> "1000");
    registry.add("zenith.gateway.rate-limit.default-refill-per-second", () -> "1000");
    registry.add("spring.cloud.gateway.server.webflux.httpclient.response-timeout", () -> "500ms");
  }
}
