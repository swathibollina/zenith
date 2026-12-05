package com.pavan.zenith.catalog.adapter.in.web.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

// One page of the event list as the wire sees it. nextCursor is the opaque
// bookmark (Base64 text) the client sends back to get the following page;
// when it is absent the client has seen everything. NON_NULL makes Jackson
// omit the field entirely instead of writing "nextCursor": null - absence IS
// the done signal.
@JsonInclude(JsonInclude.Include.NON_NULL)
public record EventPageResponse(
    @Schema(description = "The events on this page, oldest start time first")
        List<EventResponse> items,
    @Schema(
            description =
                "Opaque marker for the next page; echo it back in ?cursor=. Absent on the last page")
        String nextCursor) {}
