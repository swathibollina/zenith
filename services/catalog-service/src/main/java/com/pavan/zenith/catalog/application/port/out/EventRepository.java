package com.pavan.zenith.catalog.application.port.out;

import com.pavan.zenith.catalog.application.port.in.EventPage;
import com.pavan.zenith.catalog.application.port.in.SearchEventsCriteria;
import com.pavan.zenith.catalog.domain.model.Event;
import java.util.Optional;
import java.util.UUID;

// Outbound port: what the application NEEDS from storage, shaped by the use
// cases and nothing else. The application owns this interface; technology
// adapters implement it later (Step 3: an in-memory fake, Task 1.10: JPA).
// That direction - business code declares, infrastructure implements - is
// the dependency inversion this whole architecture rests on.
public interface EventRepository {

  // Publish and Get need one event that might not exist; Optional says
  // "might not be there" honestly, where null could be forgotten.
  Optional<Event> findById(UUID id);

  // Create and Publish need to store the current state.
  void save(Event event);

  // How many times this event has been saved. On the port since Task 1.9:
  // the Get use case hands it to the web layer as the ETag fingerprint. In
  // Task 1.10 this becomes a @Version column the database guards itself.
  long versionOf(UUID id);

  // Search needs exactly the filters the use case offers, nothing more.
  // No findAll, no saveAll: a port shaped by what JPA happens to offer
  // would be pointing the wrong way. Paging mechanics (sort by (startsAt,
  // id), seek past the cursor, know whether more rows remain) are storage
  // work, so each adapter implements them - the fake with streams today,
  // Postgres with an indexed seek query in Task 1.10.
  EventPage search(SearchEventsCriteria criteria);
}
