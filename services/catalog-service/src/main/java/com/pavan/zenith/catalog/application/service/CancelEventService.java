package com.pavan.zenith.catalog.application.service;

import com.pavan.zenith.catalog.application.port.in.CancelEventCommand;
import com.pavan.zenith.catalog.application.port.in.CancelEventUseCase;
import com.pavan.zenith.catalog.application.port.out.DomainEventPublisher;
import com.pavan.zenith.catalog.application.port.out.EventRepository;
import com.pavan.zenith.catalog.domain.exception.EventNotFoundException;
import com.pavan.zenith.catalog.domain.model.Event;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Use case (command): cancel an event - the muscle behind DELETE. The
// domain refuses to cancel twice (its invariant: cancelled stays
// cancelled), but DELETE promises idempotency, so THIS layer absorbs the
// repeat: if the event is already cancelled, the caller's wish is already
// true and we simply return. The domain stays strict; the promise is kept
// at the boundary that made it.
@Service
public class CancelEventService implements CancelEventUseCase {

  private final EventRepository repository;
  private final DomainEventPublisher publisher;

  public CancelEventService(
      final EventRepository repository, final DomainEventPublisher publisher) {
    this.repository = repository;
    this.publisher = publisher;
  }

  // Propagation REQUIRED (the default): load-change-save is one unit; it
  // joins a caller's transaction if one exists, and never commits half.
  @Override
  @Transactional
  public void cancel(final CancelEventCommand command) {
    Event event =
        repository
            .findById(command.eventId())
            .orElseThrow(() -> new EventNotFoundException(command.eventId()));
    if (event.status() == Event.Status.CANCELLED) {
      return;
    }
    event.cancel(command.reason());
    repository.save(event);
    publisher.publish(event.pullDomainEvents());
  }
}
