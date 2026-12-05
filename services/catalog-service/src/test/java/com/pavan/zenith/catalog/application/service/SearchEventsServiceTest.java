package com.pavan.zenith.catalog.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pavan.zenith.catalog.EventFixtures;
import com.pavan.zenith.catalog.adapter.out.persistence.InMemoryEventRepository;
import com.pavan.zenith.catalog.application.port.in.EventPage;
import com.pavan.zenith.catalog.application.port.in.SearchEventsCriteria;
import com.pavan.zenith.catalog.domain.model.Event;
import org.junit.jupiter.api.Test;

// Query test: the use case delegates to the reading side of the port; the
// filtering behaviour itself is covered by the fake's own test.
class SearchEventsServiceTest {

  private final InMemoryEventRepository repository = new InMemoryEventRepository();
  private final SearchEventsService service = new SearchEventsService(repository);

  @Test
  void unfilteredSearchReturnsEverythingStored() {
    repository.save(draftEvent("Aurora Nights"));
    repository.save(draftEvent("MoonStage Acoustic Evening"));
    repository.save(draftEvent("Aurora Daybreak"));

    EventPage found = service.search(SearchEventsCriteria.unfiltered());

    assertEquals(3, found.events().size());
  }

  @Test
  void titleFilterNarrowsTheResult() {
    repository.save(draftEvent("Aurora Nights"));
    repository.save(draftEvent("MoonStage Acoustic Evening"));
    repository.save(draftEvent("Aurora Daybreak"));

    EventPage found = service.search(new SearchEventsCriteria("aurora", null, null, 20));

    assertEquals(2, found.events().size());
    assertTrue(found.events().stream().allMatch(event -> event.title().contains("Aurora")));
  }

  private static Event draftEvent(final String title) {
    return EventFixtures.anUnpublishedEvent().title(title).build();
  }
}
