package com.pavan.zenith.identity.config;

import com.pavan.zenith.identity.adapter.out.persistence.ApiKeyVault;
import com.pavan.zenith.identity.adapter.out.persistence.IdentityDirectory;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.oauth2.server.authorization.OAuth2AuthorizationServerConfigurer;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.server.authorization.InMemoryOAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.client.InMemoryRegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.security.oauth2.server.authorization.web.authentication.OAuth2AccessTokenResponseAuthenticationSuccessHandler;
import org.springframework.security.oauth2.server.authorization.web.authentication.OAuth2ErrorAuthenticationFailureHandler;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationFailureHandler;
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher;

// ============================================================================
// THE AUTHORIZATION SERVER'S SECURITY SETUP (Task 2.1, Steps 2-3).
//
// Spring Security thinks in FILTER CHAINS: ordered lists of checks a request
// passes through before any controller. A request is matched to exactly ONE
// chain - the first whose matcher accepts it. We declare two:
//
//   chain 1 (order 1): ONLY the OAuth2 endpoints the authorization-server
//            library brings (/oauth2/token, /oauth2/jwks, /oauth2/authorize,
//            ...). The library configures their protection itself.
//   chain 2 (order 2): everything else. Health stays open for the probes;
//            the rest requires authentication.
//
// WHY THE SIGNED TOKENS WORK AT ALL TODAY: we define no signing key here.
// Spring Boot's auto-configuration sees none and generates a THROWAWAY RSA
// key pair at every startup - fine for a first token, useless for real life
// (every restart breaks every outstanding token, and nobody else can pin our
// key). Step 4 replaces it with a real key pair from a keystore file and
// publishes the public half; Step 5 rotates it.
// ============================================================================
@Configuration
public class AuthorizationServerConfig {

  // Chain 1: the OAuth2 endpoints. OAuth2AuthorizationServerConfigurer knows
  // every endpoint the library serves; its endpointsMatcher routes exactly
  // those paths - and no others - into this chain.
  //
  // Step 3 adds two hooks on the token endpoint. They wrap the library's
  // normal success/error replies with one extra step each, so the
  // RefreshTokenReuseGuard can watch every token request:
  //   success -> remember which refresh token was just swapped out
  //   failure -> if a swapped-out token was replayed, kill its session family
  @Bean
  @Order(1)
  SecurityFilterChain authorizationServerChain(
      final HttpSecurity http, final RefreshTokenReuseGuard guard) throws Exception {
    final OAuth2AuthorizationServerConfigurer authorizationServer =
        new OAuth2AuthorizationServerConfigurer();
    final OAuth2AccessTokenResponseAuthenticationSuccessHandler defaultSuccess =
        new OAuth2AccessTokenResponseAuthenticationSuccessHandler();
    final OAuth2ErrorAuthenticationFailureHandler defaultFailure =
        new OAuth2ErrorAuthenticationFailureHandler();

    http.securityMatcher(authorizationServer.getEndpointsMatcher())
        .with(
            authorizationServer,
            server ->
                server.tokenEndpoint(token ->
                    token
                        .accessTokenResponseHandler((request, response, authentication) -> {
                          guard.afterTokenResponse(request, authentication);
                          defaultSuccess.onAuthenticationSuccess(request, response, authentication);
                        })
                        .errorResponseHandler((request, response, exception) -> {
                          guard.beforeErrorResponse(request);
                          defaultFailure.onAuthenticationFailure(request, response, exception);
                        })))
        // Every OAuth2 endpoint demands a signed-in caller. Without this
        // line a not-signed-in request falls straight through to the OAuth2
        // machinery, which rejects it with a bare error - it never gets the
        // chance to be sent to the login page.
        .authorizeHttpRequests(requests -> requests.anyRequest().authenticated())
        // A human arriving at /oauth2/authorize without being logged in is
        // SENT TO THE LOGIN PAGE (a browser speaks text/html, so this entry
        // point matches it); a machine gets the plain 401 it can parse.
        .exceptionHandling(exceptions ->
            exceptions.defaultAuthenticationEntryPointFor(
                new LoginUrlAuthenticationEntryPoint("/login"),
                new MediaTypeRequestMatcher(MediaType.TEXT_HTML)));
    return http.build();
  }

  // Chain 2: the rest of the service. The health probe must answer without
  // credentials (it is how `make smoke`-style checks and orchestrators ask
  // "alive?"); everything else needs an authenticated caller.
  @Bean
  @Order(2)
  SecurityFilterChain defaultChain(final HttpSecurity http, final LoginAttemptGuard guard)
      throws Exception {
    http.authorizeHttpRequests(requests ->
            requests.requestMatchers("/actuator/health").permitAll().anyRequest().authenticated())
        // The login page itself: Spring Security's built-in username/password
        // form at /login. Good enough until a real UI exists; the
        // authorization_code flow only needs SOME way for a human to sign in.
        // Step 8 hooks the brute-force brake into both outcomes of a login.
        .formLogin(
            form -> form.successHandler(loginSuccess(guard)).failureHandler(loginFailure(guard)))
        // Step 7: this service now also ACCEPTS its own access tokens, the
        // way every zenith service will in Task 2.2. A request may carry
        // "Authorization: Bearer <token>"; the JwtDecoder bean (JwtKeyConfig)
        // checks the signature, the timestamps - and the deny-list.
        .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()))
        // CSRF protection exists for COOKIE logins: a browser attaches
        // cookies by itself, so a foreign page can fire a request that
        // arrives already-authenticated. A bearer token travels in a header
        // the caller sets BY HAND, so that attack cannot happen - the
        // token-only /auth/* endpoints opt out of the cookie defense.
        .csrf(csrf -> csrf.ignoringRequestMatchers("/auth/**"));
    return http.build();
  }

  // The default success behavior (continue to the page the user originally
  // wanted) plus one extra move: a correct login wipes the failure count.
  private static AuthenticationSuccessHandler loginSuccess(final LoginAttemptGuard guard) {
    final SavedRequestAwareAuthenticationSuccessHandler defaultSuccess =
        new SavedRequestAwareAuthenticationSuccessHandler();
    return (request, response, authentication) -> {
      guard.reset(authentication.getName());
      defaultSuccess.onAuthenticationSuccess(request, response, authentication);
    };
  }

  // The default failure behavior (back to /login?error) plus: a WRONG
  // password feeds the backoff. Only a wrong password - a "too soon"
  // refusal (LockedException, arriving wrapped) must NOT count, otherwise
  // hammering a username would extend its lock forever.
  private static AuthenticationFailureHandler loginFailure(final LoginAttemptGuard guard) {
    final SimpleUrlAuthenticationFailureHandler defaultFailure =
        new SimpleUrlAuthenticationFailureHandler("/login?error");
    return (request, response, exception) -> {
      if (exception instanceof BadCredentialsException) {
        guard.recordFailure(request.getParameter("username"));
      }
      defaultFailure.onAuthenticationFailure(request, response, exception);
    };
  }

  // The server's memory of every login it has granted tokens for (the
  // library calls one granted login an "authorization"). The reuse guard
  // needs to reach into it, so we declare it as a bean instead of letting
  // the library create one silently. In-memory: restart = everyone out.
  @Bean
  OAuth2AuthorizationService authorizationService() {
    return new InMemoryOAuth2AuthorizationService();
  }

  // Watches the token endpoint for replays of already-swapped refresh
  // tokens. See the class itself for the full story.
  @Bean
  RefreshTokenReuseGuard refreshTokenReuseGuard(
      final OAuth2AuthorizationService authorizationService) {
    return new RefreshTokenReuseGuard(authorizationService);
  }

  // Step 7's deny-list: the logout endpoint writes a token id in, the token
  // checker (the JwtDecoder in JwtKeyConfig) refuses any id it finds there.
  // See the class itself for the full story.
  @Bean
  TokenDenyList tokenDenyList() {
    return new TokenDenyList();
  }

  // The list of programs allowed to ask this server for tokens. In-memory
  // for now (moving CLIENTS into the database is a later task - Step 9
  // moved USERS there).
  //
  //   clientSecret "{noop}..."  - the {noop} marker means "stored as plain
  //       text". USER passwords are Argon2id-hashed since Step 8; these
  //       CLIENT secrets keep the marker until clients move into the
  //       database (hashed then too). The values are local-dev fakes,
  //       same policy as every secret in this repo.
  @Bean
  RegisteredClientRepository registeredClientRepository() {
    // The BROWSER client (Step 2): authorization_code with PKCE.
    //
    //   PUBLIC client - it runs where users can see it (a browser app, a
    //       phone app), so it CANNOT keep a secret; authentication method
    //       NONE means "no client secret exists". What protects the flow
    //       instead is PKCE, and requireProofKey(true) makes it mandatory:
    //       the client invents a fresh random secret per login (the
    //       verifier), sends only its HASH up front (the challenge), and
    //       reveals the verifier when redeeming the code. A thief who
    //       steals the one-time code cannot produce the verifier, so the
    //       code alone is worthless.
    //   redirectUri - the ONLY address the one-time code may be sent to;
    //       exact string match, no wildcards.
    //   NO refresh tokens here (Step 3 finding): the server refuses to give
    //       refresh tokens to a client with no secret. A refresh token is a
    //       long-lived key to the account - too dangerous to store where
    //       any browser script can read it.
    final RegisteredClient browserClient =
        RegisteredClient.withId(UUID.randomUUID().toString())
            .clientId("zenith-web")
            .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .redirectUri("http://127.0.0.1:9400/callback")
            .scope("profile")
            .clientSettings(ClientSettings.builder().requireProofKey(true).build())
            // Step 6: access tokens live 10 minutes. A signed token cannot be
            // taken back - it only dies at exp - so its lifetime IS how long a
            // stolen or stale token keeps working. Ten minutes is the chosen
            // balance: short enough to limit damage, long enough that clients
            // are not refreshing all the time.
            .tokenSettings(
                TokenSettings.builder().accessTokenTimeToLive(Duration.ofMinutes(10)).build())
            .build();

    // The WEB-APP-WITH-A-BACKEND client (Step 3). Real web apps keep a
    // server-side half (often called a BFF - "backend for frontend"). That
    // half runs on OUR machines, so it CAN hold a secret - and therefore
    // may hold refresh tokens.
    //
    //   reuseRefreshTokens(false) = ROTATION: every refresh swaps the
    //       refresh token for a new one; the used one stops working. At any
    //       moment exactly one refresh token per login exists.
    //   PKCE stays required: it also pins the token request to whoever
    //       started the login, one more lock on top of the secret.
    final RegisteredClient webAppClient =
        RegisteredClient.withId(UUID.randomUUID().toString())
            .clientId("zenith-bff")
            .clientSecret("{noop}dev-bff-secret")
            .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
            .redirectUri("http://127.0.0.1:9400/callback")
            .scope("profile")
            .clientSettings(ClientSettings.builder().requireProofKey(true).build())
            .tokenSettings(
                TokenSettings.builder()
                    .reuseRefreshTokens(false)
                    .accessTokenTimeToLive(Duration.ofMinutes(10)) // Step 6
                    .build())
            .build();

    // The MACHINE client (Step 2): client_credentials, for service-to-
    // service calls - no human, no browser, no refresh token needed (it can
    // always ask again with its own secret).
    final RegisteredClient machineClient =
        RegisteredClient.withId(UUID.randomUUID().toString())
            .clientId("zenith-m2m")
            .clientSecret("{noop}dev-m2m-secret")
            .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
            .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
            .scope("internal")
            // Step 6: machine tokens get the same 10-minute life.
            .tokenSettings(
                TokenSettings.builder().accessTokenTimeToLive(Duration.ofMinutes(10)).build())
            .build();

    return new InMemoryRegisteredClientRepository(browserClient, webAppClient, machineClient);
  }

  // Step 8's brute-force brake, shared by the login handlers above and the
  // user lookup below. Clock.systemUTC() is real time; tests hand the guard
  // a clock they can move instead of sleeping.
  @Bean
  LoginAttemptGuard loginAttemptGuard() {
    return new LoginAttemptGuard(Clock.systemUTC());
  }

  // The door to the identity tables (Step 9), shared by the login lookup
  // below and the token-claims hook (TokenClaimsConfig).
  @Bean
  IdentityDirectory identityDirectory(final JdbcTemplate jdbc) {
    return new IdentityDirectory(jdbc);
  }

  // The partner-key desk: issues long-lived API keys (stored only as
  // hashes) and verifies incoming ones by prefix lookup plus hash check.
  // Real time here; tests that need expiry hand in dates, not fake clocks.
  @Bean
  ApiKeyVault apiKeyVault(final JdbcTemplate jdbc) {
    return new ApiKeyVault(jdbc, Clock.systemUTC());
  }

  // Who can log in at the form - answered by the DATABASE since Step 9:
  // the users table holds the Argon2id hash (no plain-text password exists
  // anywhere any more), memberships and roles give the hats. Locally the
  // rows come from the local-profile seed (admin, demo); real environments
  // create users properly and never see the seed.
  //
  //   - the guard still runs BEFORE the lookup: inside a lockout window
  //     even the correct password is refused - "too soon", not "wrong".
  //   - an unknown username throws UsernameNotFoundException, which Spring
  //     deliberately reports exactly like a wrong password, so the login
  //     page never reveals which usernames exist.
  //   - enabled=false refuses login even with the right password: a parked
  //     account (say, someone left the company) stays parked.
  @Bean
  UserDetailsService users(final IdentityDirectory directory, final LoginAttemptGuard guard) {
    return username -> {
      guard.checkAllowed(username);
      final IdentityDirectory.StoredUser user =
          directory
              .findUser(username)
              .orElseThrow(() -> new UsernameNotFoundException("unknown user"));
      return User.withUsername(user.username())
          .password(user.passwordHash())
          .roles(directory.rolesOf(username).toArray(String[]::new))
          .disabled(!user.enabled())
          .build();
    };
  }
}
