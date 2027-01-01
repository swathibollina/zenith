package com.pavan.zenith.catalog.application.service;

import com.pavan.zenith.catalog.application.port.in.PublishEventCommand;
import com.pavan.zenith.catalog.application.port.in.PublishEventUseCase;
import com.pavan.zenith.catalog.application.port.out.DomainEventPublisher;
import com.pavan.zenith.catalog.application.port.out.EventRepository;
import com.pavan.zenith.catalog.domain.exception.EventNotFoundException;
import com.pavan.zenith.catalog.domain.model.Event;
import java.time.Clock;
import java.time.Instant;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Use case (command): publish a draft so tickets can go on sale. Changes
// state, returns nothing. The conductor's rhythm: load through a port, call
// the intention method, save through a port, hand the drained facts to the
// publisher port.
@Service
public class PublishEventService implements PublishEventUseCase {

  private final EventRepository repository;
  private final DomainEventPublisher publisher;
  private final Clock clock;

  public PublishEventService(
      final EventRepository repository, final DomainEventPublisher publisher, final Clock clock) {
    this.repository = repository;
    this.publisher = publisher;
    this.clock = clock;
  }

  // WHO may do this lives HERE, on the use case - not on the controller.
  // A controller is only ONE door into this operation; Kafka messages and
  // scheduled jobs will invoke the same use case later with no controller
  // anywhere, and a door-level check would wave them straight through.
  // The rule reads the caller's permissions (put into the token by
  // identity-service, turned into authorities by platform-security): no
  // 'events:publish' permission, no publishing - the method body never
  // starts. While security is switched off (ordinary tests, unguarded
  // local runs) the annotation is dormant.
  //
  // Propagation REQUIRED (the default): load-change-save is one unit; it
  // joins a caller's transaction if one exists, and never commits half.
  @Override
  @PreAuthorize("hasAuthority('events:publish')")
  @Transactional
  public void publish(final PublishEventCommand command) {
    Event event =
        repository
            .findById(command.eventId())
            .orElseThrow(() -> new EventNotFoundException(command.eventId()));
    event.publish(Instant.now(clock));
    repository.save(event);
    publisher.publish(event.pullDomainEvents());
  }
}
