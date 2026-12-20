package com.sunsetbet.modules.odds;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OddsFeedSafetyService {
    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher events;
    @Autowired public OddsFeedSafetyService(JdbcTemplate jdbc,ApplicationEventPublisher events){this.jdbc=jdbc;this.events=events;}
    public OddsFeedSafetyService(JdbcTemplate jdbc){this(jdbc,event -> {});}

    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void suspendForRejectedFeed(long marketId,String providerKey,String reasonCode){
        Integer exists=jdbc.queryForObject("SELECT COUNT(*) FROM betting_markets WHERE id=?",Integer.class,marketId);
        if(exists==null||exists==0)return;
        int changed=jdbc.update("UPDATE betting_markets SET status='SUSPENDED',version=version+1,updated_at_utc=UTC_TIMESTAMP(6) WHERE id=? AND status='OPEN'",marketId);
        if(changed==1){
            String provider=providerKey==null?"unknown":providerKey.replace("\\","\\\\").replace("\"","\\\"");
            String reason=reasonCode.replace("\\","\\\\").replace("\"","\\\"");
            jdbc.update("INSERT INTO audit_events(action_key,target_type,target_id,outcome,safe_metadata,occurred_at_utc) VALUES('ODDS_FEED_MARKET_SUSPENDED','BETTING_MARKET',?,'SUCCESS',CAST(? AS JSON),UTC_TIMESTAMP(6))",Long.toString(marketId),"{\"providerKey\":\""+provider+"\",\"reasonCode\":\""+reason+"\"}");
            events.publishEvent(new MarketAvailabilityChanged(marketId));
        }
    }
}
