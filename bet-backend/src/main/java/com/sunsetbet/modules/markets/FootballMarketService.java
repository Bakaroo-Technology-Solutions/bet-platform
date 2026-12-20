package com.sunsetbet.modules.markets;

import static com.sunsetbet.modules.markets.FootballMarketRules.*;
import static org.springframework.http.HttpStatus.*;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sunsetbet.modules.markets.MarketDtos.*;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class FootballMarketService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final ApplicationEventPublisher events;
    @Autowired public FootballMarketService(JdbcTemplate jdbc,ObjectMapper mapper,ApplicationEventPublisher events){this.jdbc=jdbc;this.mapper=mapper;this.events=events;}
    public FootballMarketService(JdbcTemplate jdbc,ObjectMapper mapper){this(jdbc,mapper,event -> {});}

    @Transactional(readOnly=true)
    public List<TypeView> types(){return jdbc.query("SELECT market_type,display_name,description,outcome_schema,supports_line,supports_match_period FROM market_type_definitions WHERE active=TRUE ORDER BY market_type",(rs,n)->new TypeView(Type.valueOf(rs.getString(1)),rs.getString(2),rs.getString(3),rs.getString(4),rs.getBoolean(5),rs.getBoolean(6)));}

    @Transactional
    public MarketView create(MarketCreateRequest request,long actorId){
        validateRequest(request.marketType(),request.line(),request.matchPeriod(),request.scoringScope(),request.outcomeKeys());
        Integer football=jdbc.query("SELECT COUNT(*) FROM sports_events e JOIN competitions c ON c.id=e.competition_id JOIN sports s ON s.id=c.sport_id WHERE e.id=? AND s.sport_key='football'",(rs,n)->rs.getInt(1),request.eventId()).stream().findFirst().orElse(0);
        if(football==0)throw new ResponseStatusException(NOT_FOUND,"Football event not found");
        try{
            jdbc.update("INSERT INTO betting_markets(event_id,market_key,market_type,status,line_value,match_period,scoring_scope,current_rule_version,created_at_utc,updated_at_utc) VALUES(?,?,?,'CLOSED',?,?,?,NULL,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",request.eventId(),request.marketKey().trim(),request.marketType().name(),request.line(),request.matchPeriod().name(),request.scoringScope().name());
        }catch(org.springframework.dao.DuplicateKeyException e){throw new ResponseStatusException(CONFLICT,"Market key already exists for this event");}
        long marketId=jdbc.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
        for(String raw:request.outcomeKeys()){
            String key=raw.trim().toUpperCase(java.util.Locale.ROOT);
            jdbc.update("INSERT INTO market_outcomes(market_id,outcome_key,label,status) VALUES(?,?,?,'ACTIVE')",marketId,key,label(key));
        }
        insertRule(marketId,1,request.scoringScope(),request.matchPeriod(),request.cancellationRule(),request.marketType(),request.line(),actorId);
        jdbc.update("UPDATE betting_markets SET current_rule_version=1 WHERE id=?",marketId);
        audit(actorId,"MARKET_CREATED",marketId,"{\"marketType\":\""+request.marketType()+"\"}");
        return get(marketId);
    }

    @Transactional(readOnly=true)
    public MarketPage search(Long eventId,Status status,Type marketType,int page,int size){
        if(page<0||size<1||size>100)throw new ResponseStatusException(BAD_REQUEST,"Invalid page or size");
        String where=" WHERE (? IS NULL OR event_id=?) AND (? IS NULL OR status=?) AND (? IS NULL OR market_type=?)";
        Long total=jdbc.queryForObject("SELECT COUNT(*) FROM betting_markets"+where,Long.class,eventId,eventId,status==null?null:status.name(),status==null?null:status.name(),marketType==null?null:marketType.name(),marketType==null?null:marketType.name());
        List<Long> ids=jdbc.query("SELECT id FROM betting_markets"+where+" ORDER BY event_id,id LIMIT ? OFFSET ?",(rs,n)->rs.getLong(1),eventId,eventId,status==null?null:status.name(),status==null?null:status.name(),marketType==null?null:marketType.name(),marketType==null?null:marketType.name(),size,(long)page*size);
        return new MarketPage(ids.stream().map(this::get).toList(),page,size,total==null?0:total);
    }

    @Transactional(readOnly=true)
    public MarketView get(long id){
        List<MarketRow> rows=jdbc.query("SELECT m.id,m.event_id,m.market_key,m.market_type,m.status,m.line_value,m.match_period,m.scoring_scope,m.version,r.id rule_id,r.rule_version,r.scoring_scope rule_scope,r.match_period rule_period,r.cancellation_rule,r.settlement_conditions,r.created_by,r.created_at_utc FROM betting_markets m JOIN market_settlement_rules r ON r.market_id=m.id AND r.rule_version=m.current_rule_version WHERE m.id=?",(rs,n)->new MarketRow(rs.getLong("id"),rs.getLong("event_id"),rs.getString("market_key"),Type.valueOf(rs.getString("market_type")),Status.valueOf(rs.getString("status")),rs.getBigDecimal("line_value"),Period.valueOf(rs.getString("match_period")),ScoringScope.valueOf(rs.getString("scoring_scope")),rs.getLong("version"),new RuleView(rs.getLong("rule_id"),rs.getInt("rule_version"),ScoringScope.valueOf(rs.getString("rule_scope")),Period.valueOf(rs.getString("rule_period")),CancellationRule.valueOf(rs.getString("cancellation_rule")),rs.getString("settlement_conditions"),(Long)rs.getObject("created_by"),rs.getTimestamp("created_at_utc").toInstant())),id);
        if(rows.isEmpty())throw new ResponseStatusException(NOT_FOUND,"Market not found");
        MarketRow m=rows.getFirst();
        List<OutcomeView> outcomes=jdbc.query("SELECT id,outcome_key,label,status FROM market_outcomes WHERE market_id=? ORDER BY outcome_key",(rs,n)->new OutcomeView(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getString(4)),id);
        return new MarketView(m.id(),m.eventId(),m.key(),m.type(),m.status(),m.line(),m.period(),m.scope(),m.version(),m.rule(),outcomes);
    }

    @Transactional
    public MarketView changeRules(long id,long actorId,RuleChangeRequest request){
        MarketView market=get(id);
        if(market.version()!=request.expectedMarketVersion())throw new ResponseStatusException(CONFLICT,"Market was updated by another administrator");
        if(market.status()==Status.SETTLED||market.status()==Status.VOIDED)throw new ResponseStatusException(CONFLICT,"Terminal markets cannot change settlement rules");
        if(market.status()==Status.OPEN)throw new ResponseStatusException(CONFLICT,"Suspend or close the market before changing settlement rules");
        validateRequest(market.marketType(),market.line(),request.matchPeriod(),request.scoringScope(),market.outcomes().stream().map(OutcomeView::key).toList());
        int next=market.currentRule().version()+1;
        insertRule(id,next,request.scoringScope(),request.matchPeriod(),request.cancellationRule(),market.marketType(),market.line(),actorId);
        int updated=jdbc.update("UPDATE betting_markets SET match_period=?,scoring_scope=?,current_rule_version=?,version=version+1,updated_at_utc=UTC_TIMESTAMP(6) WHERE id=? AND version=?",request.matchPeriod().name(),request.scoringScope().name(),next,id,request.expectedMarketVersion());
        if(updated!=1)throw new ResponseStatusException(CONFLICT,"Market was updated by another administrator");
        audit(actorId,"MARKET_RULES_VERSIONED",id,"{\"fromVersion\":"+market.currentRule().version()+",\"toVersion\":"+next+"}");
        return get(id);
    }

    @Transactional
    public MarketView transition(long id,long actorId,TransitionRequest request,boolean settlementAuthority){
        MarketView market=get(id);
        if(request.targetStatus()==Status.SETTLED&&!settlementAuthority)throw new ResponseStatusException(FORBIDDEN,"Settlement permission is required");
        try{validateTransition(market.status(),request.targetStatus());}catch(IllegalArgumentException e){throw new ResponseStatusException(CONFLICT,e.getMessage());}
        int changed=jdbc.update("UPDATE betting_markets SET status=?,version=version+1,updated_at_utc=UTC_TIMESTAMP(6) WHERE id=? AND version=?",request.targetStatus().name(),id,request.expectedVersion());
        if(changed!=1)throw new ResponseStatusException(CONFLICT,"Market was updated by another administrator");
        audit(actorId,"MARKET_STATUS_CHANGED",id,"{\"from\":\""+market.status()+"\",\"to\":\""+request.targetStatus()+"\",\"reason\":\""+escape(request.reasonCode())+"\"}");
        events.publishEvent(new com.sunsetbet.modules.odds.MarketAvailabilityChanged(id));
        return get(id);
    }

    private void insertRule(long marketId,int version,ScoringScope scope,Period period,CancellationRule cancel,Type type,BigDecimal line,long actor){
        String conditions=conditions(type,line,scope,period);
        jdbc.update("INSERT INTO market_settlement_rules(market_id,rule_version,scoring_scope,match_period,cancellation_rule,settlement_conditions,created_by,created_at_utc) VALUES(?,?,?,?,?,CAST(? AS JSON),?,UTC_TIMESTAMP(6))",marketId,version,scope.name(),period.name(),cancel.name(),conditions,actor);
    }
    private static void validateRequest(Type type,BigDecimal line,Period period,ScoringScope scope,List<String> outcomes){try{FootballMarketRules.validate(type,line,period,scope,outcomes);}catch(IllegalArgumentException ex){throw new ResponseStatusException(BAD_REQUEST,ex.getMessage());}}
    private String conditions(Type type,BigDecimal line,ScoringScope scope,Period period){
        try{return mapper.writeValueAsString(java.util.Map.of("algorithm",algorithm(type),"line",line==null?"NONE":line.toPlainString(),"officialResultRequired",true,"extraTimeIncluded",scope==ScoringScope.INCLUDING_EXTRA_TIME,"matchPeriod",period.name()));}
        catch(JsonProcessingException e){throw new IllegalStateException(e);}
    }
    private static String algorithm(Type type){return switch(type){case FULL_TIME_RESULT->"FOOTBALL_1X2";case DOUBLE_CHANCE->"FOOTBALL_DOUBLE_CHANCE";case BOTH_TEAMS_TO_SCORE->"FOOTBALL_BTTS";case TOTAL_GOALS->"FOOTBALL_TOTAL_GOALS";case DRAW_NO_BET->"FOOTBALL_DRAW_NO_BET";case HALF_TIME_RESULT->"FOOTBALL_HALF_TIME_1X2";case ASIAN_HANDICAP->"FOOTBALL_ASIAN_HANDICAP";case CORRECT_SCORE->"FOOTBALL_CORRECT_SCORE";};}
    private static String label(String key){return switch(key){case "HOME"->"Home";case "DRAW"->"Draw";case "AWAY"->"Away";case "YES"->"Yes";case "NO"->"No";case "OVER"->"Over";case "UNDER"->"Under";case "1X"->"Home or draw";case "12"->"Home or away";case "X2"->"Draw or away";default->key;};}
    private static String escape(String value){return value.replace("\\","\\\\").replace("\"","\\\"");}
    private void audit(long actor,String action,long target,String metadata){jdbc.update("INSERT INTO audit_events(actor_user_id,action_key,target_type,target_id,outcome,safe_metadata,occurred_at_utc) VALUES(?,?, 'BETTING_MARKET',?,'SUCCESS',CAST(? AS JSON),UTC_TIMESTAMP(6))",actor,action,Long.toString(target),metadata);}
    private record MarketRow(long id,long eventId,String key,Type type,Status status,BigDecimal line,Period period,ScoringScope scope,long version,RuleView rule){}
}
