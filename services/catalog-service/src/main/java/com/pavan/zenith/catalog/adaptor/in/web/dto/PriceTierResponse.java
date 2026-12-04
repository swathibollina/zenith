package com.pavan.zenith.catalog.adapter.in.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

// DTO: one price tier inside an EventResponse. The domain's TierCode and
// Money stay inside; on the wire a tier is plain text and plain numbers.
public record PriceTierResponse(
    @Schema(description = "Tier name, unique within the event", example = "GOLD") String code,
    @Schema(description = "Price per ticket", example = "149.50") BigDecimal amount,
    @Schema(description = "ISO 4217 currency", example = "INR") String currency) {}
