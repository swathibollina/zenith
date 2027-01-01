package com.pavan.zenith.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.pavan.zenith.catalog.application.port.in.PublishEventCommand;
import com.pavan.zenith.catalog.application.port.in.PublishEventUseCase;
import com.pavan.zenith.catalog.application.port.out.DomainEventPublisher;
import com.pavan.zenith.catalog.application.port.out.EventRepository;
import com.pavan.zenith.catalog.application.service.PublishEventService;
import com.pavan.zenith.catalog.domain.exception.EventNotFoundException;
import com.pavan.zenith.testing.integration.PostgresIntegrationTest;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

// ============================================================================
// WHO ACTUALLY RUNS THE @PreAuthorize CHECK? NOT THE ANNOTATION.
//
// An annotation is just a label - it contains no code and runs nothing.
// The check works because Spring does a quiet trick when it builds the
// application: instead of handing out your object, it hands out a STAND-IN
// (the official word is "proxy") - an object of a generated class that
// wraps yours. Every call goes to the stand-in first; the stand-in reads
// "who is calling?" from the security pocket (SecurityContextHolder),
// checks the rule, and only then - maybe - forwards the call to your real
// object.
//
// This file catches the trick red-handed, three ways:
//
//   1. ask the application for the publish use case and look at its class
//      name: it is NOT PublishEventService - it is a generated stand-in;
//   2. call the stand-in without logging anyone in, and with the wrong
//      permissions: refused BEFORE the method body ever starts - no HTTP,
//      no filter chain, nothing web-related anywhere in sight;
//   3. build the same object yourself with plain `new`: the annotation is
//      still right there on the method - and does NOTHING. No stand-in,
//      no check.
//
// The sentence to keep: annotations never enforce anything; filters and
// stand-ins (proxies) do. The same trick powers @Transactional and the
// @Timed aspect - and it shares their blind spot: a call that does not go
// through the stand-in (plain `new`, or a method calling another method of
// the SAME object) is never intercepted.
// ============================================================================
@SpringBootTest
class MethodSecurityProxyTest extends PostgresIntegrationTest {

  // Method rules only exist while the security module is on, so this suite
  // opts in (a dynamic property outranks the base class's "off" default).
  // The key-page address is fake and never contacted: these tests never
  // verify a token - they plant the caller directly into the security
  // pocket.
  @DynamicPropertySource
  static void securityOnForThisSuite(final DynamicPropertyRegistry registry) {
    registry.add("zenith.security.enabled", () -> "true");
    registry.add("zenith.security.issuer", () -> "http://test-issuer");
    registry.add("zenith.security.jwks-uri", () -> "http://localhost:1/jwks");
  }

  // Asked for by its port interface - what the application hands back is
  // the stand-in, not the bare service.
  @Autowired private PublishEventUseCase publishEventUseCase;

  // The real service's own ingredients, for building a bare copy by hand.
  @Autowired private EventRepository repository;
  @Autowired private DomainEventPublisher publisher;
  @Autowired private Clock clock;

  @AfterEach
  void emptyThePocket() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void theApplicationHandsYouAStandInNotYourClass() {
    final Class<?> runtimeClass = publishEventUseCase.getClass();
    System.out.println("the class I wrote:       " + PublishEventService.class.getName());
    System.out.println("the class Spring handed: " + runtimeClass.getName());

    // not the class we wrote...
    assertThat(runtimeClass).isNotEqualTo(PublishEventService.class);
    // ...but a generated stand-in wrapped around it (Spring builds it as a
    // subclass, so the original name is still the prefix)
    assertThat(runtimeClass.getName()).contains("$$");
    assertThat(PublishEventService.class).isAssignableFrom(runtimeClass);
  }

  @Test
  void theStandInRefusesBeforeTheMethodBodyEverStarts() {
    // no HTTP request anywhere - just a direct Java call on the bean. The
    // id is random, so IF the body ran it would fail with "event not
    // found". What we actually get proves the refusal happened FIRST.
    final PublishEventCommand command = new PublishEventCommand(UUID.randomUUID());

    // nobody in the pocket at all -> "who are you?" (the method-security
    // twin of the web layer's 401)
    assertThatExceptionOfType(AuthenticationCredentialsNotFoundException.class)
        .isThrownBy(() -> publishEventUseCase.publish(command));

    // a caller in the pocket, but without the one permission that counts
    // -> refused (the twin of 403)
    pocketCallerWithAuthorities("events:read");
    assertThatExceptionOfType(AccessDeniedException.class)
        .isThrownBy(() -> publishEventUseCase.publish(command));

    // the right permission -> the gate opens and the body finally RUNS:
    // it looks up the random id and fails with the business error. That
    // failure is the proof the check passed.
    pocketCallerWithAuthorities("events:publish");
    assertThatExceptionOfType(EventNotFoundException.class)
        .isThrownBy(() -> publishEventUseCase.publish(command));
  }

  @Test
  void aPlainNewObjectHasNoGuardAtAll() {
    // the same class, the same @PreAuthorize on the method - but built by
    // hand, so there is no stand-in in front of it
    final PublishEventService bare = new PublishEventService(repository, publisher, clock);

    // nobody is logged in, and yet the method body RUNS (it reaches the
    // "event not found" business error instead of any security refusal):
    // the annotation alone enforced nothing
    assertThatExceptionOfType(EventNotFoundException.class)
        .isThrownBy(() -> bare.publish(new PublishEventCommand(UUID.randomUUID())));
  }

  // Plant a caller directly into this thread's security pocket - the same
  // pocket the token check fills during a real web request, which is
  // exactly where the stand-in reads from.
  private static void pocketCallerWithAuthorities(final String... authorities) {
    SecurityContextHolder.getContext()
        .setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(
                "test-caller",
                "n/a",
                List.of(authorities).stream().map(SimpleGrantedAuthority::new).toList()));
  }
}
