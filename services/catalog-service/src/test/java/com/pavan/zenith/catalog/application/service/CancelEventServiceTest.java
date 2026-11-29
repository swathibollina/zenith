package com.pavan.zenith.catalog.application.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

import com.pavan.zenith.catalog.adapter.out.persistence.InMemoryEventRepository;
import com.pavan.zenith.catalog.application.port.in.CancelEventCommand;
import com.pavan.zenith.catalog.application.port.out.DomainEventPublisher;
import com.pavan.zenith.catalog.domain.exception.EventNotFoundException;
import com.pavan.zenith.catalog.domain.model.DateRange;
import com.pavan.zenith.catalog.domain.model.Event;
import com.pavan.zenith.catalog.domain.model.Reason;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.Test;

// Application-layer test for DELETE's muscle. The domain forbids cancelling
// twice; the use case turns the second attempt into a quiet success. Both
// behaviours are asserted here, side by side.
class CancelEventServiceTest {

  private static final UUID ID = UUID.fromString("7e57d004-2b97-0e7a-b45f-5387367791cd");

  private final InMemoryEventRepository repository = new InMemoryEventRepository();
  private final DomainEventPublisher publisher = mock(DomainEventPublisher.class);
  private final CancelEventService service = new CancelEventService(repository, publisher);

  @Test
  void cancelFreezesTheEventAndRecordsTheReason() {
    repository.save(draft(ID));

    service.cancel(new CancelEventCommand(ID, new Reason("venue flooded")));

    Event cancelled = repository.findById(ID).orElseThrow();
    assertEquals(Event.Status.CANCELLED, cancelled.status());
    assertEquals(new Reason("venue flooded"), cancelled.cancellationReason());
    assertEquals(2, repository.versionOf(ID));
  }

  @Test
  void cancellingAgainIsAQuietSuccessThatSavesNothingMore() {
    repository.save(draft(ID));
    service.cancel(new CancelEventCommand(ID, new Reason("venue flooded")));

    assertDoesNotThrow(() -> service.cancel(new CancelEventCommand(ID, new Reason("again"))));

    // Version stayed at 2: the second cancel neither saved nor changed
    // anything - the state the caller asked for was already true.
    assertEquals(2, repository.versionOf(ID));
    assertEquals(
        new Reason("venue flooded"), repository.findById(ID).orElseThrow().cancellationReason());
  }

  @Test
  void cancelOfAnUnknownEventThrows() {
    assertThrows(
        EventNotFoundException.class,
        () -> service.cancel(new CancelEventCommand(ID, new Reason("no such event"))));
  }

  private static Event draft(final UUID id) {
    return Event.draft(
        id,
        "Aurora Nights",
        ZoneId.of("Asia/Kolkata"),
        new DateRange(Instant.parse("2027-03-01T12:00:00Z"), Instant.parse("2027-03-01T15:00:00Z")),
        Instant.parse("2027-01-01T00:00:00Z"));
  }
}
