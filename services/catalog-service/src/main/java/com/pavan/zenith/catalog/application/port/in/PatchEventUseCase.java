package com.pavan.zenith.catalog.application.port.in;

// Inbound port: "apply these partial changes to this event" - the use case
// behind PATCH. A command: changes state, returns nothing.
public interface PatchEventUseCase {

  void patch(PatchEventCommand command);
}
