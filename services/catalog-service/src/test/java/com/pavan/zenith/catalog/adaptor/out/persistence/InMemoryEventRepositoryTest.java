package com.pavan.zenith.catalog.adapter.out.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pavan.zenith.catalog.application.port.in.EventPage;
import com.pavan.zenith.catalog.application.port.in.SearchEventsCriteria;
import com.pavan.zenith.catalog.domain.model.DateRange;
import com.pavan.zenith.catalog.domain.model.Event;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

// The fake behaves like storage: save, find, search, and a version that
// counts saves. Plain JUnit - no Spring context, no database.
class InMemoryEventRepositoryTest {

  private static Event draftEvent(final String title) {
    return Event.draft(
        UUID.randomUUID(),
        title,
        ZoneId.of("Asia/Kolkata"),
        new DateRange(Instant.parse("2027-03-01T12:00:00Z"), Instant.parse("2027-03-01T15:00:00Z")),
        Instant.parse("2027-01-01T00:00:00Z"));
  }

  @Test
  void findsWhatWasSaved() {
    InMemoryEventRepository repository = new InMemoryEventRepository();
    Event event = draftEvent("StarLive Arena Night");

    repository.save(event);

    assertEquals(Optional.of(event), repository.findById(event.id()));
  }

  @Test
  void findingAnUnknownIdReturnsEmpty() {
    assertTrue(new InMemoryEventRepository().findById(UUID.randomUUID()).isEmpty());
  }

  @Test
  void versionGoesUpByOneOnEverySave() {
    InMemoryEventRepository repository = new InMemoryEventRepository();
    Event event = draftEvent("StarLive Arena Night");

    assertEquals(0L, repository.versionOf(event.id()));
    repository.save(event);
    assertEquals(1L, repository.versionOf(event.id()));
    repository.save(event);
    assertEquals(2L, repository.versionOf(event.id()));
  }

  @Test
  void searchFiltersByTitleFragmentAndStatus() {
    InMemoryEventRepository repository = new InMemoryEventRepository();
    Event arena = draftEvent("StarLive Arena Night");
    Event moon = draftEvent("MoonStage Acoustic Evening");
    repository.save(arena);
    repository.save(moon);

    assertEquals(
        List.of(arena),
        repository.search(new SearchEventsCriteria("arena", null, null, 20)).events());
    assertEquals(2, repository.search(SearchEventsCriteria.unfiltered()).events().size());
    assertTrue(
        repository
            .search(new SearchEventsCriteria(null, Event.Status.PUBLISHED, null, 20))
            .events()
            .isEmpty());
  }

  @Test
  void pagesChainThroughTheWholeListWithoutGapsOrRepeats() {
    InMemoryEventRepository repository = new InMemoryEventRepository();
    for (int day = 1; day <= 5; day++) {
      repository.save(
          eventStartingAt("Show " + day, Instant.parse("2027-04-0" + day + "T18:00:00Z")));
    }

    EventPage pageOne = repository.search(new SearchEventsCriteria(null, null, null, 2));
    EventPage pageTwo = repository.search(new SearchEventsCriteria(null, null, pageOne.next(), 2));
    EventPage pageThree =
        repository.search(new SearchEventsCriteria(null, null, pageTwo.next(), 2));

    assertEquals(List.of("Show 1", "Show 2"), titlesOf(pageOne));
    assertEquals(List.of("Show 3", "Show 4"), titlesOf(pageTwo));
    assertEquals(List.of("Show 5"), titlesOf(pageThree));
    assertNull(pageThree.next(), "the last page carries no bookmark - that is the stop signal");
  }

  @Test
  void aPageFilledExactlyToTheLimitStillKnowsWhetherMoreExists() {
    InMemoryEventRepository repository = new InMemoryEventRepository();
    repository.save(eventStartingAt("Show A", Instant.parse("2027-04-01T18:00:00Z")));
    repository.save(eventStartingAt("Show B", Instant.parse("2027-04-02T18:00:00Z")));

    // Two rows, limit two: the page is full but nothing follows, and the
    // limit+1 probe is what lets the fake know the difference.
    EventPage page = repository.search(new SearchEventsCriteria(null, null, null, 2));

    assertEquals(2, page.events().size());
    assertNull(page.next());
  }

  @Test
  void twoEventsAtTheSameInstantAreSplitByTheIdTieBreakerNotLost() {
    InMemoryEventRepository repository = new InMemoryEventRepository();
    Instant sameMoment = Instant.parse("2027-04-01T18:00:00Z");
    Event first =
        Event.draft(
            UUID.fromString("00000000-0000-0000-0000-000000000001"),
            "Twin Alpha",
            ZoneId.of("Asia/Kolkata"),
            new DateRange(sameMoment, sameMoment.plusSeconds(3600)),
            Instant.parse("2027-01-01T00:00:00Z"));
    Event second =
        Event.draft(
            UUID.fromString("00000000-0000-0000-0000-000000000002"),
            "Twin Beta",
            ZoneId.of("Asia/Kolkata"),
            new DateRange(sameMoment, sameMoment.plusSeconds(3600)),
            Instant.parse("2027-01-01T00:00:00Z"));
    repository.save(second);
    repository.save(first);

    EventPage pageOne = repository.search(new SearchEventsCriteria(null, null, null, 1));
    EventPage pageTwo = repository.search(new SearchEventsCriteria(null, null, pageOne.next(), 1));

    // Same start time, so the id decides the order - and the page boundary
    // between them neither loses nor repeats a row.
    assertEquals(List.of("Twin Alpha"), titlesOf(pageOne));
    assertEquals(List.of("Twin Beta"), titlesOf(pageTwo));
  }

  private static Event eventStartingAt(final String title, final Instant startsAt) {
    return Event.draft(
        UUID.randomUUID(),
        title,
        ZoneId.of("Asia/Kolkata"),
        new DateRange(startsAt, startsAt.plusSeconds(3 * 3600)),
        Instant.parse("2027-01-01T00:00:00Z"));
  }

  private static List<String> titlesOf(final EventPage page) {
    return page.events().stream().map(Event::title).toList();
  }
}
