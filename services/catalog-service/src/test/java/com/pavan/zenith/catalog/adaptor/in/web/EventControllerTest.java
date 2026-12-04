package com.pavan.zenith.catalog.adapter.in.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pavan.zenith.catalog.application.port.in.CancelEventCommand;
import com.pavan.zenith.catalog.application.port.in.CancelEventUseCase;
import com.pavan.zenith.catalog.application.port.in.CreateEventCommand;
import com.pavan.zenith.catalog.application.port.in.CreateEventUseCase;
import com.pavan.zenith.catalog.application.port.in.EventCursor;
import com.pavan.zenith.catalog.application.port.in.EventPage;
import com.pavan.zenith.catalog.application.port.in.GetEventQuery;
import com.pavan.zenith.catalog.application.port.in.GetEventUseCase;
import com.pavan.zenith.catalog.application.port.in.PatchEventCommand;
import com.pavan.zenith.catalog.application.port.in.PatchEventUseCase;
import com.pavan.zenith.catalog.application.port.in.PublishEventCommand;
import com.pavan.zenith.catalog.application.port.in.PublishEventUseCase;
import com.pavan.zenith.catalog.application.port.in.SearchEventsCriteria;
import com.pavan.zenith.catalog.application.port.in.SearchEventsQuery;
import com.pavan.zenith.catalog.application.port.in.UpdateEventCommand;
import com.pavan.zenith.catalog.application.port.in.UpdateEventUseCase;
import com.pavan.zenith.catalog.application.port.in.VersionedEvent;
import com.pavan.zenith.catalog.domain.model.DateRange;
import com.pavan.zenith.catalog.domain.model.Event;
import com.pavan.zenith.catalog.domain.model.PriceTier;
import com.pavan.zenith.catalog.domain.model.TierCode;
import com.pavan.zenith.common.values.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

// Web slice test: boots ONLY the web layer (this controller, JSON,
// validation) with every inbound port replaced by a Mockito mock. It proves
// the HTTP contract - verbs, status codes, headers, body shapes, the @Valid
// 400s - in about a second, with no Tomcat, no socket and no Docker.
@WebMvcTest(EventController.class)
@Import(EventWebMapperImpl.class)
class EventControllerTest {

  private static final UUID ID = UUID.fromString("7e57d004-2b97-0e7a-b45f-5387367791cd");

  @Autowired private MockMvc mockMvc;

  // The real mapper from the slice - used to build and read opaque cursors
  // the same way production does, instead of hand-rolling Base64 here.
  @Autowired private EventWebMapper mapper;

  @MockitoBean private CreateEventUseCase createEvent;
  @MockitoBean private GetEventUseCase getEvent;
  @MockitoBean private SearchEventsQuery searchEvents;
  @MockitoBean private PublishEventUseCase publishEvent;
  @MockitoBean private UpdateEventUseCase updateEvent;
  @MockitoBean private PatchEventUseCase patchEvent;
  @MockitoBean private CancelEventUseCase cancelEvent;

  @Test
  void createAnswers201WithTheNewAddressInTheLocationHeader() throws Exception {
    when(createEvent.create(any())).thenReturn(ID);

    mockMvc
        .perform(
            post("/api/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "title": "Aurora Nights",
                      "venueTimezone": "Asia/Kolkata",
                      "startsAt": "2027-03-01T12:00:00Z",
                      "endsAt": "2027-03-01T15:00:00Z",
                      "salesStartAt": "2027-01-01T00:00:00Z"
                    }
                    """))
        .andExpect(status().isCreated())
        .andExpect(header().string("Location", "/api/events/" + ID));

    ArgumentCaptor<CreateEventCommand> sent = ArgumentCaptor.captor();
    verify(createEvent).create(sent.capture());
    assertEquals("Aurora Nights", sent.getValue().title());
  }

  @Test
  void createWithABlankTitleAnswers400AndNeverReachesThePort() throws Exception {
    mockMvc
        .perform(
            post("/api/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "title": "   ",
                      "venueTimezone": "Asia/Kolkata",
                      "startsAt": "2027-03-01T12:00:00Z",
                      "endsAt": "2027-03-01T15:00:00Z",
                      "salesStartAt": "2027-01-01T00:00:00Z"
                    }
                    """))
        .andExpect(status().isBadRequest());

    verifyNoInteractions(createEvent);
  }

  @Test
  void createWithPastDatesAnswers400AndNeverReachesThePort() throws Exception {
    mockMvc
        .perform(
            post("/api/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "title": "Aurora Nights",
                      "venueTimezone": "Asia/Kolkata",
                      "startsAt": "2020-03-01T12:00:00Z",
                      "endsAt": "2020-03-01T15:00:00Z",
                      "salesStartAt": "2020-01-01T00:00:00Z"
                    }
                    """))
        .andExpect(status().isBadRequest());

    verifyNoInteractions(createEvent);
  }

  @Test
  void getAnswers200WithTheEventAsJsonAndItsFingerprint() throws Exception {
    when(getEvent.get(new GetEventQuery(ID))).thenReturn(new VersionedEvent(aPublishedEvent(), 7L));

    mockMvc
        .perform(get("/api/events/{id}", ID))
        .andExpect(status().isOk())
        .andExpect(header().string("ETag", "\"7\""))
        .andExpect(jsonPath("$.id").value(ID.toString()))
        .andExpect(jsonPath("$.title").value("Aurora Nights"))
        .andExpect(jsonPath("$.status").value("PUBLISHED"))
        .andExpect(jsonPath("$.tiers[0].code").value("GOLD"));
  }

  @Test
  void getAnswers304WithAnEmptyBodyWhileTheFingerprintStillMatches() throws Exception {
    when(getEvent.get(new GetEventQuery(ID))).thenReturn(new VersionedEvent(aPublishedEvent(), 7L));

    mockMvc
        .perform(get("/api/events/{id}", ID).header("If-None-Match", "\"7\""))
        .andExpect(status().isNotModified())
        .andExpect(header().string("ETag", "\"7\""))
        .andExpect(content().string(""));
  }

  @Test
  void getAnswers200AgainWhenTheFingerprintIsStale() throws Exception {
    // The client remembers version 7, but the event has been saved again.
    when(getEvent.get(new GetEventQuery(ID))).thenReturn(new VersionedEvent(aPublishedEvent(), 8L));

    mockMvc
        .perform(get("/api/events/{id}", ID).header("If-None-Match", "\"7\""))
        .andExpect(status().isOk())
        .andExpect(header().string("ETag", "\"8\""))
        .andExpect(jsonPath("$.title").value("Aurora Nights"));
  }

  @Test
  void searchPassesTheFiltersOnAndAnswers200WithThePage() throws Exception {
    when(searchEvents.search(any())).thenReturn(new EventPage(List.of(aPublishedEvent()), null));

    mockMvc
        .perform(get("/api/events").param("titleContains", "aurora"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].title").value("Aurora Nights"))
        // last page: the bookmark is absent, not null - absence is the signal
        .andExpect(jsonPath("$.nextCursor").doesNotExist());

    ArgumentCaptor<SearchEventsCriteria> sent = ArgumentCaptor.captor();
    verify(searchEvents).search(sent.capture());
    assertEquals("aurora", sent.getValue().titleContains());
    assertNull(sent.getValue().status());
    assertNull(sent.getValue().after());
    assertEquals(20, sent.getValue().limit());
  }

  @Test
  void searchForwardsTheCursorCapsTheLimitAndHandsBackTheNextBookmark() throws Exception {
    EventCursor next = new EventCursor(Instant.parse("2027-03-01T12:00:00Z"), ID);
    when(searchEvents.search(any())).thenReturn(new EventPage(List.of(), next));
    String cursorParam =
        mapper.toCursorText(new EventCursor(Instant.parse("2027-02-01T10:00:00Z"), ID));

    mockMvc
        .perform(get("/api/events").param("cursor", cursorParam).param("limit", "5000"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.nextCursor").value(mapper.toCursorText(next)));

    ArgumentCaptor<SearchEventsCriteria> sent = ArgumentCaptor.captor();
    verify(searchEvents).search(sent.capture());
    assertEquals(
        new EventCursor(Instant.parse("2027-02-01T10:00:00Z"), ID), sent.getValue().after());
    assertEquals(100, sent.getValue().limit(), "5000 asked, 100 granted - the cap holds");
  }

  @Test
  void publishAnswers204WithNoBody() throws Exception {
    mockMvc.perform(post("/api/events/{id}/publish", ID)).andExpect(status().isNoContent());

    verify(publishEvent).publish(new PublishEventCommand(ID));
  }

  @Test
  void putAnswers204AndPassesTheFullReplacement() throws Exception {
    mockMvc
        .perform(
            put("/api/events/{id}", ID)
                .header("If-Match", "\"3\"") // the fingerprint the client read
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "title": "Aurora Nights (Rescheduled)",
                      "venueTimezone": "Europe/London",
                      "startsAt": "2027-06-01T18:00:00Z",
                      "endsAt": "2027-06-01T21:00:00Z",
                      "salesStartAt": "2027-02-01T00:00:00Z"
                    }
                    """))
        .andExpect(status().isNoContent());

    ArgumentCaptor<UpdateEventCommand> sent = ArgumentCaptor.captor();
    verify(updateEvent).replace(sent.capture());
    assertEquals(ID, sent.getValue().eventId());
    assertEquals(3L, sent.getValue().expectedVersion(), "the quotes are stripped, 3 remains");
    assertEquals("Aurora Nights (Rescheduled)", sent.getValue().title());
  }

  @Test
  void putWithoutIfMatchAnswers400AndNeverReachesThePort() throws Exception {
    mockMvc
        .perform(
            put("/api/events/{id}", ID)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "title": "Aurora Nights (Rescheduled)",
                      "venueTimezone": "Europe/London",
                      "startsAt": "2027-06-01T18:00:00Z",
                      "endsAt": "2027-06-01T21:00:00Z",
                      "salesStartAt": "2027-02-01T00:00:00Z"
                    }
                    """))
        .andExpect(status().isBadRequest());

    verifyNoInteractions(updateEvent);
  }

  @Test
  void putWithABlankTitleAnswers400AndNeverReachesThePort() throws Exception {
    mockMvc
        .perform(
            put("/api/events/{id}", ID)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "title": "   ",
                      "venueTimezone": "Europe/London",
                      "startsAt": "2027-06-01T18:00:00Z",
                      "endsAt": "2027-06-01T21:00:00Z",
                      "salesStartAt": "2027-02-01T00:00:00Z"
                    }
                    """))
        .andExpect(status().isBadRequest());

    verifyNoInteractions(updateEvent);
  }

  @Test
  void patchAnswers204AndPassesOnlyWhatWasSent() throws Exception {
    mockMvc
        .perform(
            patch("/api/events/{id}", ID)
                .contentType(MediaType.valueOf("application/merge-patch+json"))
                .content(
                    """
                    {
                      "title": "Aurora Nights - Encore"
                    }
                    """))
        .andExpect(status().isNoContent());

    ArgumentCaptor<PatchEventCommand> sent = ArgumentCaptor.captor();
    verify(patchEvent).patch(sent.capture());
    assertEquals("Aurora Nights - Encore", sent.getValue().title());
    assertNull(sent.getValue().dates());
    assertNull(sent.getValue().venueZone());
  }

  @Test
  void deleteAnswers204AndCarriesTheReason() throws Exception {
    mockMvc
        .perform(delete("/api/events/{id}", ID).param("reason", "venue flooded"))
        .andExpect(status().isNoContent());

    ArgumentCaptor<CancelEventCommand> sent = ArgumentCaptor.captor();
    verify(cancelEvent).cancel(sent.capture());
    assertEquals(ID, sent.getValue().eventId());
    assertEquals("venue flooded", sent.getValue().reason().text());
  }

  // A fully populated domain event for the query tests. The real mapper
  // (imported above) turns it into JSON, so jsonPath asserts the true shape.
  private static Event aPublishedEvent() {
    return Event.builder()
        .id(ID)
        .title("Aurora Nights")
        .venueZone(ZoneId.of("Asia/Kolkata"))
        .dates(
            new DateRange(
                Instant.parse("2027-03-01T12:00:00Z"), Instant.parse("2027-03-01T15:00:00Z")))
        .salesStart(Instant.parse("2027-01-01T00:00:00Z"))
        .status(Event.Status.PUBLISHED)
        .addTier(new PriceTier(new TierCode("GOLD"), new Money(new BigDecimal("1500.00"), "INR")))
        .build();
  }
}
