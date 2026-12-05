package com.pavan.zenith.catalog.adapter.in.web.dto;

import com.pavan.zenith.catalog.adapter.in.web.validation.FutureDateRange;
import com.pavan.zenith.catalog.adapter.in.web.validation.HasEventDates;
import com.pavan.zenith.catalog.adapter.in.web.validation.NullOrNotBlank;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

// DTO for PATCH (JSON Merge Patch): every field may be absent, and absent
// means "leave this one as it is". So nothing is @NotNull here; the string
// fields instead use @NullOrNotBlank ("fine to omit, not fine to blank").
// @FutureDateRange only judges the dates when both are present - its
// validator treats a missing date as "not my business".
@FutureDateRange
public record PatchEventRequest(
    @Schema(
            description = "New name; omit to keep the current one",
            example = "Aurora Nights - Encore")
        @NullOrNotBlank
        String title,
    @Schema(description = "New venue timezone; omit to keep", example = "Asia/Kolkata")
        @NullOrNotBlank
        String venueTimezone,
    @Schema(
            description = "New start, UTC; only together with endsAt",
            example = "2027-05-01T12:00:00Z")
        Instant startsAt,
    @Schema(
            description = "New end, UTC; only together with startsAt",
            example = "2027-05-01T15:00:00Z")
        Instant endsAt,
    @Schema(description = "New sales start, UTC; omit to keep", example = "2027-02-01T00:00:00Z")
        Instant salesStartAt)
    implements HasEventDates {}
