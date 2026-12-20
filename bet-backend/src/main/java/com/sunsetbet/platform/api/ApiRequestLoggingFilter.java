package com.sunsetbet.platform.api;

import java.io.IOException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Logs only bounded request metadata; query strings, bodies, and credentials are intentionally excluded. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class ApiRequestLoggingFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(ApiRequestLoggingFilter.class);

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith(request.getContextPath() + "/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long startedAt = System.nanoTime();
        try {
            chain.doFilter(request, response);
        } finally {
            long durationMs = (System.nanoTime() - startedAt) / 1_000_000;
            int status = response.getStatus();
            String outcome = status >= 500 ? "failed" : status >= 400 ? "rejected" : "success";
            var event = status >= 500 ? log.atError() : status >= 400 ? log.atWarn() : log.atInfo();
            event.addKeyValue("operation", "http_request")
                    .addKeyValue("outcome", outcome)
                    .addKeyValue("method", request.getMethod())
                    .addKeyValue("status", status)
                    .addKeyValue("durationMs", durationMs)
                    .log("API request completed");
        }
    }
}
