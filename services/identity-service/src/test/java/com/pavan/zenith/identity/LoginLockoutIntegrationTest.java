package com.pavan.zenith.identity;

import static org.assertj.core.api.Assertions.assertThat;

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
// THE BRAKE, END TO END (Task 2.1, Step 8).
//
// One real story over HTTP: a wrong password starts a one-second lockout -
// and inside that second even the CORRECT password is refused. "Too soon",
// not "wrong" - the brake runs before the password is even looked at. After
// the window passes, the correct password works and wipes the count.
//
// (The doubling math is pinned without any sleeping in LoginAttemptGuardTest;
// this test's one short real wait proves the HTTP wiring.)
// ============================================================================
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LoginLockoutIntegrationTest extends IdentityIntegrationTestBase {

  @LocalServerPort private int port;

  @Test
  void wrongPasswordLocksOutEvenTheRightOne() throws Exception {
    final HttpClient web =
        HttpClient.newBuilder()
            .cookieHandler(new CookieManager())
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    // a wrong password -> rejected, and the 1-second lockout starts
    assertThat(login(web, "totally-wrong")).contains("/login?error");

    // the RIGHT password, immediately -> still rejected: too soon
    assertThat(login(web, "demo-dev-password")).contains("/login?error");

    // after the window, the right password works (and resets the count)
    Thread.sleep(1300);
    assertThat(login(web, "demo-dev-password")).doesNotContain("error");
  }

  // POST the login form (fetching a fresh CSRF token first) and return the
  // redirect target - /login?error on failure, somewhere useful on success.
  private String login(final HttpClient web, final String password) throws Exception {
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
        "username=demo&password="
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
