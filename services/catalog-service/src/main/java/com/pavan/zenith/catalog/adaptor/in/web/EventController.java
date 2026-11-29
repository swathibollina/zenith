package com.pavan.zenith.catalog.adapter.in.web;

import com.pavan.zenith.catalog.adapter.in.web.dto.CreateEventRequest;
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
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// The web door: translates HTTP into use-case calls and results into HTTP.
// Thin on purpose - it unpacks, validates, maps, calls exactly one port,
// and picks a status code. No business decision is made in this file, and
// no domain type appears in any method signature.
@RestController
@RequestMapping("/api/events")
public class EventController {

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
  @PostMapping
  public ResponseEntity<Void> create(@Valid @RequestBody final CreateEventRequest request) {
    UUID id = createEvent.create(mapper.toCommand(request));
    return ResponseEntity.created(URI.create("/api/events/" + id)).build();
  }

  // GET promises to change nothing. Returning the record directly means
  // 200 OK with the JSON body - the default for a successful return.
  @GetMapping("/{id}")
  public EventResponse get(@PathVariable final UUID id) {
    return mapper.toResponse(getEvent.get(new GetEventQuery(id)));
  }

  @GetMapping
  public List<EventResponse> search(
      @RequestParam(required = false) final String titleContains,
      @RequestParam(required = false) final String status) {
    return searchEvents.search(mapper.toCriteria(titleContains, status)).stream()
        .map(mapper::toResponse)
        .toList();
  }

  // Publishing is an action, not a stored thing - modelled as POST on a
  // sub-path. 204 No Content: done, and there is nothing useful to say.
  @PostMapping("/{id}/publish")
  public ResponseEntity<Void> publish(@PathVariable final UUID id) {
    publishEvent.publish(new PublishEventCommand(id));
    return ResponseEntity.noContent().build();
  }

  // PUT: "make the thing at this address look exactly like this body" - a
  // full replacement, idempotent by nature: sending the same body twice
  // leaves the same state as sending it once.
  @PutMapping("/{id}")
  public ResponseEntity<Void> replace(
      @PathVariable final UUID id, @Valid @RequestBody final UpdateEventRequest request) {
    updateEvent.replace(mapper.toCommand(id, request));
    return ResponseEntity.noContent().build();
  }

  // PATCH: "change only these parts". The content type names the dialect:
  // JSON Merge Patch - send the fields you want changed, omit the rest.
  @PatchMapping(value = "/{id}", consumes = "application/merge-patch+json")
  public ResponseEntity<Void> patch(
      @PathVariable final UUID id, @Valid @RequestBody final PatchEventRequest request) {
    patchEvent.patch(mapper.toPatchCommand(id, request));
    return ResponseEntity.noContent().build();
  }

  // DELETE: for a ticketed event, "delete" means CANCEL, never erase - sold
  // tickets are history that must survive. Idempotent: deleting twice
  // answers 204 twice, because the asked-for state is already true.
  @DeleteMapping("/{id}")
  public ResponseEntity<Void> cancel(
      @PathVariable final UUID id, @RequestParam(required = false) final String reason) {
    cancelEvent.cancel(mapper.toCancelCommand(id, reason));
    return ResponseEntity.noContent().build();
  }
}
