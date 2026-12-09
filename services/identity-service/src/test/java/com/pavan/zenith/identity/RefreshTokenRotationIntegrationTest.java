package com.pavan.zenith.identity;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

// ============================================================================
// REFRESH TOKENS: ROTATION AND REUSE DETECTION (Task 2.1, Step 3).
//
// Each test here plays a real client, over real HTTP, through the real login:
// fetch the login page, log in as demo, get a one-time code (with PKCE),
// redeem it. The helper at the bottom does that dance; the tests then poke at
// the refresh behavior:
//
//   1. a client with no secret gets NO refresh token at all;
//   2. using a refresh token swaps it for a new one (rotation);
//   3. replaying the old one kills the whole session family - even the
//      newest, still-unused refresh token stops working (global sign-out).
// ============================================================================
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RefreshTokenRotationIntegrationTest extends IdentityIntegrationTestBase {

  private static final String VERIFIER = "test-verifier-0123456789-0123456789-0123456789";
  private static final String CALLBACK = "http://127.0.0.1:9400/callback";

  @LocalServerPort private int port;

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void browserClientWithoutASecretGetsNoRefreshToken() throws Exception {
    // zenith-web is public (no secret), so it authenticates the token call
    // with its client_id + the PKCE verifier only.
    final String code = loginAndGetCode("zenith-web");
    final HttpResponse<String> reply =
        postToken(
            "grant_type=authorization_code&code="
                + code
                + "&redirect_uri="
                + CALLBACK
                + "&code_verifier="
                + VERIFIER
                + "&client_id=zenith-web",
            null);

    final JsonNode tokens = mapper.readTree(reply.body());
    assertThat(tokens.has("access_token")).isTrue();
    // The safety rule this test pins: no secret, no refresh token.
    assertThat(tokens.has("refresh_token")).isFalse();
  }

  @Test
  void refreshSwapsTheRefreshTokenForANewOne() throws Exception {
    final JsonNode first = loginAsWebApp();
    final String rt1 = first.get("refresh_token").asString();

    final JsonNode second = refresh(rt1);
    assertThat(second.has("access_token")).isTrue();
    // Rotation: the reply carries a NEW refresh token, not the one we sent.
    assertThat(second.get("refresh_token").asString()).isNotEqualTo(rt1);
  }

  @Test
  void replayingAnOldRefreshTokenKillsTheWholeFamily() throws Exception {
    final JsonNode first = loginAsWebApp();
    final String rt1 = first.get("refresh_token").asString();
    final String rt2 = refresh(rt1).get("refresh_token").asString();

    // The thief replays the already-swapped token: refused...
    final HttpResponse<String> replay =
        postToken("grant_type=refresh_token&refresh_token=" + rt1, "zenith-bff:dev-bff-secret");
    assertThat(replay.statusCode()).isEqualTo(400);
    assertThat(mapper.readTree(replay.body()).get("error").asString()).isEqualTo("invalid_grant");

    // ...and the CURRENT token is now dead too. Replay = proof of theft,
    // and since the server cannot tell thief from owner, both lose: the
    // whole family is revoked and the human must log in again.
    final HttpResponse<String> current =
        postToken("grant_type=refresh_token&refresh_token=" + rt2, "zenith-bff:dev-bff-secret");
    assertThat(current.statusCode()).isEqualTo(400);
    assertThat(mapper.readTree(current.body()).get("error").asString()).isEqualTo("invalid_grant");
  }

  // ---------------------------------------------------------------- helpers

  // The full human login as the zenith-bff client, returning the token JSON
  // (access_token + refresh_token).
  private JsonNode loginAsWebApp() throws Exception {
    final String code = loginAndGetCode("zenith-bff");
    final HttpResponse<String> reply =
        postToken(
            "grant_type=authorization_code&code="
                + code
                + "&redirect_uri="
                + CALLBACK
                + "&code_verifier="
                + VERIFIER,
            "zenith-bff:dev-bff-secret");
    assertThat(reply.statusCode()).isEqualTo(200);
    return mapper.readTree(reply.body());
  }

  private JsonNode refresh(final String refreshToken) throws Exception {
    final HttpResponse<String> reply =
        postToken(
            "grant_type=refresh_token&refresh_token=" + refreshToken, "zenith-bff:dev-bff-secret");
    assertThat(reply.statusCode()).isEqualTo(200);
    return mapper.readTree(reply.body());
  }

  // The login dance, exactly as a browser would do it: fetch the login page
  // (for the CSRF token), log in as demo, ask /oauth2/authorize for a
  // one-time code with a PKCE challenge. Fresh cookies per call = a fresh
  // login per test.
  private String loginAndGetCode(final String clientId) throws Exception {
    final HttpClient web =
        HttpClient.newBuilder()
            .cookieHandler(new CookieManager())
            .followRedirects(HttpClient.Redirect.NEVER) // we READ the 302s ourselves
            .build();
    final String base = "http://localhost:" + port;

    // the login form carries a hidden CSRF token - pull it out of the HTML
    final String loginPage =
        web.send(get(base + "/login"), HttpResponse.BodyHandlers.ofString()).body();
    final Matcher csrf =
        Pattern.compile("name=\"_csrf\"[^>]*value=\"([^\"]+)\"").matcher(loginPage);
    assertThat(csrf.find()).isTrue();

    // log in as the in-memory demo user
    final String form =
        "username=demo&password=demo-dev-password&_csrf="
            + URLEncoder.encode(csrf.group(1), StandardCharsets.UTF_8);
    final HttpResponse<Void> login =
        web.send(
            HttpRequest.newBuilder(URI.create(base + "/login"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", "text/html")
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build(),
            HttpResponse.BodyHandlers.discarding());
    assertThat(login.statusCode()).isEqualTo(302);

    // ask for the one-time code; the challenge is the SHA-256 of the verifier
    final String challenge =
        Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(
                MessageDigest.getInstance("SHA-256")
                    .digest(VERIFIER.getBytes(StandardCharsets.UTF_8)));
    final HttpResponse<Void> authorize =
        web.send(
            get(
                base
                    + "/oauth2/authorize?response_type=code&client_id="
                    + clientId
                    + "&redirect_uri="
                    + CALLBACK
                    + "&scope=profile&code_challenge="
                    + challenge
                    + "&code_challenge_method=S256"),
            HttpResponse.BodyHandlers.discarding());
    assertThat(authorize.statusCode()).isEqualTo(302);
    final String location = authorize.headers().firstValue("Location").orElseThrow();
    final Matcher code = Pattern.compile("code=([^&]+)").matcher(location);
    assertThat(code.find()).withFailMessage("no code in redirect: %s", location).isTrue();
    return code.group(1);
  }

  private HttpRequest get(final String url) {
    return HttpRequest.newBuilder(URI.create(url)).header("Accept", "text/html").GET().build();
  }

  // One POST to /oauth2/token. basicAuth = "id:secret" for clients that have
  // a secret, null for public clients (they identify via body parameters).
  private HttpResponse<String> postToken(final String body, final String basicAuth)
      throws Exception {
    final HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/oauth2/token"))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(body));
    if (basicAuth != null) {
      request.header(
          "Authorization",
          "Basic "
              + Base64.getEncoder().encodeToString(basicAuth.getBytes(StandardCharsets.UTF_8)));
    }
    return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
  }
}
