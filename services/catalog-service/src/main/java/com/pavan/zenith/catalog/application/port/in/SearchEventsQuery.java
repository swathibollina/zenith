package com.pavan.zenith.catalog.application.port.in;

// Inbound port: "find events matching these filters". Named ...Query rather
// than ...UseCase because it is a pure read - it returns data and must never
// change state. Since Task 1.9 the answer is one page at a time: results in
// (startsAt, id) order plus the cursor for the next page.
public interface SearchEventsQuery {

  EventPage search(SearchEventsCriteria criteria);
}
