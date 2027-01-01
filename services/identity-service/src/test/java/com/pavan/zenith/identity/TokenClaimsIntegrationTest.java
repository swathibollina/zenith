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
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

// ============================================================================
// THE DESIGNED CLAIM SET (Task 2.1, Step 6).
//
// These tests pin down WHAT OUR ACCESS TOKENS SAY - the contract every other
// zenith service will code against:
//
//   human token   -> sub, org_id, roles, permissions, scope ... and a
//                    10-minute life (exp - iat = 600 seconds).
//   machine token -> sub + scope only. A service is not a person: no
//                    organization, no roles. Same 10-minute life.
//
// If anyone changes a claim name or the lifetime, a test here goes red -
// which is exactly what we want, because resource servers (Task 2.2) will
// read these exact names out of every request's token.
//
// Since Step 9 the VALUES come from the identity tables (the test base
// seeds demo + organization + role + permissions before every test). The
// third test proves the payoff: grant a hat one more action IN THE
// DATABASE, and the very next token carries it - no restart.
// ============================================================================
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TokenClaimsIntegrationTest extends IdentityIntegrationTestBase {

  private static final String VERIFIER = "test-verifier-0123456789-0123456789-0123456789";
  private static final String CALLBACK = "http://127.0.0.1:9400/callback";

  @LocalServerPort private int port;

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void humanTokenNamesTheOrgTheRolesAndThePermissions() throws Exception {
    // A real login as the demo user (the full browser dance), then redeem
    // the one-time code as the public zenith-web client.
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
    assertThat(reply.statusCode()).isEqualTo(200);

    final JsonNode payload =
        payloadOf(mapper.readTree(reply.body()).get("access_token").asString());

    // Who the caller is, and which organization their data lives under.
    assertThat(payload.get("sub").asString()).isEqualTo("demo");
    assertThat(payload.get("org_id").asString()).isEqualTo("11111111-1111-1111-1111-111111111111");

    // The hats they wear and the exact actions those hats allow.
    assertThat(strings(payload.get("roles"))).containsExactly("USER");
    assertThat(strings(payload.get("permissions"))).containsExactly("events:read", "orders:write");

    // What the client asked for, and the 10-minute life.
    assertThat(strings(payload.get("scope"))).containsExactly("profile");
    assertThat(payload.get("exp").asLong() - payload.get("iat").asLong()).isEqualTo(600);

    // Task 2.2: which services may accept this token.
    assertThat(audience(payload)).containsExactly("catalog-service");
  }

  @Test
  void machineTokenStaysLean() throws Exception {
    final HttpResponse<String> reply =
        postToken("grant_type=client_credentials&scope=internal", "zenith-m2m:dev-m2m-secret");
    assertThat(reply.statusCode()).isEqualTo(200);

    final JsonNode payload =
        payloadOf(mapper.readTree(reply.body()).get("access_token").asString());

    // A machine is not a person: it gets NO organization, NO roles, NO
    // permissions - just its own name and what it may ask for.
    assertThat(payload.get("sub").asString()).isEqualTo("zenith-m2m");
    assertThat(strings(payload.get("scope"))).containsExactly("internal");
    assertThat(payload.has("org_id")).isFalse();
    assertThat(payload.has("roles")).isFalse();
    assertThat(payload.has("permissions")).isFalse();

    // Same 10-minute life as every access token.
    assertThat(payload.get("exp").asLong() - payload.get("iat").asLong()).isEqualTo(600);

    // Lean in HUMAN claims - but a machine token still names its doors
    // (Task 2.2): services call services, and audience is checked there too.
    assertThat(audience(payload)).containsExactly("catalog-service");
  }

  @Test
  void permissionsFollowTheDatabaseWithoutAnyRestart() throws Exception {
    // Step 6 promised: a hat can gain an action with no code change and no
    // redeploy. Permissions live in the database now, so prove it: grant
    // the USER hat one more action, log in again, and the fresh token
    // simply carries it. (Tokens already issued keep their old list until
    // they expire - a token is a snapshot, not a live view.)
    jdbc.update(
        "insert into identity.permissions (id, name) "
            + "values ('44444444-4444-4444-4444-444444444403', 'events:write')");
    jdbc.update(
        "insert into identity.role_permissions (role_id, permission_id) "
            + "values ('33333333-3333-3333-3333-333333333302', "
            + "'44444444-4444-4444-4444-444444444403')");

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
    assertThat(reply.statusCode()).isEqualTo(200);

    final JsonNode payload =
        payloadOf(mapper.readTree(reply.body()).get("access_token").asString());
    assertThat(strings(payload.get("permissions")))
        .containsExactly("events:read", "events:write", "orders:write");
  }

  // ---------------------------------------------------------------- helpers

  // A JWT is header.payload.signature, each part base64. This decodes the
  // middle part - the claims - without any key (signed, not encrypted).
  private JsonNode payloadOf(final String jwt) {
    return mapper.readTree(Base64.getUrlDecoder().decode(jwt.split("\\.")[1]));
  }

  // A JSON array node -> a plain list of its strings, so asserts read well.
  private static List<String> strings(final JsonNode array) {
    final List<String> values = new ArrayList<>();
    array.forEach(node -> values.add(node.asString()));
    return values;
  }

  // The JWT rule for `aud`: ONE audience is written as a plain string,
  // several as an array. This helper accepts both shapes, so the test
  // keeps passing the day a second service joins the list.
  private static List<String> audience(final JsonNode payload) {
    final JsonNode aud = payload.get("aud");
    return aud.isArray() ? strings(aud) : List.of(aud.asString());
  }

  // The login dance, exactly as a browser would do it: fetch the login page
  // (for the CSRF token), log in as demo, ask /oauth2/authorize for a
  // one-time code with a PKCE challenge. Fresh cookies = a fresh login.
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

    // log in as demo - a real database row, seeded by the test base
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
