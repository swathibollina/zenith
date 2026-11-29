package com.pavan.zenith.catalog.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.pavan.zenith.catalog.adapter.out.persistence.InMemoryEventRepository;
import com.pavan.zenith.catalog.application.port.in.PatchEventCommand;
import com.pavan.zenith.catalog.application.port.out.DomainEventPublisher;
import com.pavan.zenith.catalog.domain.event.EventRescheduled;
import com.pavan.zenith.catalog.domain.exception.EventNotFoundException;
import com.pavan.zenith.catalog.domain.model.DateRange;
import com.pavan.zenith.catalog.domain.model.Event;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

// Application-layer test for PATCH's muscle. The claim under test: only the
// fields that were sent change; everything absent stays exactly as it was.
class PatchEventServiceTest {

  private static final UUID ID = UUID.fromString("7e57d004-2b97-0e7a-b45f-5387367791cd");
  private static final Instant FROZEN_NOW = Instant.parse("2026-11-29T10:00:00Z");
  private static final Clock CLOCK = Clock.fixed(FROZEN_NOW, ZoneOffset.UTC);

  private final InMemoryEventRepository repository = new InMemoryEventRepository();
  private final DomainEventPublisher publisher = mock(DomainEventPublisher.class);
  private final PatchEventService service = new PatchEventService(repository, publisher, CLOCK);

  @Test
  void patchingOnlyTheTitleLeavesEverythingElseUntouched() {
    repository.save(draft(ID));

    service.patch(new PatchEventCommand(ID, "Aurora Nights - Encore", null, null, null));

    Event patched = repository.findById(ID).orElseThrow();
    assertEquals("Aurora Nights - Encore", patched.title());
    assertEquals(ZoneId.of("Asia/Kolkata"), patched.venueZone());
    assertEquals(Instant.parse("2027-03-01T12:00:00Z"), patched.dates().start());
    assertEquals(Instant.parse("2027-01-01T00:00:00Z"), patched.salesStart());
    assertEquals(2, repository.versionOf(ID));
  }

  @Test
  void patchingOnlyTheTitleEmitsNoFact() {
    repository.save(draft(ID));

    service.patch(new PatchEventCommand(ID, "Aurora Nights - Encore", null, null, null));

    ArgumentCaptor<List<Object>> captor = ArgumentCaptor.captor();
    verify(publisher).publish(captor.capture());
    assertEquals(List.of(), captor.getValue());
  }

  @Test
  void patchingTheDatesEmitsARescheduledFact() {
    repository.save(draft(ID));
    DateRange newDates =
        new DateRange(Instant.parse("2027-05-01T12:00:00Z"), Instant.parse("2027-05-01T15:00:00Z"));

    service.patch(new PatchEventCommand(ID, null, null, newDates, null));

    ArgumentCaptor<List<Object>> captor = ArgumentCaptor.captor();
    verify(publisher).publish(captor.capture());
    assertEquals(1, captor.getValue().size());
    assertInstanceOf(EventRescheduled.class, captor.getValue().get(0));
  }

  @Test
  void patchOfAnUnknownEventThrows() {
    assertThrows(
        EventNotFoundException.class,
        () -> service.patch(new PatchEventCommand(ID, "New Title", null, null, null)));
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
