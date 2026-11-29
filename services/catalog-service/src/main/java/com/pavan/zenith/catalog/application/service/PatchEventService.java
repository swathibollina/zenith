package com.pavan.zenith.catalog.application.service;

import com.pavan.zenith.catalog.application.port.in.PatchEventCommand;
import com.pavan.zenith.catalog.application.port.in.PatchEventUseCase;
import com.pavan.zenith.catalog.application.port.out.DomainEventPublisher;
import com.pavan.zenith.catalog.application.port.out.EventRepository;
import com.pavan.zenith.catalog.domain.exception.EventNotFoundException;
import com.pavan.zenith.catalog.domain.model.Event;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Use case (command): apply only the changes that were sent - the muscle
// behind PATCH. Compare with UpdateEventService: same rhythm, but every
// step is conditional, because a null field in the command means "leave
// this one as it is".
@Service
public class PatchEventService implements PatchEventUseCase {

  private final EventRepository repository;
  private final DomainEventPublisher publisher;
  private final Clock clock;

  public PatchEventService(
      final EventRepository repository, final DomainEventPublisher publisher, final Clock clock) {
    this.repository = repository;
    this.publisher = publisher;
    this.clock = clock;
  }

  // Propagation REQUIRED (the default): load-change-save is one unit; it
  // joins a caller's transaction if one exists, and never commits half.
  @Override
  @Transactional
  public void patch(final PatchEventCommand command) {
    Event event =
        repository
            .findById(command.eventId())
            .orElseThrow(() -> new EventNotFoundException(command.eventId()));
    if (command.title() != null) {
      event.rename(command.title());
    }
    if (command.venueZone() != null) {
      event.relocate(command.venueZone());
    }
    if (command.dates() != null) {
      event.reschedule(command.dates(), Instant.now(clock));
    }
    if (command.salesStart() != null) {
      event.changeSalesStart(command.salesStart());
    }
    repository.save(event);
    publisher.publish(event.pullDomainEvents());
  }
}
