package com.pavan.zenith.catalog.application.service;

import com.pavan.zenith.catalog.application.port.in.UpdateEventCommand;
import com.pavan.zenith.catalog.application.port.in.UpdateEventUseCase;
import com.pavan.zenith.catalog.application.port.out.DomainEventPublisher;
import com.pavan.zenith.catalog.application.port.out.EventRepository;
import com.pavan.zenith.catalog.domain.exception.EventNotFoundException;
import com.pavan.zenith.catalog.domain.model.Event;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Use case (command): replace an event's editable state wholesale - the
// muscle behind PUT. Every field is applied unconditionally; the client
// sent the complete desired state, so the complete state is what it gets.
// Repeating the same replacement is harmless: the second pass rewrites the
// same values, and reschedule() records no fact when the dates don't move.
@Service
public class UpdateEventService implements UpdateEventUseCase {

  private final EventRepository repository;
  private final DomainEventPublisher publisher;
  private final Clock clock;

  public UpdateEventService(
      final EventRepository repository, final DomainEventPublisher publisher, final Clock clock) {
    this.repository = repository;
    this.publisher = publisher;
    this.clock = clock;
  }

  // Propagation REQUIRED (the default): load-change-save is one unit; it
  // joins a caller's transaction if one exists, and never commits half.
  @Override
  @Transactional
  public void replace(final UpdateEventCommand command) {
    Event event =
        repository
            .findById(command.eventId())
            .orElseThrow(() -> new EventNotFoundException(command.eventId()));
    event.rename(command.title());
    event.relocate(command.venueZone());
    event.reschedule(command.dates(), Instant.now(clock));
    event.changeSalesStart(command.salesStart());
    repository.save(event);
    publisher.publish(event.pullDomainEvents());
  }
}
