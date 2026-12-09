package com.pavan.zenith.identity;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.ObjectMapper;

// ============================================================================
// THE DENY-LIST AT WORK (Task 2.1, Step 7).
//
// ADR-0007's accepted weakness: a signed token cannot be un-issued - it
// verifies until its exp passes. The deny-list is the mitigation: logout
// writes the token's id, the token check reads it. These tests prove the
// promise over real HTTP:
//
//   1. a token in perfect health (good signature, ~10 minutes left) is
//      refused right after its owner logs out;
//   2. only THAT token - everyone else's tokens keep working.
// ============================================================================
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ForcedLogoutIntegrationTest extends IdentityIntegrationTestBase {

  @LocalServerPort private int port;

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void aLoggedOutTokenIsRefusedLongBeforeItExpires() throws Exception {
    final String token = freshToken();

    // Proof of life: the protected endpoint accepts the token...
    final HttpResponse<String> before = me(token);
    assertThat(before.statusCode()).isEqualTo(200);
    assertThat(mapper.readTree(before.body()).get("sub").asString()).isEqualTo("zenith-m2m");

    // ...its owner logs out...
    assertThat(logout(token).statusCode()).isEqualTo(204);

    // ...and the SAME token - signature fine, ~10 minutes of life left -
    // is now refused. Only the deny-list can be saying no here.
    assertThat(me(token).statusCode()).isEqualTo(401);
  }

  @Test
  void logoutKillsOnlyThatOneToken() throws Exception {
    final String mine = freshToken();
    final String someoneElses = freshToken();

    assertThat(logout(mine).statusCode()).isEqualTo(204);

    assertThat(me(mine).statusCode()).isEqualTo(401);
    assertThat(me(someoneElses).statusCode()).isEqualTo(200);
  }

  // ---------------------------------------------------------------- helpers

  // One fresh machine token (the shortest road to a valid access token).
  private String freshToken() throws Exception {
    final HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/oauth2/token"))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .header(
                "Authorization",
                "Basic "
                    + Base64.getEncoder()
                        .encodeToString(
                            "zenith-m2m:dev-m2m-secret".getBytes(StandardCharsets.UTF_8)))
            .POST(
                HttpRequest.BodyPublishers.ofString("grant_type=client_credentials&scope=internal"))
            .build();
    final HttpResponse<String> reply =
        HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    assertThat(reply.statusCode()).isEqualTo(200);
    return mapper.readTree(reply.body()).get("access_token").asString();
  }

  private HttpResponse<String> me(final String token) throws Exception {
    return HttpClient.newHttpClient()
        .send(
            HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/me"))
                .header("Authorization", "Bearer " + token)
                .GET()
                .build(),
            HttpResponse.BodyHandlers.ofString());
  }

  private HttpResponse<String> logout(final String token) throws Exception {
    return HttpClient.newHttpClient()
        .send(
            HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/auth/logout"))
                .header("Authorization", "Bearer " + token)
                .POST(HttpRequest.BodyPublishers.noBody())
                .build(),
            HttpResponse.BodyHandlers.ofString());
  }
}
