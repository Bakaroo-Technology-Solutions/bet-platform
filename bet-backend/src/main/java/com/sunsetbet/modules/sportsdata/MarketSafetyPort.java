package com.sunsetbet.modules.sportsdata;

public interface MarketSafetyPort {
    void suspendOpenMarkets(long eventId, String providerKey, String feedType, String reasonCode);
}
