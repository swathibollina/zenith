package com.pavan.zenith.catalog.application.port.in;

// Inbound port: "show me one event". A query returns data and changes
// nothing. Since Task 1.9 the answer carries the storage version along with
// the event, so the web layer can print the ETag fingerprint.
public interface GetEventUseCase {

  VersionedEvent get(GetEventQuery query);
}
