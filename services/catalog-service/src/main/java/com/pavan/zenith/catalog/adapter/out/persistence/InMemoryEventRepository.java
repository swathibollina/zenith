package com.pavan.zenith.catalog.adapter.out.persistence;

import com.pavan.zenith.catalog.application.port.in.EventCursor;
import com.pavan.zenith.catalog.application.port.in.EventPage;
import com.pavan.zenith.catalog.application.port.in.SearchEventsCriteria;
import com.pavan.zenith.catalog.application.port.out.EventRepository;
import com.pavan.zenith.catalog.domain.model.Event;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

// A fake: a real, working, lightweight implementation of the port - not a
// mock. The whole service ran end to end on this before any database
// existed. Since Task 1.10 it lives on the TEST side: the JPA adapter
// (EventPersistenceAdapter) is the production bean, and this fake stays
// forever as the fast, no-Docker repository the use-case tests run on.
public class InMemoryEventRepository implements EventRepository {

  // ConcurrentHashMap: a HashMap that stays correct when several web
  // requests touch it at the same time.
  private final Map<UUID, Event> store = new ConcurrentHashMap<>();
  private final Map<UUID, Long> versions = new ConcurrentHashMap<>();

  @Override
  public Optional<Event> findById(final UUID id) {
    return Optional.ofNullable(store.get(id));
  }

  @Override
  public void save(final Event event) {
    store.put(event.id(), event);
    // Counts saves, like the version column a real database will keep in
    // Task 1.10 to detect two people editing the same event in parallel.
    // merge: store 1 if absent, otherwise combine the old value with 1
    // using Long::sum (addition) - all in one safe step.
    versions.merge(event.id(), 1L, Long::sum);
  }

  // One fixed, total order: by start time, then by id as the tie-breaker.
  // Total means every event has exactly one place in line - the property
  // keyset pagination stands on.
  private static final Comparator<Event> BY_START_THEN_ID =
      Comparator.comparing((Event event) -> event.dates().start()).thenComparing(Event::id);

  @Override
  public EventPage search(final SearchEventsCriteria criteria) {
    // The limit+1 trick: ask for one row more than the page size. If that
    // extra row exists there IS a next page (and we know where it starts);
    // the extra row itself is never returned.
    final List<Event> rows =
        store.values().stream()
            .filter(event -> matchesTitle(event, criteria.titleContains()))
            .filter(event -> matchesStatus(event, criteria.status()))
            .filter(event -> isAfter(event, criteria.after()))
            .sorted(BY_START_THEN_ID)
            .limit(criteria.limit() + 1L)
            .toList();
    if (rows.size() <= criteria.limit()) {
      return new EventPage(rows, null); // nothing beyond this page
    }
    final List<Event> page = rows.subList(0, criteria.limit());
    final Event last = page.getLast();
    return new EventPage(page, new EventCursor(last.dates().start(), last.id()));
  }

  // The seek: keep only rows strictly beyond the bookmark in the sort order.
  // Later than the bookmark's start time - or the same instant but a larger
  // id (the tie-breaker deciding between same-time events).
  private static boolean isAfter(final Event event, final EventCursor after) {
    if (after == null) {
      return true; // no bookmark: first page, start from the top
    }
    if (event.dates().start().isAfter(after.startsAt())) {
      return true;
    }
    return event.dates().start().equals(after.startsAt()) && event.id().compareTo(after.id()) > 0;
  }

  // Promoted onto the port in Task 1.9: the Get use case now needs the
  // version, so it stopped being a test-only helper. Ports grow only when
  // a use case asks - never because an adapter happens to offer something.
  @Override
  public long versionOf(final UUID id) {
    return versions.getOrDefault(id, 0L);
  }

  private static boolean matchesTitle(final Event event, final String titleContains) {
    if (titleContains == null) {
      return true;
    }
    return event.title().toLowerCase(Locale.ROOT).contains(titleContains.toLowerCase(Locale.ROOT));
  }

  private static boolean matchesStatus(final Event event, final Event.Status status) {
    return status == null || event.status() == status;
  }
}
