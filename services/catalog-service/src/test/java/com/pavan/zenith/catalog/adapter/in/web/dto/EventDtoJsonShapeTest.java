package com.pavan.zenith.catalog.adapter.in.web.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

// Proof of what a DTO is: exactly the shape of the JSON on the wire.
// Jackson 3 (the JSON library Spring Boot 4 ships) understands records and
// java.time out of the box: time values travel as ISO-8601 text.
class EventDtoJsonShapeTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void createRequestIsReadStraightFromClientJson() throws Exception {
    String json =
        """
        {
          "title": "Aurora Nights",
          "venueTimezone": "Asia/Kolkata",
          "startsAt": "2027-03-01T12:00:00Z",
          "endsAt": "2027-03-01T15:00:00Z",
          "salesStartAt": "2027-01-01T00:00:00Z"
        }
        """;

    CreateEventRequest request = mapper.readValue(json, CreateEventRequest.class);

    assertEquals("Aurora Nights", request.title());
    assertEquals("Asia/Kolkata", request.venueTimezone());
    assertEquals(Instant.parse("2027-03-01T12:00:00Z"), request.startsAt());
    assertEquals(Instant.parse("2027-03-01T15:00:00Z"), request.endsAt());
    assertEquals(Instant.parse("2027-01-01T00:00:00Z"), request.salesStartAt());
  }

  @Test
  void updateRequestReadsTheSameWay() throws Exception {
    String json =
        """
        {
          "title": "Aurora Nights - Extended",
          "venueTimezone": "Asia/Kolkata",
          "startsAt": "2027-03-02T12:00:00Z",
          "endsAt": "2027-03-02T15:00:00Z",
          "salesStartAt": "2027-01-01T00:00:00Z"
        }
        """;

    UpdateEventRequest request = mapper.readValue(json, UpdateEventRequest.class);

    assertEquals("Aurora Nights - Extended", request.title());
    assertEquals(Instant.parse("2027-03-02T12:00:00Z"), request.startsAt());
  }

  @Test
  void responseBecomesExactlyTheJsonClientsWerePromised() throws Exception {
    EventResponse response =
        new EventResponse(
            UUID.fromString("7e57d004-2b97-0e7a-b45f-5387367791cd"),
            "Aurora Nights",
            "DRAFT",
            "Asia/Kolkata",
            Instant.parse("2027-03-01T12:00:00Z"),
            Instant.parse("2027-03-01T15:00:00Z"),
            Instant.parse("2027-01-01T00:00:00Z"),
            List.of(new PriceTierResponse("GOLD", new BigDecimal("1500.00"), "INR")));

    String body = mapper.writeValueAsString(response);
    JsonNode json = mapper.readTree(body);

    assertEquals("7e57d004-2b97-0e7a-b45f-5387367791cd", json.get("id").asText());
    assertEquals("Aurora Nights", json.get("title").asText());
    assertEquals("DRAFT", json.get("status").asText());
    assertEquals("2027-03-01T12:00:00Z", json.get("startsAt").asText());
    assertEquals("GOLD", json.get("tiers").get(0).get("code").asText());
    assertEquals("INR", json.get("tiers").get(0).get("currency").asText());
    // Money on the wire: assert the raw text. Re-parsing a JSON number turns
    // 1500.00 into the floating-point 1500.0, so the tree is the wrong place
    // to check that both decimals survived.
    assertTrue(body.contains("\"amount\":1500.00"));
  }
}
