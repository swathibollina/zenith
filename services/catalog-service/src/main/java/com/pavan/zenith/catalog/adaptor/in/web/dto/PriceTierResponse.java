package com.pavan.zenith.catalog.adapter.in.web.dto;

import java.math.BigDecimal;

// DTO: one price tier inside an EventResponse. The domain's TierCode and
// Money stay inside; on the wire a tier is plain text and plain numbers.
public record PriceTierResponse(String code, BigDecimal amount, String currency) {}
