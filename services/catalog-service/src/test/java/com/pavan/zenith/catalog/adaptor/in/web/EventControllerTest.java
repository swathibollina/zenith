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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pavan.zenith.catalog.application.port.in.CancelEventCommand;
import com.pavan.zenith.catalog.application.port.in.CancelEventUseCase;
import com.pavan.zenith.catalog.application.port.in.CreateEventCommand;
import com.pavan.zenith.catalog.application.port.in.CreateEventUseCase;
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
  void getAnswers200WithTheEventAsJson() throws Exception {
    when(getEvent.get(new GetEventQuery(ID))).thenReturn(aPublishedEvent());

    mockMvc
        .perform(get("/api/events/{id}", ID))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(ID.toString()))
        .andExpect(jsonPath("$.title").value("Aurora Nights"))
        .andExpect(jsonPath("$.status").value("PUBLISHED"))
        .andExpect(jsonPath("$.tiers[0].code").value("GOLD"));
  }

  @Test
  void searchPassesTheFiltersOnAndAnswers200WithTheList() throws Exception {
    when(searchEvents.search(any())).thenReturn(List.of(aPublishedEvent()));

    mockMvc
        .perform(get("/api/events").param("titleContains", "aurora"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].title").value("Aurora Nights"));

    ArgumentCaptor<SearchEventsCriteria> sent = ArgumentCaptor.captor();
    verify(searchEvents).search(sent.capture());
    assertEquals("aurora", sent.getValue().titleContains());
    assertNull(sent.getValue().status());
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
    assertEquals("Aurora Nights (Rescheduled)", sent.getValue().title());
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
