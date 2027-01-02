package com.pavan.zenith.gateway;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;

// ============================================================================
// THE FIRST TOKEN CHECK, AT THE FRONT DOOR.
//
// The gateway checks every login token's SIGNATURE before forwarding:
// garbage gets 401 right here, and the service behind the door never even
// sees the request. That is "fail fast" - junk is turned away at the
// cheapest possible point.
//
// TWO THINGS THIS IS NOT:
//
//   * NOT a replacement. Every service keeps its own full validation
//     (signature, issuer, audience, expiry) exactly as before. Anything
//     that can reach a service directly - a neighbour container, a port
//     someone forgot was exposed - walks around this door entirely. The
//     edge is a bonus layer; never the only layer.
//
//   * NOT the full check. The door checks that the token is genuinely
//     signed by our identity service and not expired - it deliberately
//     skips the finer questions (is this token FOR catalog? which
//     permissions?), which belong to the service that owns the answer.
//
// Doors that stay open without a token: the login machinery itself (you
// cannot demand a token from someone on their way to GET a token) and the
// health probe.
//
// Mechanics notes: this is the REACTIVE flavour of Spring Security (the
// gateway runs on the event loop; the servlet flavour from the services
// does not exist here). The public-key fetch from identity is done with a
// non-blocking client, so even the security check obeys the module's iron
// rule: nothing blocks. The same zenith.security.enabled switch the
// services use works here too - tests that are not about security turn
// the door check off.
// ============================================================================
@Configuration
@EnableWebFluxSecurity
public class GatewaySecurityConfig {

  @Bean
  @ConditionalOnProperty(
      name = "zenith.security.enabled",
      havingValue = "true",
      matchIfMissing = true)
  SecurityWebFilterChain tokenCheckedFrontDoor(final ServerHttpSecurity http) {
    return http
        // no browser session, no cookies - so no cross-site-request forgery
        // surface, and the protection against it can be off
        .csrf(ServerHttpSecurity.CsrfSpec::disable)
        .authorizeExchange(exchanges ->
            exchanges
                .pathMatchers("/api/v1/oauth2/**", "/actuator/health/**")
                .permitAll()
                .anyExchange()
                .authenticated())
        // "resource server": accept Bearer tokens, verify them against the
        // signing keys published by identity (address in application.yml)
        .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()))
        .build();
  }

  // With the switch off, the gateway is a plain forwarder. Spring Security
  // would otherwise lock everything by default the moment it is on the
  // classpath, so the open door must be stated explicitly.
  @Bean
  @ConditionalOnProperty(name = "zenith.security.enabled", havingValue = "false")
  SecurityWebFilterChain openFrontDoor(final ServerHttpSecurity http) {
    return http.csrf(ServerHttpSecurity.CsrfSpec::disable)
        .authorizeExchange(exchanges -> exchanges.anyExchange().permitAll())
        .build();
  }
}
