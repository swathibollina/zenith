package com.pavan.zenith.catalog.adapter.in.web.dto;

import com.pavan.zenith.catalog.adapter.in.web.validation.FutureDateRange;
import com.pavan.zenith.catalog.adapter.in.web.validation.HasEventDates;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

// DTO: the exact shape of the JSON body a client sends to create an event.
// Still no behaviour - the annotations are labels, not code. The validation
// engine reads them at the edge and rejects bad bodies with a 400 before
// any domain code runs; the domain re-checks its own rules regardless.
@FutureDateRange
public record CreateEventRequest(
    @NotBlank String title,
    @NotBlank String venueTimezone,
    @NotNull Instant startsAt,
    @NotNull Instant endsAt,
    @NotNull Instant salesStartAt)
    implements HasEventDates {}
