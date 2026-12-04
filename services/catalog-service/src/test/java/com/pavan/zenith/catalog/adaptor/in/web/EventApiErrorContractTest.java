package com.pavan.zenith.catalog.adapter.in.web;

import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pavan.zenith.catalog.application.port.in.CancelEventUseCase;
import com.pavan.zenith.catalog.application.port.in.CreateEventUseCase;
import com.pavan.zenith.catalog.application.port.in.GetEventUseCase;
import com.pavan.zenith.catalog.application.port.in.PatchEventUseCase;
import com.pavan.zenith.catalog.application.port.in.PublishEventUseCase;
import com.pavan.zenith.catalog.application.port.in.SearchEventsQuery;
import com.pavan.zenith.catalog.application.port.in.UpdateEventUseCase;
import com.pavan.zenith.catalog.domain.exception.EventAlreadyCancelledException;
import com.pavan.zenith.catalog.domain.exception.EventNotFoundException;
import com.pavan.zenith.catalog.domain.exception.MissingPriceTierException;
import com.pavan.zenith.catalog.domain.exception.StaleEventVersionException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

// The error half of the HTTP contract: every refusal leaves as the same
// application/problem+json shape, with a stable code, a traceId, and not one
// word about our internals. The handler under test lives in platform-common;
// this slice proves catalog-service inherits it with zero code of its own.
@WebMvcTest(EventController.class)
@Import(EventWebMapperImpl.class)
class EventApiErrorContractTest {

  private static final UUID ID = UUID.fromString("7e57d004-2b97-0e7a-b45f-5387367791cd");

  // Strings that must never appear in anything we send a stranger: exception
  // names, JDK and framework class names, our own package, SQL. If any future
  // handler gets sloppy, this list is the tripwire.
  private static final List<String> NEVER_IN_A_RESPONSE =
      List.of("Exception", "java.", "com.pavan", "org.springframework", "SELECT ");

  @Autowired private MockMvc mockMvc;

  @MockitoBean private CreateEventUseCase createEvent;
  @MockitoBean private GetEventUseCase getEvent;
  @MockitoBean private SearchEventsQuery searchEvents;
  @MockitoBean private PublishEventUseCase publishEvent;
  @MockitoBean private UpdateEventUseCase updateEvent;
  @MockitoBean private PatchEventUseCase patchEvent;
  @MockitoBean private CancelEventUseCase cancelEvent;

  @Test
  void unknownIdAnswers404WithTheStandardProblemBody() throws Exception {
    when(getEvent.get(any())).thenThrow(new EventNotFoundException(ID));

    ResultActions call =
        mockMvc
            .perform(get("/api/events/" + ID))
            .andExpect(status().isNotFound())
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(header().exists("X-Trace-Id"))
            .andExpect(jsonPath("$.type").value("urn:zenith:problem:EVENT_NOT_FOUND"))
            .andExpect(jsonPath("$.title").value("Resource not found"))
            .andExpect(jsonPath("$.status").value(404))
            .andExpect(jsonPath("$.detail").value("no event exists with id: " + ID))
            .andExpect(jsonPath("$.code").value("EVENT_NOT_FOUND"))
            .andExpect(jsonPath("$.traceId").exists());

    assertLeaksNothing(call);
  }

  @Test
  void publishingATierlessEventAnswers409() throws Exception {
    doThrow(new MissingPriceTierException(ID)).when(publishEvent).publish(any());

    ResultActions call =
        mockMvc
            .perform(post("/api/events/" + ID + "/publish"))
            .andExpect(status().isConflict())
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.code").value("EVENT_HAS_NO_PRICE_TIER"))
            .andExpect(jsonPath("$.title").value("Conflicts with current state"))
            .andExpect(jsonPath("$.traceId").exists());

    assertLeaksNothing(call);
  }

  @Test
  void replacingACancelledEventAnswers409() throws Exception {
    doThrow(new EventAlreadyCancelledException(ID)).when(updateEvent).replace(any());

    ResultActions call =
        mockMvc
            .perform(
                put("/api/events/" + ID)
                    .header("If-Match", "\"1\"")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {
                          "title": "Aurora Nights - Moved",
                          "venueTimezone": "Asia/Kolkata",
                          "startsAt": "2027-04-01T12:00:00Z",
                          "endsAt": "2027-04-01T15:00:00Z",
                          "salesStartAt": "2027-01-01T00:00:00Z"
                        }
                        """))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("EVENT_ALREADY_CANCELLED"))
            .andExpect(jsonPath("$.detail").value("a cancelled event stays cancelled: " + ID));

    assertLeaksNothing(call);
  }

  @Test
  void replacingWithAStaleVersionAnswers412InTheStandardShape() throws Exception {
    doThrow(new StaleEventVersionException(ID)).when(updateEvent).replace(any());

    ResultActions call =
        mockMvc
            .perform(
                put("/api/events/" + ID)
                    .header("If-Match", "\"1\"")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {
                          "title": "Aurora Nights - Moved",
                          "venueTimezone": "Asia/Kolkata",
                          "startsAt": "2027-04-01T12:00:00Z",
                          "endsAt": "2027-04-01T15:00:00Z",
                          "salesStartAt": "2027-01-01T00:00:00Z"
                        }
                        """))
            .andExpect(status().isPreconditionFailed())
            .andExpect(jsonPath("$.title").value("Resource has changed"))
            .andExpect(jsonPath("$.code").value("EVENT_VERSION_STALE"))
            .andExpect(
                jsonPath("$.detail")
                    .value(
                        "event " + ID + " was changed after you read it; GET it again and retry"))
            .andExpect(jsonPath("$.traceId").exists());

    assertLeaksNothing(call);
  }

  @Test
  void replacingWithoutIfMatchAnswers400WithAHelpfulSentence() throws Exception {
    ResultActions call =
        mockMvc
            .perform(
                put("/api/events/" + ID)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {
                          "title": "Aurora Nights - Moved",
                          "venueTimezone": "Asia/Kolkata",
                          "startsAt": "2027-04-01T12:00:00Z",
                          "endsAt": "2027-04-01T15:00:00Z",
                          "salesStartAt": "2027-01-01T00:00:00Z"
                        }
                        """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
            .andExpect(
                jsonPath("$.detail")
                    .value(
                        "If-Match header is required: GET the event, read its ETag, send that value back"));

    assertLeaksNothing(call);
  }

  @Test
  void unknownStatusFilterAnswers400NotAServerError() throws Exception {
    ResultActions call =
        mockMvc
            .perform(get("/api/events").param("status", "published"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
            .andExpect(
                jsonPath("$.detail")
                    .value(
                        "unknown status: published (valid values: DRAFT, PUBLISHED, CANCELLED)"));

    assertLeaksNothing(call);
    verifyNoInteractions(searchEvents);
  }

  @Test
  void madeUpTimezoneAnswers400() throws Exception {
    ResultActions call =
        mockMvc
            .perform(
                post("/api/events")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {
                          "title": "Aurora Nights",
                          "venueTimezone": "Mars/Olympus-Mons",
                          "startsAt": "2027-03-01T12:00:00Z",
                          "endsAt": "2027-03-01T15:00:00Z",
                          "salesStartAt": "2027-01-01T00:00:00Z"
                        }
                        """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
            .andExpect(jsonPath("$.detail").value("unknown timezone: Mars/Olympus-Mons"));

    assertLeaksNothing(call);
    verifyNoInteractions(createEvent);
  }

  @Test
  void loneDateInAPatchAnswers400() throws Exception {
    ResultActions call =
        mockMvc
            .perform(
                patch("/api/events/" + ID)
                    .contentType("application/merge-patch+json")
                    .content("{\"startsAt\": \"2027-06-01T18:00:00Z\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
            .andExpect(jsonPath("$.detail").value("startsAt and endsAt must be provided together"));

    assertLeaksNothing(call);
    verifyNoInteractions(patchEvent);
  }

  @Test
  void blankTitleAnswers400NamingTheField() throws Exception {
    ResultActions call =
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
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
            .andExpect(jsonPath("$.errors[*].field", hasItem("title")));

    assertLeaksNothing(call);
    verifyNoInteractions(createEvent);
  }

  @Test
  void pastDatesAnswer400BlamingTheRequestAsAWhole() throws Exception {
    ResultActions call =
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
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
            .andExpect(jsonPath("$.errors[*].field", hasItem("request")));

    assertLeaksNothing(call);
  }

  @Test
  void anUnexpectedCrashSaysNothingButTheTraceId() throws Exception {
    // The archetypal unexpected failure: nobody wrote a handler for it.
    when(getEvent.get(any()))
        .thenThrow(new NullPointerException("secret internal detail: events_db password"));

    ResultActions call =
        mockMvc
            .perform(get("/api/events/" + ID))
            .andExpect(status().isInternalServerError())
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.code").value("UNEXPECTED_ERROR"))
            .andExpect(jsonPath("$.traceId").exists())
            .andExpect(jsonPath("$.detail").doesNotExist());

    String body = call.andReturn().getResponse().getContentAsString();
    assertFalse(body.contains("NullPointer"), "the exception name must not leak");
    assertFalse(body.contains("secret"), "the exception message must not leak");
    assertLeaksNothing(call);
  }

  // Step 4's tripwire, run against every error path above.
  private static void assertLeaksNothing(final ResultActions call) throws Exception {
    String body = call.andReturn().getResponse().getContentAsString();
    for (String banned : NEVER_IN_A_RESPONSE) {
      assertFalse(
          body.contains(banned), "response body leaks internals (found '" + banned + "'): " + body);
    }
  }
}
