package com.pavan.zenith.catalog.application.port.in;

import com.pavan.zenith.catalog.domain.model.Event;
import java.util.List;

// One page of search results plus the bookmark for the next one.
// next == null means "you have seen everything" - the client stops asking.
public record EventPage(List<Event> events, EventCursor next) {

  public EventPage {
    events = List.copyOf(events); // defensive copy: a page is a snapshot, not a live view
  }
}
