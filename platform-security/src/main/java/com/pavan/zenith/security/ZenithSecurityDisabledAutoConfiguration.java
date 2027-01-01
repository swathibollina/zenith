package com.pavan.zenith.security;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

// ============================================================================
// THE SWITCHED-OFF SHAPE (Task 2.2, Step 1).
//
// Why this class must exist at all: the moment platform-security sits on a
// service's classpath, Spring Security sits there too - and Spring Boot's
// default for "security present but unconfigured" is to lock EVERY request
// behind a random generated password. Helpful for a demo, poison here: a
// service with the switch off (or an integration suite that turned it off)
// would suddenly refuse everything for a reason nobody configured.
//
// So the off position is spelled out just as explicitly as the on
// position: zenith.security.enabled=false (or absent) means the service
// behaves exactly as it did before this module existed - every request
// passes, no sessions, no cookie machinery. The guarded twin of this class
// is ZenithResourceServerAutoConfiguration; exactly one of the two wakes
// up, never both.
// ============================================================================
@AutoConfiguration
@ConditionalOnProperty(
    prefix = "zenith.security",
    name = "enabled",
    havingValue = "false",
    matchIfMissing = true)
public class ZenithSecurityDisabledAutoConfiguration {

  @Bean
  @ConditionalOnMissingBean
  SecurityFilterChain openDoorChain(final HttpSecurity http) throws Exception {
    http.sessionManagement(
            sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        // no sessions, no cookies -> the cookie attack CSRF guards against
        // cannot happen; leaving the guard on would only break POSTs.
        .csrf(csrf -> csrf.disable())
        .authorizeHttpRequests(requests -> requests.anyRequest().permitAll());
    return http.build();
  }
}
