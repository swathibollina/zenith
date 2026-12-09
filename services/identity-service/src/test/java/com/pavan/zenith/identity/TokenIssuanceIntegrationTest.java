package com.pavan.zenith.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

// ============================================================================
// THE AUTHORIZATION SERVER'S FIRST REAL PROOF (Task 2.1, Step 2).
//
// client_credentials is the machine flow: no human, no browser - a service
// presents its own id and secret and receives a signed token. This test does
// exactly what a calling service will do, over real HTTP against the real
// running server (and the real database underneath, via the harness):
//
//   1. POST /oauth2/token with the client's id+secret  -> a JWT comes back;
//   2. take the JWT apart (it is three base64 pieces separated by dots:
//      header.payload.signature) and check what it says;
//   3. try the same with a WRONG secret -> refused, no token.
//
// Note what the decode step proves about JWTs: this test reads every claim
// WITHOUT ANY KEY. A JWT is signed, not encrypted - readable by anyone,
// alterable by no one. That is why nothing secret may ever ride in one.
// ============================================================================
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TokenIssuanceIntegrationTest extends IdentityIntegrationTestBase {

  @LocalServerPort private int port;

  @Test
  void machineClientGetsASignedJwtWithTheExpectedClaims() {
    final RestClient http = RestClient.create("http://localhost:" + port);

    // Exactly the curl from the checkpoint: basic auth = client id + secret,
    // form body = the grant type and the scope being requested.
    final JsonNode reply =
        http.post()
            .uri("/oauth2/token")
            .headers(headers -> headers.setBasicAuth("zenith-m2m", "dev-m2m-secret"))
            .contentType(MediaType.APPLICATION_FORM_URLENCODED)
            .body("grant_type=client_credentials&scope=internal")
            .retrieve()
            .body(JsonNode.class);

    assertThat(reply.get("token_type").asString()).isEqualTo("Bearer");
    assertThat(reply.get("expires_in").asInt()).isBetween(550, 600); // 10-minute life (Step 6)

    // The token: header.payload.signature. Decode the two readable parts.
    final String[] parts = reply.get("access_token").asString().split("\\.");
    assertThat(parts).hasSize(3);
    final ObjectMapper mapper = new ObjectMapper();
    final JsonNode header = mapper.readTree(Base64.getUrlDecoder().decode(parts[0]));
    final JsonNode payload = mapper.readTree(Base64.getUrlDecoder().decode(parts[1]));

    // RS256 = signed with a private key, verified with the published public
    // one; kid names which key, so rotation (Step 5) can work at all.
    assertThat(header.get("alg").asString()).isEqualTo("RS256");
    assertThat(header.has("kid")).isTrue();

    // The claims: who (the client itself - no user in this flow), what it
    // may ask for, who issued it, and a short life.
    assertThat(payload.get("sub").asString()).isEqualTo("zenith-m2m");
    assertThat(payload.get("scope").get(0).asString()).isEqualTo("internal");
    assertThat(payload.get("iss").asString()).contains("localhost");
    assertThat(payload.get("exp").asLong() - payload.get("iat").asLong()).isEqualTo(600);
  }

  @Test
  void wrongClientSecretGetsNoToken() {
    final RestClient http = RestClient.create("http://localhost:" + port);

    assertThatThrownBy(() ->
            http.post()
                .uri("/oauth2/token")
                .headers(headers -> headers.setBasicAuth("zenith-m2m", "wrong-secret"))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body("grant_type=client_credentials")
                .retrieve()
                .toBodilessEntity())
        .isInstanceOf(HttpClientErrorException.Unauthorized.class);
  }

  // Step 4: the kid inside every token must name a key that is really
  // published at /oauth2/jwks - otherwise no other service could ever check
  // the signature. This holds for the keystore key AND the fallback key.
  @Test
  void tokenKidMatchesThePublishedJwksKey() {
    final RestClient http = RestClient.create("http://localhost:" + port);

    final JsonNode reply =
        http.post()
            .uri("/oauth2/token")
            .headers(headers -> headers.setBasicAuth("zenith-m2m", "dev-m2m-secret"))
            .contentType(MediaType.APPLICATION_FORM_URLENCODED)
            .body("grant_type=client_credentials&scope=internal")
            .retrieve()
            .body(JsonNode.class);
    final String tokenKid =
        new ObjectMapper()
            .readTree(
                Base64.getUrlDecoder().decode(reply.get("access_token").asString().split("\\.")[0]))
            .get("kid")
            .asString();

    final JsonNode jwks = http.get().uri("/oauth2/jwks").retrieve().body(JsonNode.class);
    assertThat(jwks.get("keys").get(0).get("kid").asString()).isEqualTo(tokenKid);
  }

  // The human flow's safety rule (Step 2, flow two): the zenith-web client is
  // PUBLIC (it has no secret), so PKCE is mandatory - every authorize request
  // MUST carry a code_challenge (the hash of a fresh secret the real client
  // invented). This test asks for a code WITHOUT one and expects refusal.
  //
  // Plain RestClient would chase the 302 redirect to the (dead) callback
  // address and blow up, so this test uses Java's own HttpClient told to
  // NEVER follow redirects - it just hands back the 302 to inspect.
  @Test
  void humanClientIsRefusedWithoutPkceChallenge() throws Exception {
    final HttpClient noRedirects =
        HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

    final HttpResponse<Void> reply =
        noRedirects.send(
            HttpRequest.newBuilder(
                    URI.create(
                        "http://localhost:"
                            + port
                            + "/oauth2/authorize?response_type=code&client_id=zenith-web"
                            + "&redirect_uri=http://127.0.0.1:9400/callback&scope=profile"))
                .GET()
                .build(),
            HttpResponse.BodyHandlers.discarding());

    // Refusal arrives AS a redirect: the server bounces the browser back to
    // the client's callback address with error details in the URL instead
    // of a code. The missing piece is named outright: code_challenge.
    assertThat(reply.statusCode()).isEqualTo(302);
    final String location = reply.headers().firstValue("Location").orElseThrow();
    assertThat(location).contains("error=invalid_request").contains("code_challenge");
  }
}
