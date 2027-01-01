package com.pavan.zenith.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

// ============================================================================
// THE ORDERING EXPERIMENT: ONE FILTER, TWO POSITIONS, TWO WORLDS.
//
// The chain is ordered, and ordering is the whole game: a filter placed
// BEFORE the token check cannot know who is calling; one placed AFTER can.
// Instead of taking that on faith, this test plants the SAME tiny
// observation filter twice in one chain:
//
//   ... -> PeekFilter("scout") -> token check -> PeekFilter("rearguard") -> ...
//
// Each copy writes down what the SecurityContextHolder pocket held at its
// position. One request then shows both worlds at once: the scout sees the
// Authorization header (raw bytes travel with the request) but an EMPTY
// pocket - the token exists but nobody trustworthy has checked it yet; the
// rearguard sees the pocket filled with the verified caller.
//
// HOW THIS TEST GETS ITS OWN CHAIN: the platform's chain bean is
// @ConditionalOnMissingBean - "a service with special needs can define its
// own and this one politely steps aside". This test IS such a special
// service: its @TestConfiguration below supplies a chain bean that mirrors
// the real door policy and adds the two peek filters with addFilterBefore /
// addFilterAfter - the exact tools the platform itself used to place
// TenantContextFilter.
// ============================================================================
@SpringBootTest(
    // the experiment chain is listed EXPLICITLY next to the app - this test
    // deliberately supplies its own door policy (see header)
    classes = {SecurityTestApplication.class, FilterOrderExperimentTest.ExperimentChain.class},
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "zenith.security.enabled=true",
      "zenith.security.issuer=http://test-issuer",
      "zenith.security.audience=test-service"
    })
class FilterOrderExperimentTest {

  // What each peek filter observed, by label. Static so the filters (created
  // in the configuration below) and the tests can share it.
  private static final Map<String, String> OBSERVED = new ConcurrentHashMap<>();

  // The throwaway filter: writes down whether the Authorization header is
  // present and what the pocket holds AT ITS POSITION, then steps aside.
  //
  // Deliberately a PLAIN Filter, not the usual OncePerRequestFilter base
  // class: OncePerRequestFilter marks each request "already filtered" under
  // a name derived from the CLASS, and since both peek positions are the
  // same class, the second copy would politely skip itself. (Found the hard
  // way - the rearguard recorded nothing until this changed.)
  private static final class PeekFilter implements Filter {

    private final String label;

    private PeekFilter(final String label) {
      this.label = label;
    }

    @Override
    public void doFilter(
        final ServletRequest request, final ServletResponse response, final FilterChain chain)
        throws ServletException, IOException {
      final boolean headerPresent =
          ((HttpServletRequest) request).getHeader("Authorization") != null;
      final Authentication pocket = SecurityContextHolder.getContext().getAuthentication();
      final String pocketContent =
          pocket == null ? "nothing" : pocket.getClass().getSimpleName() + " " + pocket.getName();
      OBSERVED.put(
          label, "authHeader=" + (headerPresent ? "yes" : "no") + " pocket=" + pocketContent);
      chain.doFilter(request, response);
    }
  }

  // This test's own chain: the real door policy plus the two peek filters,
  // one on each side of the token check.
  @TestConfiguration(proxyBeanMethods = false)
  static class ExperimentChain {

    @Bean
    SecurityFilterChain experimentChain(final HttpSecurity http) throws Exception {
      http.sessionManagement(
              sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
          .csrf(csrf -> csrf.disable())
          .authorizeHttpRequests(requests ->
              requests.requestMatchers("/actuator/health").permitAll().anyRequest().authenticated())
          .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()))
          // the scout: runs BEFORE the token is checked
          .addFilterBefore(new PeekFilter("scout"), BearerTokenAuthenticationFilter.class)
          // the rearguard: runs AFTER the token is checked
          .addFilterAfter(new PeekFilter("rearguard"), BearerTokenAuthenticationFilter.class);
      return http.build();
    }
  }

  // The test's own key pair; the private half signs the test tokens.
  private static final RSAKey KEY;

  // A real (tiny) HTTP server playing identity-service's public-key page.
  private static final HttpServer JWKS_SERVER;

  static {
    try {
      KEY = new RSAKeyGenerator(2048).keyID("test-key").generate();
      final byte[] body = new JWKSet(KEY.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
      JWKS_SERVER = HttpServer.create(new InetSocketAddress(0), 0);
      JWKS_SERVER.createContext(
          "/jwks",
          exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
              out.write(body);
            }
          });
      JWKS_SERVER.start();
    } catch (final Exception e) {
      throw new IllegalStateException("could not start the test JWKS server", e);
    }
  }

  @DynamicPropertySource
  static void jwksUri(final DynamicPropertyRegistry registry) {
    registry.add(
        "zenith.security.jwks-uri",
        () -> "http://localhost:" + JWKS_SERVER.getAddress().getPort() + "/jwks");
  }

  @LocalServerPort private int port;

  @Autowired private SecurityFilterChain chain;

  @BeforeEach
  void clearObservations() {
    OBSERVED.clear();
  }

  @Test
  void theChainShowsTheSandwich() {
    // The assembled chain really is scout -> token check -> rearguard,
    // three neighbours in a row. Printed for the eye, asserted for keeps.
    final List<String> names =
        chain.getFilters().stream().map(f -> f.getClass().getSimpleName()).toList();
    for (int i = 0; i < names.size(); i++) {
      System.out.printf("%2d/%d  %s%n", i + 1, names.size(), names.get(i));
    }
    final int tokenCheck = names.indexOf("BearerTokenAuthenticationFilter");
    assertThat(names.get(tokenCheck - 1)).isEqualTo("PeekFilter");
    assertThat(names.get(tokenCheck + 1)).isEqualTo("PeekFilter");
  }

  @Test
  void oneRequestTwoPositionsTwoDifferentWorlds() throws Exception {
    final HttpResponse<String> reply = call("/ping", mint());
    assertThat(reply.statusCode()).isEqualTo(200);

    // The scout saw the header (raw bytes travel with the request) but an
    // EMPTY pocket: the token existed, yet nobody trustworthy had checked
    // it. Acting on it here would mean trusting unverified input.
    assertThat(OBSERVED.get("scout")).isEqualTo("authHeader=yes pocket=nothing");

    // Ten nanoseconds of chain later: same request, and the pocket now
    // holds the verified caller. Position IS knowledge.
    assertThat(OBSERVED.get("rearguard"))
        .isEqualTo("authHeader=yes pocket=JwtAuthenticationToken test-caller");
  }

  @Test
  void withoutATokenNeitherPositionSeesACaller() throws Exception {
    final HttpResponse<String> reply = call("/ping", null);
    assertThat(reply.statusCode()).isEqualTo(401);

    // No header, and the pocket stays empty at BOTH positions: the token
    // check does nothing when there is nothing to check, and the anonymous
    // label is applied LATER in the chain than the rearguard stands.
    assertThat(OBSERVED.get("scout")).isEqualTo("authHeader=no pocket=nothing");
    assertThat(OBSERVED.get("rearguard")).isEqualTo("authHeader=no pocket=nothing");
  }

  // ---------------------------------------------------------------- helpers

  // Sign a fresh, valid token: right issuer, right audience, five minutes.
  private static String mint() throws Exception {
    final JWTClaimsSet claims =
        new JWTClaimsSet.Builder()
            .issuer("http://test-issuer")
            .audience("test-service")
            .subject("test-caller")
            .issueTime(Date.from(Instant.now()))
            .expirationTime(Date.from(Instant.now().plusSeconds(300)))
            .build();
    final SignedJWT jwt =
        new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY.getKeyID()).build(), claims);
    jwt.sign(new RSASSASigner(KEY));
    return jwt.serialize();
  }

  private HttpResponse<String> call(final String path, final String bearerToken) throws Exception {
    final HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET();
    if (bearerToken != null) {
      request.header("Authorization", "Bearer " + bearerToken);
    }
    return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
  }
}
