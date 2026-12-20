package com.sunsetbet.modules.odds;

/** Internal domain event, emitted after a market changes public availability. */
public record MarketAvailabilityChanged(long marketId) {}
