package com.pavan.zenith.catalog.adapter.in.web;

import com.pavan.zenith.catalog.adapter.in.web.dto.CreateEventRequest;
import com.pavan.zenith.catalog.adapter.in.web.dto.EventPageResponse;
import com.pavan.zenith.catalog.adapter.in.web.dto.EventResponse;
import com.pavan.zenith.catalog.adapter.in.web.dto.PatchEventRequest;
import com.pavan.zenith.catalog.adapter.in.web.dto.UpdateEventRequest;
import com.pavan.zenith.catalog.application.port.in.CancelEventUseCase;
import com.pavan.zenith.catalog.application.port.in.CreateEventUseCase;
import com.pavan.zenith.catalog.application.port.in.GetEventQuery;
import com.pavan.zenith.catalog.application.port.in.GetEventUseCase;
import com.pavan.zenith.catalog.application.port.in.PatchEventUseCase;
import com.pavan.zenith.catalog.application.port.in.PublishEventCommand;
import com.pavan.zenith.catalog.application.port.in.PublishEventUseCase;
import com.pavan.zenith.catalog.application.port.in.SearchEventsQuery;
import com.pavan.zenith.catalog.application.port.in.UpdateEventUseCase;
import com.pavan.zenith.catalog.application.port.in.VersionedEvent;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.WebRequest;

// The web door: translates HTTP into use-case calls and results into HTTP.
// Thin on purpose - it unpacks, validates, maps, calls exactly one port,
// and picks a status code. No business decision is made in this file, and
// no domain type appears in any method signature.
//
// The @Tag/@Operation/@ApiResponse annotations are read by springdoc at
// runtime to build the OpenAPI description (/v3/api-docs) and the Swagger
// UI page (/swagger-ui.html) - documentation generated FROM the code, so
// it cannot quietly drift away from what the code does.
@Tag(name = "Events", description = "Create, find, publish, edit and cancel live events")
@RestController
@RequestMapping("/api/events")
public class EventController {

  private static final String PROBLEM = "application/problem+json";

  private final CreateEventUseCase createEvent;
  private final GetEventUseCase getEvent;
  private final SearchEventsQuery searchEvents;
  private final PublishEventUseCase publishEvent;
  private final UpdateEventUseCase updateEvent;
  private final PatchEventUseCase patchEvent;
  private final CancelEventUseCase cancelEvent;
  private final EventWebMapper mapper;

  public EventController(
      final CreateEventUseCase createEvent,
      final GetEventUseCase getEvent,
      final SearchEventsQuery searchEvents,
      final PublishEventUseCase publishEvent,
      final UpdateEventUseCase updateEvent,
      final PatchEventUseCase patchEvent,
      final CancelEventUseCase cancelEvent,
      final EventWebMapper mapper) {
    this.createEvent = createEvent;
    this.getEvent = getEvent;
    this.searchEvents = searchEvents;
    this.publishEvent = publishEvent;
    this.updateEvent = updateEvent;
    this.patchEvent = patchEvent;
    this.cancelEvent = cancelEvent;
    this.mapper = mapper;
  }

  // POST is the non-idempotent verb: each call creates a new event. The
  // answer is 201 Created plus a Location header - the address of the new
  // resource, so clients follow it instead of guessing URLs.
  @Operation(
      summary = "Create a new event",
      description =
          "The event starts life as a DRAFT. The reply has no body; the Location header"
              + " holds the address of the new event - GET it to see the stored state.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "201",
        description = "Created; the Location header points at the new event"),
    @ApiResponse(
        responseCode = "400",
        description = "A field is missing, blank, in the past, or the dates are in the wrong order",
        content =
            @Content(mediaType = PROBLEM, schema = @Schema(implementation = ProblemDetail.class)))
  })
  @PostMapping
  public ResponseEntity<Void> create(@Valid @RequestBody final CreateEventRequest request) {
    UUID id = createEvent.create(mapper.toCommand(request));
    return ResponseEntity.created(URI.create("/api/events/" + id)).build();
  }

  // GET promises to change nothing. Since Task 1.9 the reply also carries a
  // fingerprint: the ETag header, holding the storage version in quotes (the
  // quotes are part of the HTTP ETag format, e.g. ETag: "7"). A client that
  // sends the fingerprint back in If-None-Match gets 304 Not Modified with
  // an empty body while it still matches - "you already have the latest".
  @Operation(
      summary = "Fetch one event",
      description =
          "Every 200 reply carries an ETag header: the event's version in quotes, like \"3\"."
              + " Send it back in If-None-Match to skip the body while nothing has changed.")
  @Parameter(
      name = "If-None-Match",
      in = ParameterIn.HEADER,
      description = "The ETag from an earlier fetch; if still current, the answer is 304, no body",
      example = "\"3\"")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "The event, plus its current fingerprint",
        headers =
            @Header(
                name = "ETag",
                description = "Version fingerprint, quotes included",
                schema = @Schema(type = "string", example = "\"3\""))),
    @ApiResponse(
        responseCode = "304",
        description = "Unchanged since the version named in If-None-Match; the body is empty",
        content = @Content),
    @ApiResponse(
        responseCode = "404",
        description = "No event has this id",
        content =
            @Content(mediaType = PROBLEM, schema = @Schema(implementation = ProblemDetail.class)))
  })
  @GetMapping("/{id}")
  public ResponseEntity<EventResponse> get(@PathVariable final UUID id, final WebRequest request) {
    final VersionedEvent found = getEvent.get(new GetEventQuery(id));
    final String etag = "\"" + found.version() + "\"";
    if (request.checkNotModified(etag)) {
      // Spring has already written the whole 304 reply (status, ETag header,
      // no body); returning null tells it there is nothing more to add.
      return null;
    }
    return ResponseEntity.ok().eTag(etag).body(mapper.toResponse(found.event()));
  }

  // Paged since Task 1.9: the answer is {items, nextCursor}. The client
  // walks the list by echoing nextCursor back; no cursor means page one.
  @Operation(
      summary = "List events, one page at a time",
      description =
          "Walk the list by echoing nextCursor: no cursor means the first page, and a page"
              + " without nextCursor is the last one. Rows are ordered by start time (id breaks"
              + " ties), so pages never repeat or skip a row, even while new events arrive.")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "One page of events"),
    @ApiResponse(
        responseCode = "400",
        description = "Unknown status name, a limit under 1, or a cursor we never issued",
        content =
            @Content(mediaType = PROBLEM, schema = @Schema(implementation = ProblemDetail.class)))
  })
  @GetMapping
  public EventPageResponse search(
      @Parameter(
              description = "Only events whose title contains this text, any letter case",
              example = "aurora")
          @RequestParam(required = false)
          final String titleContains,
      @Parameter(
              description = "Only events in this state: DRAFT, PUBLISHED or CANCELLED",
              example = "PUBLISHED")
          @RequestParam(required = false)
          final String status,
      @Parameter(
              description =
                  "The nextCursor from the previous page, echoed back unchanged. Opaque: never build or edit one")
          @RequestParam(required = false)
          final String cursor,
      @Parameter(
              description = "Page size, 1 to 100. Missing means 20; above 100 is quietly capped",
              example = "20")
          @RequestParam(required = false)
          final Integer limit) {
    return mapper.toPageResponse(
        searchEvents.search(mapper.toCriteria(titleContains, status, cursor, limit)));
  }

  // Publishing is an action, not a stored thing - modelled as POST on a
  // sub-path. 204 No Content: done, and there is nothing useful to say.
  @Operation(
      summary = "Publish a draft event",
      description =
          "Puts the event on sale. Needs at least one price tier and a sales start that has"
              + " not already passed; a cancelled or already-published event is refused.")
  @ApiResponses({
    @ApiResponse(responseCode = "204", description = "Published; nothing to say"),
    @ApiResponse(
        responseCode = "404",
        description = "No event has this id",
        content =
            @Content(mediaType = PROBLEM, schema = @Schema(implementation = ProblemDetail.class))),
    @ApiResponse(
        responseCode = "409",
        description = "The event's current state forbids publishing; the body's code says why",
        content =
            @Content(mediaType = PROBLEM, schema = @Schema(implementation = ProblemDetail.class)))
  })
  @PostMapping("/{id}/publish")
  public ResponseEntity<Void> publish(@PathVariable final UUID id) {
    publishEvent.publish(new PublishEventCommand(id));
    return ResponseEntity.noContent().build();
  }

  // PUT: "make the thing at this address look exactly like this body" - a
  // full replacement. Guarded since Task 1.9: the If-Match header must name
  // the version the client read (the ETag from its GET). Missing header:
  // 400. Version moved on since that read: 412, nothing overwritten.
  @Operation(
      summary = "Replace the whole event",
      description =
          "Optimistic locking: If-Match must carry the ETag you read. If someone saved after"
              + " your read, the answer is 412 and nothing is overwritten - GET the fresh"
              + " event and redo your edit on top of it.")
  @ApiResponses({
    @ApiResponse(responseCode = "204", description = "Replaced; the version moved up by one"),
    @ApiResponse(
        responseCode = "400",
        description = "Missing or unreadable If-Match, or a body field is invalid",
        content =
            @Content(mediaType = PROBLEM, schema = @Schema(implementation = ProblemDetail.class))),
    @ApiResponse(
        responseCode = "404",
        description = "No event has this id",
        content =
            @Content(mediaType = PROBLEM, schema = @Schema(implementation = ProblemDetail.class))),
    @ApiResponse(
        responseCode = "409",
        description = "A cancelled event stays cancelled",
        content =
            @Content(mediaType = PROBLEM, schema = @Schema(implementation = ProblemDetail.class))),
    @ApiResponse(
        responseCode = "412",
        description = "The event was saved after you read it; your version is stale",
        content =
            @Content(mediaType = PROBLEM, schema = @Schema(implementation = ProblemDetail.class)))
  })
  @PutMapping("/{id}")
  public ResponseEntity<Void> replace(
      @PathVariable final UUID id,
      // Documented as required; Spring-level required=false so a missing
      // header reaches OUR mapper, which refuses with our clear sentence.
      @Parameter(
              description = "The ETag from your GET, quotes included",
              required = true,
              example = "\"3\"")
          @RequestHeader(value = "If-Match", required = false)
          final String ifMatch,
      @Valid @RequestBody final UpdateEventRequest request) {
    updateEvent.replace(mapper.toCommand(id, mapper.toExpectedVersion(ifMatch), request));
    return ResponseEntity.noContent().build();
  }

  // PATCH: "change only these parts". The content type names the dialect:
  // JSON Merge Patch - send the fields you want changed, omit the rest.
  @Operation(
      summary = "Change some fields of an event",
      description =
          "JSON Merge Patch: send only the fields you want changed; omitted fields keep"
              + " their value. The two dates travel as a pair - send both or neither.")
  @ApiResponses({
    @ApiResponse(responseCode = "204", description = "Changed; nothing to say"),
    @ApiResponse(
        responseCode = "400",
        description = "A sent field is blank or unreadable, or one date arrived without the other",
        content =
            @Content(mediaType = PROBLEM, schema = @Schema(implementation = ProblemDetail.class))),
    @ApiResponse(
        responseCode = "404",
        description = "No event has this id",
        content =
            @Content(mediaType = PROBLEM, schema = @Schema(implementation = ProblemDetail.class))),
    @ApiResponse(
        responseCode = "409",
        description = "A cancelled event stays cancelled",
        content =
            @Content(mediaType = PROBLEM, schema = @Schema(implementation = ProblemDetail.class)))
  })
  @PatchMapping(value = "/{id}", consumes = "application/merge-patch+json")
  public ResponseEntity<Void> patch(
      @PathVariable final UUID id, @Valid @RequestBody final PatchEventRequest request) {
    patchEvent.patch(mapper.toPatchCommand(id, request));
    return ResponseEntity.noContent().build();
  }

  // DELETE: for a ticketed event, "delete" means CANCEL, never erase - sold
  // tickets are history that must survive. Idempotent: deleting twice
  // answers 204 twice, because the asked-for state is already true.
  @Operation(
      summary = "Cancel an event",
      description =
          "Cancel, never erase - sold tickets are history that must survive. Cancelling an"
              + " already-cancelled event answers 204 again: the asked-for state is already true.")
  @ApiResponses({
    @ApiResponse(responseCode = "204", description = "Cancelled (or already was)"),
    @ApiResponse(
        responseCode = "404",
        description = "No event has this id",
        content =
            @Content(mediaType = PROBLEM, schema = @Schema(implementation = ProblemDetail.class)))
  })
  @DeleteMapping("/{id}")
  public ResponseEntity<Void> cancel(
      @PathVariable final UUID id,
      @Parameter(
              description = "Why the event is cancelled; recorded with the cancellation",
              example = "venue flooded")
          @RequestParam(required = false)
          final String reason) {
    cancelEvent.cancel(mapper.toCancelCommand(id, reason));
    return ResponseEntity.noContent().build();
  }
}
