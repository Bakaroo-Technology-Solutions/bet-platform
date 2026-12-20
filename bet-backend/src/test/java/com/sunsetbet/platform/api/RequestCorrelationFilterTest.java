package com.sunsetbet.platform.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestCorrelationFilterTest {
    private final RequestCorrelationFilter filter = new RequestCorrelationFilter();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void acceptsBoundedSafeIdAndCleansMdcAfterRequest() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/status");
        request.addHeader(RequestCorrelationFilter.HEADER_NAME, "trace-123:abc");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = (req, res) ->
                assertEquals("trace-123:abc", MDC.get(RequestCorrelationFilter.MDC_KEY));

        filter.doFilterInternal(request, response, chain);

        assertEquals("trace-123:abc", response.getHeader(RequestCorrelationFilter.HEADER_NAME));
        assertEquals("trace-123:abc", request.getAttribute(RequestCorrelationFilter.REQUEST_ATTRIBUTE));
        assertNull(MDC.get(RequestCorrelationFilter.MDC_KEY));
    }

    @Test
    void replacesUnsafeSuppliedId() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/status");
        request.addHeader(RequestCorrelationFilter.HEADER_NAME, "bad\r\nid");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilterInternal(request, response, (req, res) -> { });

        String generatedId = response.getHeader(RequestCorrelationFilter.HEADER_NAME);
        assertNotEquals("bad\r\nid", generatedId);
        assertEquals(generatedId, request.getAttribute(RequestCorrelationFilter.REQUEST_ATTRIBUTE));
        assertEquals(36, generatedId.length());
    }
}
