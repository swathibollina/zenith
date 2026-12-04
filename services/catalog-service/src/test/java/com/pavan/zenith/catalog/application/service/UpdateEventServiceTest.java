package com.pavan.zenith.catalog.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.pavan.zenith.catalog.adapter.out.persistence.InMemoryEventRepository;
import com.pavan.zenith.catalog.application.port.in.UpdateEventCommand;
import com.pavan.zenith.catalog.application.port.out.DomainEventPublisher;
import com.pavan.zenith.catalog.domain.event.EventRescheduled;
import com.pavan.zenith.catalog.domain.exception.EventAlreadyCancelledException;
import com.pavan.zenith.catalog.domain.exception.EventNotFoundException;
import com.pavan.zenith.catalog.domain.exception.StaleEventVersionException;
import com.pavan.zenith.catalog.domain.model.DateRange;
import com.pavan.zenith.catalog.domain.model.Event;
import com.pavan.zenith.catalog.domain.model.Reason;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

// Application-layer test for PUT's muscle: fake repository, mock publisher,
// frozen clock. The star here is idempotency: the same replacement applied
// twice must leave exactly one trace.
class UpdateEventServiceTest {

  private static final UUID ID = UUID.fromString("7e57d004-2b97-0e7a-b45f-5387367791cd");
  private static final Instant FROZEN_NOW = Instant.parse("2026-11-29T10:00:00Z");
  private static final Clock CLOCK = Clock.fixed(FROZEN_NOW, ZoneOffset.UTC);

  private final InMemoryEventRepository repository = new InMemoryEventRepository();
  private final DomainEventPublisher publisher = mock(DomainEventPublisher.class);
  private final UpdateEventService service = new UpdateEventService(repository, publisher, CLOCK);

  @Test
  void replaceChangesEveryEditableField() {
    repository.save(draft(ID));

    service.replace(fullReplacement(ID, 1));

    Event updated = repository.findById(ID).orElseThrow();
    assertEquals("Aurora Nights (Rescheduled)", updated.title());
    assertEquals(ZoneId.of("Europe/London"), updated.venueZone());
    assertEquals(Instant.parse("2027-06-01T18:00:00Z"), updated.dates().start());
    assertEquals(Instant.parse("2027-02-01T00:00:00Z"), updated.salesStart());
    assertEquals(2, repository.versionOf(ID));
  }

  @Test
  void replaceEmitsARescheduledFactStampedWithTheFrozenMoment() {
    repository.save(draft(ID));

    service.replace(fullReplacement(ID, 1));

    ArgumentCaptor<List<Object>> captor = ArgumentCaptor.captor();
    verify(publisher).publish(captor.capture());
    assertEquals(1, captor.getValue().size());
    EventRescheduled fact = assertInstanceOf(EventRescheduled.class, captor.getValue().get(0));
    assertEquals(FROZEN_NOW, fact.occurredAt());
  }

  @Test
  void replacingTwiceWithTheSameCommandLeavesOnlyOneFact() {
    repository.save(draft(ID));

    service.replace(fullReplacement(ID, 1));
    // The first replace saved, so the version is now 2 - a real client
    // would GET again, see ETag "2", and send that in If-Match.
    service.replace(fullReplacement(ID, 2));

    // Two calls, two publishes - but the second carries NO fact, because the
    // second "move" went nowhere. Same end state, no duplicate trace: that
    // is idempotency, made visible.
    ArgumentCaptor<List<Object>> captor = ArgumentCaptor.captor();
    verify(publisher, times(2)).publish(captor.capture());
    assertEquals(1, captor.getAllValues().get(0).size());
    assertEquals(0, captor.getAllValues().get(1).size());
  }

  @Test
  void replaceRefusesWhenTheEventIsCancelled() {
    Event cancelled = draft(ID);
    cancelled.cancel(new Reason("venue flooded"));
    repository.save(cancelled);

    assertThrows(
        EventAlreadyCancelledException.class, () -> service.replace(fullReplacement(ID, 1)));
    assertEquals(1, repository.versionOf(ID));
  }

  @Test
  void replaceWithAStaleVersionIsRefusedAndChangesNothing() {
    repository.save(draft(ID)); // saved once: current version is 1

    // The client claims it read version 5 - it did not; refuse.
    assertThrows(StaleEventVersionException.class, () -> service.replace(fullReplacement(ID, 5)));

    assertEquals("Aurora Nights", repository.findById(ID).orElseThrow().title());
    assertEquals(1, repository.versionOf(ID));
    verifyNoInteractions(publisher);
  }

  @Test
  void replaceOfAnUnknownEventThrows() {
    assertThrows(EventNotFoundException.class, () -> service.replace(fullReplacement(ID, 1)));
  }

  private static Event draft(final UUID id) {
    return Event.draft(
        id,
        "Aurora Nights",
        ZoneId.of("Asia/Kolkata"),
        new DateRange(Instant.parse("2027-03-01T12:00:00Z"), Instant.parse("2027-03-01T15:00:00Z")),
        Instant.parse("2027-01-01T00:00:00Z"));
  }

  private static UpdateEventCommand fullReplacement(final UUID id, final long expectedVersion) {
    return new UpdateEventCommand(
        id,
        expectedVersion,
        "Aurora Nights (Rescheduled)",
        ZoneId.of("Europe/London"),
        new DateRange(Instant.parse("2027-06-01T18:00:00Z"), Instant.parse("2027-06-01T21:00:00Z")),
        Instant.parse("2027-02-01T00:00:00Z"));
  }
}
