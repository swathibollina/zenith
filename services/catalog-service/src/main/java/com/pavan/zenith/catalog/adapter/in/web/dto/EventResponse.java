package com.pavan.zenith.catalog.adapter.in.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

// DTO: the exact JSON shape every event-returning endpoint promises.
// Note what is NOT here: no domain Event, no Status enum (status travels
// as plain text), no DateRange (flattened into startsAt/endsAt). Clients
// see this shape and only this shape, whatever the domain looks like.
public record EventResponse(
    @Schema(description = "The event's address-part: /api/events/{id}") UUID id,
    @Schema(example = "Aurora Nights") String title,
    @Schema(description = "DRAFT, PUBLISHED or CANCELLED", example = "PUBLISHED") String status,
    @Schema(example = "Asia/Kolkata") String venueTimezone,
    @Schema(example = "2027-03-01T12:00:00Z") Instant startsAt,
    @Schema(example = "2027-03-01T15:00:00Z") Instant endsAt,
    @Schema(example = "2027-01-01T00:00:00Z") Instant salesStartAt,
    @Schema(description = "Price tiers, empty while none are defined")
        List<PriceTierResponse> tiers) {}
