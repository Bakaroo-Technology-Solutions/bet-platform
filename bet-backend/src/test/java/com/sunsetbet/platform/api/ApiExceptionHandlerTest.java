package com.sunsetbet.platform.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.context.support.StaticMessageSource;
import java.util.Locale;

class ApiExceptionHandlerTest {
    private final StaticMessageSource messages = new StaticMessageSource();
    private final ApiExceptionHandler handler = new ApiExceptionHandler(messages);

    @Test
    void includesCorrelationIdWithoutExposingExceptionDetails() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/private");
        request.setAttribute(RequestCorrelationFilter.REQUEST_ATTRIBUTE, "safe-trace-id");

        var problem = handler.handleUnexpected(new IllegalStateException("sensitive internal detail"), request);

        assertEquals("safe-trace-id", problem.getProperties().get("correlationId"));
        assertEquals("INTERNAL_ERROR", problem.getProperties().get("code"));
        assertFalse(problem.getDetail().contains("sensitive internal detail"));
    }

    @Test
    void usesLocalizedGenericValidationMessage() {
        messages.addMessage("error.validation", Locale.forLanguageTag("am"), "የጥያቄ ማረጋገጫ አልተሳካም።");
        org.springframework.context.i18n.LocaleContextHolder.setLocale(Locale.forLanguageTag("am"));
        try {
            MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/example");
            var problem = handler.handleValidation(null, request);
            assertEquals("የጥያቄ ማረጋገጫ አልተሳካም።", problem.getDetail());
        } finally { org.springframework.context.i18n.LocaleContextHolder.resetLocaleContext(); }
    }
}
