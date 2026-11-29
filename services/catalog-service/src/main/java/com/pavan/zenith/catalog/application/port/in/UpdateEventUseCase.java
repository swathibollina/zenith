package com.pavan.zenith.catalog.application.port.in;

// Inbound port: "replace this event with this new state" - the use case
// behind PUT. A command: changes state, returns nothing.
public interface UpdateEventUseCase {

  void replace(UpdateEventCommand command);
}
