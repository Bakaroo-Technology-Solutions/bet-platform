package com.sunsetbet.modules.odds;

import static com.sunsetbet.modules.odds.OddsDtos.*;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class OddsManagementService {
    private final JdbcTemplate jdbc;
    private final SimpMessagingTemplate websocket;
    private final OddsAcceptancePolicy acceptancePolicy;
    private final ApplicationEventPublisher events;
    @Autowired public OddsManagementService(JdbcTemplate jdbc,SimpMessagingTemplate websocket,OddsAcceptancePolicy acceptancePolicy,ApplicationEventPublisher events){this.jdbc=jdbc;this.websocket=websocket;this.acceptancePolicy=acceptancePolicy;this.events=events;}
    public OddsManagementService(JdbcTemplate jdbc,SimpMessagingTemplate websocket){this(jdbc,websocket,new OddsAcceptancePolicy(),event -> {});}

    @TransactionalEventListener
    public void marketAvailabilityChanged(MarketAvailabilityChanged event){publishMarket(event.marketId());}

    @Transactional(readOnly=true)
    public List<PublicMarketOdds> publicOdds(long eventId) {
        List<Long> ids=jdbc.query("SELECT id FROM betting_markets WHERE event_id=? AND status IN ('OPEN','SUSPENDED') ORDER BY id",(r,n)->r.getLong(1),eventId);
        return ids.stream().map(this::publicMarket).filter(Objects::nonNull).toList();
    }

    @Transactional(readOnly=true)
    public PublicMarketOdds publicMarket(long marketId) {
        List<Market> rows=jdbc.query("SELECT id,event_id,market_key,market_type,status FROM betting_markets WHERE id=?",(r,n)->new Market(r.getLong(1),r.getLong(2),r.getString(3),r.getString(4),r.getString(5)),marketId);
        if(rows.isEmpty())return null;
        Market market=rows.getFirst();
        Instant now=Instant.now();
        List<PublicOutcomeOdds> outcomes=jdbc.query("SELECT o.id,o.outcome_key,o.label,c.decimal_odds,c.source_version,c.updated_at_utc,c.expires_at_utc FROM market_outcomes o LEFT JOIN odds_current c ON c.outcome_id=o.id WHERE o.market_id=? AND o.status='ACTIVE' ORDER BY o.id",(r,n)->{
            Timestamp expiry=r.getTimestamp("expires_at_utc"); Timestamp update=r.getTimestamp("updated_at_utc");
            if(r.getBigDecimal("decimal_odds")==null||expiry==null||!expiry.toInstant().isAfter(now))return null;
            return new PublicOutcomeOdds(r.getLong("id"),r.getString("outcome_key"),r.getString("label"),r.getBigDecimal("decimal_odds"),r.getLong("source_version"),update.toInstant(),expiry.toInstant());
        },marketId).stream().filter(Objects::nonNull).toList();
        Instant lastUpdated=outcomes.stream().map(PublicOutcomeOdds::updatedAt).filter(Objects::nonNull).max(Instant::compareTo).orElse(null);
        return new PublicMarketOdds(market.id,market.key,market.type,market.status,lastUpdated,outcomes);
    }

    @Transactional public void updateProviderMarket(ProviderMarketOddsRequest request) {
        if(request==null)throw bad("Provider odds message is incomplete");
        if(request.marketId()<=0||request.providerKey()==null||request.providerKey().isBlank()||request.messageId()==null||request.messageId().isBlank()||request.providerTimestamp()==null||request.outcomes()==null)
            throw bad("Provider odds message is incomplete");
        if(request.providerTimestamp().isAfter(Instant.now().plusSeconds(30)))throw bad("Provider timestamp is in the future");
        Market market=lockMarket(request.marketId());
        Integer duplicate=jdbc.queryForObject("SELECT COUNT(*) FROM odds_history h JOIN market_outcomes o ON o.id=h.outcome_id WHERE o.market_id=? AND h.provider_key=? AND h.provider_message_id=?",Integer.class,market.id,request.providerKey(),request.messageId());
        if(duplicate!=null&&duplicate>0)return; // idempotent replay, serialized by market lock
        if(!market.status.equals("OPEN")&&!market.status.equals("SUSPENDED"))throw conflict("Odds cannot update a closed or terminal market");
        List<Outcome> outcomes=jdbc.query("SELECT o.id,o.outcome_key FROM market_outcomes o WHERE o.market_id=? AND o.status='ACTIVE' ORDER BY o.id FOR UPDATE",(r,n)->new Outcome(r.getLong(1),r.getString(2)),market.id);
        Map<String,BigDecimal> input=request.outcomes();
        if(input.size()!=outcomes.size()||!input.keySet().equals(new HashSet<>(outcomes.stream().map(Outcome::key).toList())))throw bad("Provider odds must contain exactly one price for every active market outcome");
        List<BigDecimal> raw=outcomes.stream().map(o->canonical(input.get(o.key))).toList();
        BigDecimal margin=settings(market.id).margin;
        List<BigDecimal> prices;
        try{prices=OddsCalculation.applyMargin(raw,margin);}catch(IllegalArgumentException e){throw bad(e.getMessage());}
        Instant received=Instant.now();
        long ttl=settings(market.id).ttl;
        for(int i=0;i<outcomes.size();i++){
            Outcome outcome=outcomes.get(i); BigDecimal rawPrice=raw.get(i); BigDecimal price=prices.get(i);
            Current current=currentForUpdate(outcome.id);
            if(current!=null&&current.sourceAt!=null&&request.providerTimestamp().isBefore(current.sourceAt))throw conflict("Stale provider odds update");
            if(current!=null&&current.sourceAt!=null&&request.providerTimestamp().equals(current.sourceAt)&&price.compareTo(current.odds)!=0)throw conflict("Conflicting odds update at the same provider timestamp");
            write(outcome,market,rawPrice,price,margin,"PROVIDER",request.providerKey(),request.messageId(),request.providerTimestamp(),received.plusSeconds(ttl),null,"provider update",UUID.randomUUID());
        }
        events.publishEvent(new MarketAvailabilityChanged(market.id));
    }

    @Transactional
    public PublicMarketOdds manualAdjustment(long outcomeId,ManualOddsRequest request,long actorId) {
        OutcomeMarket om=findOutcome(outcomeId); Market market=lockMarket(om.marketId);
        lockOutcome(outcomeId); // Lock in market -> outcome -> current-price order across all writers.
        if(!market.status.equals("OPEN")&&!market.status.equals("SUSPENDED"))throw conflict("Odds cannot be changed for a closed or terminal market");
        Integer duplicate=jdbc.queryForObject("SELECT COUNT(*) FROM odds_history WHERE change_id=?",Integer.class,request.changeId().toString());
        if(duplicate!=null&&duplicate>0)return publicMarket(market.id);
        Current current=currentForUpdate(outcomeId); long version=current==null?0:current.version;
        if(version!=request.expectedVersion())throw conflict("Odds changed; reload before adjusting");
        BigDecimal price=canonical(request.decimalOdds()); Instant now=Instant.now(); long ttl=settings(market.id).ttl;
        write(new Outcome(outcomeId,om.key),market,price,price,BigDecimal.ZERO,"MANUAL",null,null,now,now.plusSeconds(ttl),actorId,request.reason(),request.changeId());
        audit(actorId,"ODDS_MANUALLY_ADJUSTED",outcomeId,"{\"marketId\":"+market.id+",\"version\":"+(version+1)+",\"reason\":\""+escape(request.reason())+"\"}");
        events.publishEvent(new MarketAvailabilityChanged(market.id));
        return publicMarket(market.id);
    }

    @Transactional
    public void configureMargin(long marketId,MarginRequest request,long actorId) {
        Market market=lockMarket(marketId); Settings old=settings(marketId);
        if(old.version!=request.expectedVersion())throw conflict("Market odds settings changed; reload before updating");
        jdbc.update("INSERT INTO market_odds_settings(market_id,target_margin,expiry_seconds,version,updated_by,updated_at_utc) VALUES(?,?,?,?,?,UTC_TIMESTAMP(6)) ON DUPLICATE KEY UPDATE target_margin=VALUES(target_margin),expiry_seconds=VALUES(expiry_seconds),version=version+1,updated_by=VALUES(updated_by),updated_at_utc=UTC_TIMESTAMP(6)",marketId,request.targetMargin(),request.expirySeconds(),old.version+1,actorId);
        audit(actorId,"ODDS_MARGIN_CHANGED",marketId,"{\"targetMargin\":\""+request.targetMargin().toPlainString()+"\",\"expirySeconds\":"+request.expirySeconds()+"}");
    }

    @Transactional
    public OddsSettingsView oddsSettings(long marketId){
        lockMarket(marketId); Settings value=settings(marketId);
        return new OddsSettingsView(marketId,value.margin,(int)value.ttl,value.version);
    }

    /** Called from a bet-placement transaction; holds the current row lock until that transaction commits. */
    @Transactional
    public AcceptedOdds acceptForPlacement(long outcomeId,BigDecimal quotedPrice,boolean acceptChangedOdds){
        return acceptForPlacement(outcomeId,quotedPrice,acceptChangedOdds,-1);
    }

    /** The client must submit the version it reviewed; newer prices require a fresh review. */
    @Transactional
    public AcceptedOdds acceptForPlacement(long outcomeId,BigDecimal quotedPrice,boolean acceptChangedOdds,long reviewedVersion){
        OutcomeMarket identity=findOutcome(outcomeId); Market market=lockMarket(identity.marketId);
        if(!market.status.equals("OPEN"))throw conflict("Market is unavailable; refresh the bet slip");
        lockOutcome(outcomeId);
        List<AcceptanceRow> rows=jdbc.query("SELECT c.decimal_odds,c.source_version,c.expires_at_utc,COALESCE(m.betting_cutoff_at_utc,e.scheduled_at_utc),e.status FROM odds_current c JOIN market_outcomes o ON o.id=c.outcome_id JOIN betting_markets m ON m.id=o.market_id JOIN sports_events e ON e.id=m.event_id WHERE c.outcome_id=? FOR UPDATE",(r,n)->new AcceptanceRow(r.getBigDecimal(1),r.getLong(2),r.getTimestamp(3).toInstant(),r.getTimestamp(4).toInstant(),r.getString(5)),outcomeId);
        if(rows.isEmpty())throw conflict("Odds are unavailable; refresh the bet slip");
        AcceptanceRow row=rows.getFirst();
        if(!row.expiresAt.isAfter(Instant.now()))throw conflict("Market is unavailable; refresh the bet slip");
        if(!row.cutoffAt.isAfter(Instant.now())||List.of("FINISHED","CANCELLED","ABANDONED","POSTPONED","SUSPENDED").contains(row.eventStatus))throw conflict("Betting cutoff has passed for this event");
        if(reviewedVersion>=0&&row.version!=reviewedVersion)throw conflict("Odds changed after review; refresh and confirm the new quote");
        return new AcceptedOdds(acceptancePolicy.acceptedPrice(quotedPrice,row.price,acceptChangedOdds),row.version);
    }

    @Transactional
    public void expireStaleOdds() {
        List<Long> markets=jdbc.query("SELECT DISTINCT m.id FROM betting_markets m JOIN market_outcomes o ON o.market_id=m.id LEFT JOIN odds_current c ON c.outcome_id=o.id WHERE m.status='OPEN' AND o.status='ACTIVE' AND (c.outcome_id IS NULL OR c.expires_at_utc IS NULL OR c.expires_at_utc<=UTC_TIMESTAMP(6))",(r,n)->r.getLong(1));
        for(long id:markets){int changed=jdbc.update("UPDATE betting_markets SET status='SUSPENDED',version=version+1,updated_at_utc=UTC_TIMESTAMP(6) WHERE id=? AND status='OPEN' AND EXISTS (SELECT 1 FROM market_outcomes o LEFT JOIN odds_current c ON c.outcome_id=o.id WHERE o.market_id=? AND o.status='ACTIVE' AND (c.outcome_id IS NULL OR c.expires_at_utc IS NULL OR c.expires_at_utc<=UTC_TIMESTAMP(6)))",id,id);if(changed==1){jdbc.update("INSERT INTO audit_events(action_key,target_type,target_id,outcome,safe_metadata,occurred_at_utc) VALUES('ODDS_EXPIRED_MARKET_SUSPENDED','BETTING_MARKET',?,'SUCCESS',JSON_OBJECT('reason','ODDS_EXPIRED'),UTC_TIMESTAMP(6))",Long.toString(id));events.publishEvent(new MarketAvailabilityChanged(id));}}
    }

    @Transactional(readOnly=true)
    public List<PublicOutcomeOdds> history(long outcomeId) {
        return jdbc.query("SELECT h.decimal_odds,h.source_version,h.observed_at_utc,h.expires_at_utc,o.outcome_key,o.label FROM odds_history h JOIN market_outcomes o ON o.id=h.outcome_id WHERE h.outcome_id=? ORDER BY h.source_version",(r,n)->new PublicOutcomeOdds(outcomeId,r.getString("outcome_key"),r.getString("label"),r.getBigDecimal("decimal_odds"),r.getLong("source_version"),r.getTimestamp("observed_at_utc").toInstant(),r.getTimestamp("expires_at_utc")==null?null:r.getTimestamp("expires_at_utc").toInstant()),outcomeId);
    }

    private void write(Outcome outcome,Market market,BigDecimal raw,BigDecimal price,BigDecimal margin,String source,String provider,String message,Instant sourceAt,Instant expires,Long actor,String reason,UUID changeId){
        Current current=currentForUpdate(outcome.id); long next=current==null?1:current.version+1;
        Instant now=Instant.now();
        if(current==null)jdbc.update("INSERT INTO odds_current(outcome_id,decimal_odds,source_version,updated_at_utc,source_kind,provider_key,provider_message_id,source_timestamp_utc,expires_at_utc,applied_margin,changed_by,change_reason) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",outcome.id,price,next,Timestamp.from(now),source,provider,message,Timestamp.from(sourceAt),Timestamp.from(expires),margin,actor,reason);
        else jdbc.update("UPDATE odds_current SET decimal_odds=?,source_version=?,updated_at_utc=?,source_kind=?,provider_key=?,provider_message_id=?,source_timestamp_utc=?,expires_at_utc=?,applied_margin=?,changed_by=?,change_reason=? WHERE outcome_id=? AND source_version=?",price,next,Timestamp.from(now),source,provider,message,Timestamp.from(sourceAt),Timestamp.from(expires),margin,actor,reason,outcome.id,current.version);
        jdbc.update("INSERT INTO odds_history(outcome_id,decimal_odds,source_version,observed_at_utc,raw_decimal_odds,source_kind,provider_key,provider_message_id,source_timestamp_utc,applied_margin,changed_by,change_reason,change_id,expires_at_utc) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)",outcome.id,price,next,Timestamp.from(now),raw,source,provider,message,Timestamp.from(sourceAt),margin,actor,reason,changeId.toString(),Timestamp.from(expires));
    }
    private void publishMarket(long id){
        PublicMarketOdds feed=publicMarket(id); if(feed==null)return;
        Market market=market(id);
        for(PublicOutcomeOdds o:feed.outcomes())websocket.convertAndSend("/topic/events/"+market.eventId+"/odds",new OddsChangedMessage(market.eventId,id,market.key,market.type,market.status,o.outcomeId(),o.outcomeKey(),o.label(),o.decimalOdds(),o.version(),o.updatedAt(),o.expiresAt()));
        if(feed.outcomes().isEmpty())websocket.convertAndSend("/topic/events/"+market.eventId+"/odds",new OddsChangedMessage(market.eventId,id,market.key,market.type,market.status,0,"","",null,0,Instant.now(),null));
    }
    private Market lockMarket(long id){List<Market> x=jdbc.query("SELECT id,event_id,market_key,market_type,status FROM betting_markets WHERE id=? FOR UPDATE",(r,n)->new Market(r.getLong(1),r.getLong(2),r.getString(3),r.getString(4),r.getString(5)),id);if(x.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Market not found");return x.getFirst();}
    private Market market(long id){return jdbc.queryForObject("SELECT id,event_id,market_key,market_type,status FROM betting_markets WHERE id=?",(r,n)->new Market(r.getLong(1),r.getLong(2),r.getString(3),r.getString(4),r.getString(5)),id);}
    private OutcomeMarket lockOutcome(long id){List<OutcomeMarket>x=jdbc.query("SELECT market_id,outcome_key FROM market_outcomes WHERE id=? AND status='ACTIVE' FOR UPDATE",(r,n)->new OutcomeMarket(r.getLong(1),r.getString(2)),id);if(x.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Active outcome not found");return x.getFirst();}
    private OutcomeMarket findOutcome(long id){List<OutcomeMarket>x=jdbc.query("SELECT market_id,outcome_key FROM market_outcomes WHERE id=? AND status='ACTIVE'",(r,n)->new OutcomeMarket(r.getLong(1),r.getString(2)),id);if(x.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Active outcome not found");return x.getFirst();}
    private Current currentForUpdate(long id){List<Current>x=jdbc.query("SELECT decimal_odds,source_version,updated_at_utc,source_timestamp_utc FROM odds_current WHERE outcome_id=? FOR UPDATE",(r,n)->new Current(r.getBigDecimal(1),r.getLong(2),r.getTimestamp(3).toInstant(),r.getTimestamp(4)==null?null:r.getTimestamp(4).toInstant()),id);return x.isEmpty()?null:x.getFirst();}
    private Settings settings(long marketId){jdbc.update("INSERT IGNORE INTO market_odds_settings(market_id,target_margin,expiry_seconds,updated_at_utc) VALUES(?,0.050000,120,UTC_TIMESTAMP(6))",marketId);return jdbc.queryForObject("SELECT target_margin,expiry_seconds,version FROM market_odds_settings WHERE market_id=?",(r,n)->new Settings(r.getBigDecimal(1),r.getLong(2),r.getLong(3)),marketId);}
    private void audit(long actor,String action,long target,String json){jdbc.update("INSERT INTO audit_events(actor_user_id,action_key,target_type,target_id,outcome,safe_metadata,occurred_at_utc) VALUES(?,?, 'ODDS',?,'SUCCESS',CAST(? AS JSON),UTC_TIMESTAMP(6))",actor,action,Long.toString(target),json);}
    private static BigDecimal canonical(BigDecimal value){try{return OddsCalculation.canonical(value);}catch(IllegalArgumentException e){throw bad(e.getMessage());}}
    private static ResponseStatusException bad(String s){return new ResponseStatusException(HttpStatus.BAD_REQUEST,s);}
    private static ResponseStatusException conflict(String s){return new ResponseStatusException(HttpStatus.CONFLICT,s);}
    private static String escape(String s){return s.replace("\\","\\\\").replace("\"","\\\"");}
    private record Market(long id,long eventId,String key,String type,String status){}
    private record Outcome(long id,String key){}
    private record OutcomeMarket(long marketId,String key){}
    private record Current(BigDecimal odds,long version,Instant updatedAt,Instant sourceAt){}
    private record Settings(BigDecimal margin,long ttl,long version){}
    private record AcceptanceRow(BigDecimal price,long version,Instant expiresAt,Instant cutoffAt,String eventStatus){}
}
