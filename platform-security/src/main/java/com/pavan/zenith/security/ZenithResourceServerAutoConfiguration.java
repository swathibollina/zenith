package com.pavan.zenith.security;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

// ============================================================================
// ONE DEPENDENCY = A GUARDED SERVICE.
//
// Spring Boot reads this class automatically in any service that has
// platform-security on its classpath (the registration lives in
// META-INF/spring/...AutoConfiguration.imports - the same mechanism
// platform-common uses for the error contract). The master switch is
// zenith.security.enabled: absent or false, NOTHING here exists.
//
// What switching it on buys, with zero security code in the service:
//
//   * every request must carry "Authorization: Bearer <token>"
//     (except /actuator/health - orchestrators must always be able to ask
//     "alive?");
//   * the token's SIGNATURE is checked against identity-service's public
//     keys, fetched from the jwks-uri once and cached - and when a token
//     names a key id the cache does not know, the keys are re-fetched,
//     which is exactly why key rotation needs no restarts here;
//   * the token's ISSUER must match ours, its AUDIENCE must name this
//     service, and its TIME WINDOW must be current (with a small
//     clock-skew forgiveness, because two machines never agree perfectly
//     about the time);
//   * the token's PERMISSIONS become the caller's authorities, so method
//     rules like @PreAuthorize("hasAuthority('events:publish')") on use
//     cases are enforced (@EnableMethodSecurity below switches those
//     annotations live);
//   * TenantContext is filled with the caller's organization for the
//     length of the request (and always emptied afterwards);
//   * controller methods may declare a CurrentUser parameter and receive
//     the verified caller ready-made;
//   * a method rule's refusal stays a refusal: the AccessDeniedPassThrough
//     advice keeps the services' catch-all error handler from dressing a
//     403 up as a 500.
//
// The beans are @ConditionalOnMissingBean where it makes sense: a service
// with special needs can define its own and this one politely steps aside.
// ============================================================================
@AutoConfiguration
@ConditionalOnProperty(prefix = "zenith.security", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(ZenithSecurityProperties.class)
@EnableMethodSecurity
public class ZenithResourceServerAutoConfiguration {

  // How incoming tokens are checked. The decoder does the signature math
  // against the published public keys; the validator list does the claim
  // checks. ALL listed validators run and all must pass.
  @Bean
  @ConditionalOnMissingBean
  JwtDecoder jwtDecoder(final ZenithSecurityProperties properties) {
    final NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(properties.jwksUri()).build();
    decoder.setJwtValidator(
        new DelegatingOAuth2TokenValidator<>(
            // minted by OUR authorization server?
            new JwtIssuerValidator(properties.issuer()),
            // inside its time window? (exp/nbf, with the skew forgiveness)
            new JwtTimestampValidator(properties.clockSkew()),
            // minted for THIS service?
            new AudienceValidator(properties.audience())));
    return decoder;
  }

  // How a verified token becomes a CALLER WITH AUTHORITIES. Authorities are
  // what authorization rules check; out of the box Spring only reads the
  // token's "scope" field (prefixed SCOPE_). Our tokens carry the exact
  // actions a caller may take in the "permissions" field, so those become
  // authorities AS-IS: the rule hasAuthority('events:publish') matches the
  // permission string exactly, no prefix games. Scopes stay too - machine
  // tokens have no permissions, but rules can still say
  // hasAuthority('SCOPE_internal') where a machine is the expected caller.
  @Bean
  @ConditionalOnMissingBean
  JwtAuthenticationConverter jwtAuthenticationConverter() {
    final JwtGrantedAuthoritiesConverter permissions = new JwtGrantedAuthoritiesConverter();
    permissions.setAuthoritiesClaimName("permissions");
    permissions.setAuthorityPrefix(""); // the permission string IS the authority
    final JwtGrantedAuthoritiesConverter scopes = new JwtGrantedAuthoritiesConverter();
    final JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
    converter.setJwtGrantedAuthoritiesConverter(jwt -> {
      final List<GrantedAuthority> authorities = new ArrayList<>(permissions.convert(jwt));
      authorities.addAll(scopes.convert(jwt));
      return authorities;
    });
    return converter;
  }

  // The door policy: health is open, everything else needs a valid token.
  @Bean
  @ConditionalOnMissingBean
  SecurityFilterChain resourceServerChain(
      final HttpSecurity http, final JwtAuthenticationConverter jwtAuthenticationConverter)
      throws Exception {
    http
        // A resource server keeps NO memory between requests - every request
        // proves itself with its token, so no session is ever created.
        .sessionManagement(
            sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        // CSRF protection exists for COOKIE logins: a browser attaches
        // cookies by itself, so a foreign page can fire a request that
        // arrives already-authenticated. Bearer tokens are attached BY HAND
        // by the caller, so that attack does not apply - and with sessions
        // off there is no cookie to abuse anyway.
        .csrf(csrf -> csrf.disable())
        .authorizeHttpRequests(requests ->
            requests.requestMatchers("/actuator/health").permitAll().anyRequest().authenticated())
        // "This service accepts JWTs": installs the bearer-token filter,
        // wired to the JwtDecoder bean above; the converter turns the
        // verified token's permissions into the caller's authorities.
        .oauth2ResourceServer(
            oauth2 -> oauth2.jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter)))
        // Right AFTER the token check: copy the caller's organization out
        // of the verified token into TenantContext for this request. The
        // position matters - one step earlier and the token would not be
        // verified yet, so there would be nothing trustworthy to copy.
        .addFilterAfter(new TenantContextFilter(), BearerTokenAuthenticationFilter.class);
    return http.build();
  }

  // Teach Spring MVC the CurrentUser parameter type: whenever a controller
  // method declares one, our resolver builds it from the verified token.
  // (Many WebMvcConfigurer beans can coexist - each service usually has
  // its own - so this one is NOT @ConditionalOnMissingBean.)
  @Bean
  WebMvcConfigurer currentUserArgumentResolverRegistration() {
    return new WebMvcConfigurer() {
      @Override
      public void addArgumentResolvers(final List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(new CurrentUserArgumentResolver());
      }
    };
  }

  // Keeps a method rule's "no" from being dressed up as a 500 by the
  // services' catch-all error handler (see the class's own header).
  @Bean
  AccessDeniedPassThrough accessDeniedPassThrough() {
    return new AccessDeniedPassThrough();
  }
}
