package com.sunsetbet.modules.markets;

import com.sunsetbet.modules.sportsdata.MarketSafetyPort;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Safety response to unreliable input; suspended markets require an explicit trader review to reopen. */
@Service
public class SportsDataMarketSafetyService implements MarketSafetyPort {
    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher events;

    @Autowired public SportsDataMarketSafetyService(JdbcTemplate jdbc,ApplicationEventPublisher events) { this.jdbc = jdbc;this.events=events; }
    public SportsDataMarketSafetyService(JdbcTemplate jdbc) { this(jdbc,event -> {}); }

    @Override
    @Transactional
    public void suspendOpenMarkets(long eventId, String providerKey, String feedType, String reasonCode) {
        List<Long> ids = jdbc.query("SELECT id FROM betting_markets WHERE event_id=? AND status IN ('OPEN','ACTIVE') FOR UPDATE",
                (rs, row) -> rs.getLong(1), eventId);
        for (long marketId : ids) {
            jdbc.update("UPDATE betting_markets SET status='SUSPENDED',version=version+1,updated_at_utc=UTC_TIMESTAMP(6) WHERE id=? AND status IN ('OPEN','ACTIVE')", marketId);
            jdbc.update("INSERT IGNORE INTO sports_data_market_suspensions(market_id,provider_key,feed_type,reason_code,suspended_at_utc) VALUES(?,?,?,?,UTC_TIMESTAMP(6))",
                    marketId, providerKey, feedType, reasonCode);
            events.publishEvent(new com.sunsetbet.modules.odds.MarketAvailabilityChanged(marketId));
        }
    }
}
