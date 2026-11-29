package com.pavan.zenith.catalog.adapter.in.web.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

// DTO: the exact JSON shape every event-returning endpoint promises.
// Note what is NOT here: no domain Event, no Status enum (status travels
// as plain text), no DateRange (flattened into startsAt/endsAt). Clients
// see this shape and only this shape, whatever the domain looks like.
public record EventResponse(
    UUID id,
    String title,
    String status,
    String venueTimezone,
    Instant startsAt,
    Instant endsAt,
    Instant salesStartAt,
    List<PriceTierResponse> tiers) {}
