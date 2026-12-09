package com.pavan.zenith.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.pavan.zenith.identity.config.PasswordConfig;
import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

// ============================================================================
// THE LOGIN READS THE DATABASE (Task 2.1, Step 9 part 2).
//
// Three proofs over real HTTP:
//
//   1. a user that exists ONLY as a database row (inserted by the test,
//      never mentioned in any code) can log in - so the lookup really goes
//      to the users table, not to anything in memory;
//   2. enabled=false shuts the door even for the correct password - a
//      parked account stays parked;
//   3. an unknown username is refused EXACTLY like a wrong password - the
//      login page must not leak which usernames exist.
//
// Each test uses its own throwaway username. That is deliberate: the Step 8
// lockout guard counts failures per username in APPLICATION memory, which
// the database wipe between tests does not touch. Private names mean no
// test can leave a lock behind for another.
// ============================================================================
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DatabaseLoginIntegrationTest extends IdentityIntegrationTestBase {

  // one slow Argon2id computation, shared by all three tests
  private static final String TEST_HASH =
      new PasswordConfig().passwordEncoder().encode("row-only-password");

  @LocalServerPort private int port;

  @Test
  void aUserThatExistsOnlyAsADatabaseRowCanLogIn() throws Exception {
    // 'river' appears in no code and no seed - only in this INSERT. If the
    // login succeeds, the service must have read the database.
    jdbc.update(
        "insert into identity.users (id, username, password_hash) "
            + "values ('aaaaaaaa-0000-0000-0000-000000000011', 'river', ?)",
        TEST_HASH);

    assertThat(login(freshBrowser(), "river", "row-only-password")).doesNotContain("error");
  }

  @Test
  void aDisabledUserIsRefusedEvenWithTheRightPassword() throws Exception {
    jdbc.update(
        "insert into identity.users (id, username, password_hash, enabled) "
            + "values ('aaaaaaaa-0000-0000-0000-000000000012', 'parked', ?, false)",
        TEST_HASH);

    assertThat(login(freshBrowser(), "parked", "row-only-password")).contains("/login?error");
  }

  @Test
  void anUnknownNameFailsExactlyLikeAWrongPassword() throws Exception {
    jdbc.update(
        "insert into identity.users (id, username, password_hash) "
            + "values ('aaaaaaaa-0000-0000-0000-000000000013', 'marsh', ?)",
        TEST_HASH);

    // same refusal, same redirect - nothing tells the two cases apart
    final String unknownName = login(freshBrowser(), "ghost", "whatever-password");
    final String wrongPassword = login(freshBrowser(), "marsh", "wrong-password");
    assertThat(unknownName).contains("/login?error").isEqualTo(wrongPassword);
  }

  // ---------------------------------------------------------------- helpers

  private static HttpClient freshBrowser() {
    return HttpClient.newBuilder()
        .cookieHandler(new CookieManager())
        .followRedirects(HttpClient.Redirect.NEVER)
        .build();
  }

  // POST the login form (fetching a fresh CSRF token first) and return the
  // redirect target - /login?error on failure, somewhere useful on success.
  private String login(final HttpClient web, final String username, final String password)
      throws Exception {
    final String base = "http://localhost:" + port;
    final String loginPage =
        web.send(
                HttpRequest.newBuilder(URI.create(base + "/login"))
                    .header("Accept", "text/html")
                    .GET()
                    .build(),
                HttpResponse.BodyHandlers.ofString())
            .body();
    final Matcher csrf =
        Pattern.compile("name=\"_csrf\"[^>]*value=\"([^\"]+)\"").matcher(loginPage);
    assertThat(csrf.find()).isTrue();

    final String form =
        "username="
            + URLEncoder.encode(username, StandardCharsets.UTF_8)
            + "&password="
            + URLEncoder.encode(password, StandardCharsets.UTF_8)
            + "&_csrf="
            + URLEncoder.encode(csrf.group(1), StandardCharsets.UTF_8);
    final HttpResponse<Void> reply =
        web.send(
            HttpRequest.newBuilder(URI.create(base + "/login"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", "text/html")
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build(),
            HttpResponse.BodyHandlers.discarding());
    assertThat(reply.statusCode()).isEqualTo(302);
    return reply.headers().firstValue("Location").orElseThrow();
  }
}
