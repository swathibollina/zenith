package com.pavan.zenith.common.web.error;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class TraceIdFilterTest {

  private final TraceIdFilter filter = new TraceIdFilter();

  @Test
  void pinsAnIdForTheWholeRequestAndCleansUpAfterItself() throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest();
    MockHttpServletResponse response = new MockHttpServletResponse();
    AtomicReference<String> seenDuringRequest = new AtomicReference<>();

    filter.doFilter(
        request, response, (req, res) -> seenDuringRequest.set(MDC.get(TraceIdFilter.TRACE_ID)));

    assertNotNull(seenDuringRequest.get(), "the id must exist while the request runs");
    assertEquals(
        seenDuringRequest.get(),
        response.getHeader(TraceIdFilter.TRACE_ID_HEADER),
        "the response header must carry the same id the logs saw");
    assertNull(
        MDC.get(TraceIdFilter.TRACE_ID),
        "the pocket must be empty afterwards - this thread will serve strangers next");
  }

  @Test
  void twoRequestsGetTwoDifferentIds() throws Exception {
    MockHttpServletResponse first = new MockHttpServletResponse();
    MockHttpServletResponse second = new MockHttpServletResponse();

    filter.doFilter(new MockHttpServletRequest(), first, (req, res) -> {});
    filter.doFilter(new MockHttpServletRequest(), second, (req, res) -> {});

    assertNotEquals(
        first.getHeader(TraceIdFilter.TRACE_ID_HEADER),
        second.getHeader(TraceIdFilter.TRACE_ID_HEADER));
  }
}
