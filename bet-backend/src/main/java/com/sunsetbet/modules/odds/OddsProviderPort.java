package com.sunsetbet.modules.odds;

import com.sunsetbet.modules.odds.OddsDtos.ProviderMarketOddsRequest;

/** Adapter boundary for licensed odds providers; provider payloads are translated before entry. */
public interface OddsProviderPort {
    void accept(ProviderMarketOddsRequest odds);
}
