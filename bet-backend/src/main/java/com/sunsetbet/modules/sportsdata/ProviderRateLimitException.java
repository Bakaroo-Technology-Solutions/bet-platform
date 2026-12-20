package com.sunsetbet.modules.sportsdata;

import java.time.Duration;

/** Adapter signal for HTTP 429 or equivalent provider quota responses. */
public class ProviderRateLimitException extends RuntimeException {
    private final Duration retryAfter;

    public ProviderRateLimitException(Duration retryAfter) {
        super("Provider rate limit reached");
        if(retryAfter==null||retryAfter.isNegative()||retryAfter.isZero()) throw new IllegalArgumentException("retryAfter must be positive");
        this.retryAfter=retryAfter;
    }

    public Duration retryAfter(){return retryAfter;}
}
