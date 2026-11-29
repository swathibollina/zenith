package com.pavan.zenith.catalog.adapter.in.web.validation;

import java.time.Instant;

// The two accessors @FutureDateRange needs. Both request records already
// have methods with these exact names, so implementing this interface costs
// them nothing - and one validator can then guard both records.
public interface HasEventDates {

  Instant startsAt();

  Instant endsAt();
}
