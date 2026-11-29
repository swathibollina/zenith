package com.pavan.zenith.catalog.application.port.in;

// Inbound port: "cancel this event" - the use case behind DELETE. A
// command: changes state, returns nothing. Deliberately idempotent:
// cancelling an already-cancelled event is a success, not an error,
// because the state the caller asked for is already true.
public interface CancelEventUseCase {

  void cancel(CancelEventCommand command);
}
