package com.pavan.zenith.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.pavan.zenith.testing.integration.PostgresIntegrationTest;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

// ============================================================================
// THE OPENAPI SNAPSHOT TEST (the first of Task 1.9's two deferred checks).
//
// The API's published contract - every path, parameter, status code and
// response shape - is generated from the code by springdoc and served at
// /v3/api-docs. That is convenient and dangerous at once: rename one field
// in a response record and the contract changes WITH NO TEST GOING RED,
// because the docs regenerate to match. Clients break; the build stays
// green.
//
// This test closes that hole with a SNAPSHOT: the blessed contract lives in
// git at contracts/openapi/catalog-v1.json, and every build compares the
// LIVE contract against it. Any difference fails the build - so the
// contract can only change when a human changes the snapshot ON PURPOSE, in
// a commit a reviewer can read.
//
// Deliberate changes are blessed like this:
//
//   mvn -pl services/catalog-service test \
//       -Dtest=OpenApiContractTest -Dcontract.update=true
//
// which rewrites the snapshot from the live application - then `git diff`
// shows exactly what the API change looks like to clients, and that diff
// gets reviewed and committed like any other code.
//
// One normalization: the generated document carries a "servers" entry with
// the port the app happens to run on - a random one under test. It is
// environment noise, not contract, so both sides drop it before comparing.
// ============================================================================
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OpenApiContractTest extends PostgresIntegrationTest {

  // Path from this module's working directory (services/catalog-service)
  // up to the repository root, where the contract lives with the other
  // cross-service artifacts.
  private static final Path SNAPSHOT =
      Path.of("..", "..", "contracts", "openapi", "catalog-v1.json").normalize();

  @LocalServerPort private int port;

  @Test
  void liveApiMatchesTheCommittedContract() throws IOException {
    // Ask the RUNNING application for its real, current contract.
    final String liveJson =
        RestClient.create("http://localhost:" + port)
            .get()
            .uri("/v3/api-docs")
            .retrieve()
            .body(String.class);

    final ObjectMapper mapper = new ObjectMapper();
    final ObjectNode live = (ObjectNode) mapper.readTree(liveJson);
    live.remove("servers"); // random test port = noise, not contract

    // The blessing path (see header): rewrite the snapshot and stop.
    if (Boolean.getBoolean("contract.update")) {
      Files.createDirectories(SNAPSHOT.getParent());
      Files.writeString(
          SNAPSHOT, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(live) + "\n");
      return;
    }

    assertThat(Files.exists(SNAPSHOT))
        .withFailMessage(
            "No contract snapshot at %s - generate the first one with"
                + " -Dcontract.update=true, review it, commit it.",
            SNAPSHOT)
        .isTrue();

    final JsonNode blessed = mapper.readTree(Files.readString(SNAPSHOT));
    ((ObjectNode) blessed).remove("servers"); // tolerate older snapshots

    // JsonNode equality compares STRUCTURE: object key order and formatting
    // do not matter, real differences (a renamed field, a new path, a
    // changed status code) do. On mismatch, the live contract is parked in
    // target/ so the two files can be diffed side by side.
    if (!live.equals(blessed)) {
      final Path parked = Path.of("target", "openapi-live.json");
      Files.writeString(
          parked, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(live) + "\n");
      assertThat(live)
          .withFailMessage(
              "The live API no longer matches the committed contract (%s)."
                  + " The live version is parked at %s - diff the two."
                  + " If the change is DELIBERATE, bless it:"
                  + " mvn -pl services/catalog-service test -Dtest=OpenApiContractTest"
                  + " -Dcontract.update=true - then review the git diff and commit.",
              SNAPSHOT, parked)
          .isEqualTo(blessed);
    }
  }
}
