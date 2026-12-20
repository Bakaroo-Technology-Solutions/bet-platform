package com.sunsetbet.modules.sportsdata;

import com.sunsetbet.modules.sportsdata.SportsDataContracts.FeedMessage;
import com.sunsetbet.modules.sportsdata.SportsDataContracts.FeedType;

/** Domain-owned translator. Implementations validate provider-neutral data before changing domain state. */
public interface FeedMessageHandler {
    FeedType feedType();
    void handle(FeedMessage message, Long internalEventId);
}
