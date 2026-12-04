package com.pavan.zenith.catalog.adapter.in.web.dto;

import com.pavan.zenith.catalog.adapter.in.web.validation.FutureDateRange;
import com.pavan.zenith.catalog.adapter.in.web.validation.HasEventDates;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

// DTO: the exact shape of the JSON body a client sends to create an event.
// Still no behaviour - the annotations are labels, not code. The validation
// engine reads them at the edge and rejects bad bodies with a 400 before
// any domain code runs; the domain re-checks its own rules regardless.
@FutureDateRange
public record CreateEventRequest(
    @Schema(description = "Name shown to buyers", example = "Aurora Nights") @NotBlank String title,
    @Schema(description = "IANA timezone of the venue", example = "Asia/Kolkata") @NotBlank
        String venueTimezone,
    @Schema(description = "When the show starts, UTC", example = "2027-03-01T12:00:00Z") @NotNull
        Instant startsAt,
    @Schema(
            description = "When the show ends, UTC; must be after startsAt",
            example = "2027-03-01T15:00:00Z")
        @NotNull
        Instant endsAt,
    @Schema(description = "When tickets go on sale, UTC", example = "2027-01-01T00:00:00Z") @NotNull
        Instant salesStartAt)
    implements HasEventDates {}
