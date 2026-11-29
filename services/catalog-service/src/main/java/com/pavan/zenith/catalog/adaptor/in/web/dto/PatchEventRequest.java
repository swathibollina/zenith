package com.pavan.zenith.catalog.adapter.in.web.dto;

import com.pavan.zenith.catalog.adapter.in.web.validation.FutureDateRange;
import com.pavan.zenith.catalog.adapter.in.web.validation.HasEventDates;
import com.pavan.zenith.catalog.adapter.in.web.validation.NullOrNotBlank;
import java.time.Instant;

// DTO for PATCH (JSON Merge Patch): every field may be absent, and absent
// means "leave this one as it is". So nothing is @NotNull here; the string
// fields instead use @NullOrNotBlank ("fine to omit, not fine to blank").
// @FutureDateRange only judges the dates when both are present - its
// validator treats a missing date as "not my business".
@FutureDateRange
public record PatchEventRequest(
    @NullOrNotBlank String title,
    @NullOrNotBlank String venueTimezone,
    Instant startsAt,
    Instant endsAt,
    Instant salesStartAt)
    implements HasEventDates {}
