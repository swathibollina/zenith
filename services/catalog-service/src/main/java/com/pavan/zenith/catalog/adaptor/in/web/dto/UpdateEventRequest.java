package com.pavan.zenith.catalog.adapter.in.web.dto;

import com.pavan.zenith.catalog.adapter.in.web.validation.FutureDateRange;
import com.pavan.zenith.catalog.adapter.in.web.validation.HasEventDates;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

// DTO for PUT: a full replacement, so it carries every settable field and
// every field is required - same guards as creation.
@FutureDateRange
public record UpdateEventRequest(
    @NotBlank String title,
    @NotBlank String venueTimezone,
    @NotNull Instant startsAt,
    @NotNull Instant endsAt,
    @NotNull Instant salesStartAt)
    implements HasEventDates {}
