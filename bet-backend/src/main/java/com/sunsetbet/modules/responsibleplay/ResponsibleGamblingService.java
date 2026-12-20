package com.sunsetbet.modules.responsibleplay;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import com.sunsetbet.modules.notifications.NotificationEvent;
import com.sunsetbet.modules.notifications.NotificationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Server-authoritative responsible-gambling restrictions, limits, exclusion and statements. */
@Service
public class ResponsibleGamblingService {
    private final JdbcTemplate jdbc;
    private final Duration increaseCoolingPeriod;
    private NotificationService notifications;
    public ResponsibleGamblingService(JdbcTemplate jdbc,@Value("${app.responsible-gambling.limit-increase-cooling-hours:24}") long coolingHours){this.jdbc=jdbc;this.increaseCoolingPeriod=Duration.ofHours(Math.max(24,coolingHours));}
    @Autowired(required=false) public void setNotificationService(NotificationService service){this.notifications=service;}

    @Transactional(readOnly=true)
    public List<LimitView> limits(long user){return jdbc.query("SELECT limit_type,period_type,amount,currency_code,effective_at_utc FROM responsible_gambling_limits WHERE user_id=? AND effective_at_utc<=UTC_TIMESTAMP(6) AND (expires_at_utc IS NULL OR expires_at_utc>UTC_TIMESTAMP(6)) ORDER BY limit_type,period_type,effective_at_utc DESC",(r,n)->new LimitView(r.getString(1),r.getString(2),r.getBigDecimal(3),r.getString(4),r.getTimestamp(5).toInstant()),user);}

    @Transactional
    public LimitChangeView requestLimit(long user,LimitRequest request){
        String type=normalizeType(request.limitType()),period=normalizePeriod(request.periodType(),type);
        if(request.amount()==null||request.amount().signum()<=0||request.amount().scale()>2)throw bad("Limit amount must be positive and use at most two decimals");
        if("SESSION".equals(type)&&(request.amount().compareTo(BigDecimal.ONE)<0||request.amount().compareTo(BigDecimal.valueOf(1440))>0||request.amount().stripTrailingZeros().scale()>0))throw bad("Session limit must be a whole number of minutes between 1 and 1440");
        lockUser(user);
        Timestamp now=Timestamp.from(Instant.now());
        jdbc.update("UPDATE responsible_gambling_limit_change_requests SET status='CANCELLED' WHERE user_id=? AND status='SCHEDULED' AND limit_type=? AND period_type=?",user,type,period);
        List<BigDecimal> current=jdbc.query("SELECT amount FROM responsible_gambling_limits WHERE user_id=? AND limit_type=? AND period_type=? AND effective_at_utc<=UTC_TIMESTAMP(6) AND (expires_at_utc IS NULL OR expires_at_utc>UTC_TIMESTAMP(6)) ORDER BY effective_at_utc DESC LIMIT 1",(r,n)->r.getBigDecimal(1),user,type,period);
        BigDecimal old=current.isEmpty()?null:current.getFirst();
        boolean increase=old!=null&&request.amount().compareTo(old)>0;
        if(increase){Integer verified=jdbc.queryForObject("SELECT COUNT(*) FROM identity_verification_cases WHERE user_id=? AND status='VERIFIED'",Integer.class,user);if(verified==null||verified==0)throw forbidden("Identity verification is required before increasing a limit");}
        if(!increase)jdbc.update("UPDATE responsible_gambling_limits SET expires_at_utc=UTC_TIMESTAMP(6) WHERE user_id=? AND limit_type=? AND period_type=? AND effective_at_utc<=UTC_TIMESTAMP(6) AND (expires_at_utc IS NULL OR expires_at_utc>UTC_TIMESTAMP(6))",user,type,period);
        Instant effective=Instant.now().plus(increase?increaseCoolingPeriod:Duration.ZERO);
        String currency="SESSION".equals(type)?null:"ETB";
        jdbc.update("INSERT INTO responsible_gambling_limit_change_requests(user_id,limit_type,period_type,current_amount,requested_amount,currency_code,status,requested_at_utc,effective_at_utc) VALUES(?,?,?,?,?,?,?,UTC_TIMESTAMP(6),?)",user,type,period,old,request.amount(),currency,increase?"SCHEDULED":"APPLIED",Timestamp.from(effective));
        long id=jdbc.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
        if(!increase){jdbc.update("INSERT INTO responsible_gambling_limits(user_id,limit_type,period_type,amount,currency_code,effective_at_utc) VALUES(?,?,?,?,?,?)",user,type,period,request.amount(),currency,now);jdbc.update("UPDATE responsible_gambling_limit_change_requests SET applied_at_utc=UTC_TIMESTAMP(6) WHERE id=?",id);}
        audit(user,"RG_LIMIT_"+(increase?"INCREASE_SCHEDULED":"REDUCED"),"RG_LIMIT_CHANGE",id,Map.of("limitType",type,"periodType",period,"effectiveAtUtc",effective.toString()));
        notify(user,NotificationEvent.LIMIT_CHANGE_CONFIRMATION,"RG_LIMIT_CHANGE",Long.toString(id),"RG_LIMIT_CHANGE:"+id);
        return new LimitChangeView(id,type,period,old,request.amount(),increase?"SCHEDULED":"APPLIED",effective);
    }

    @Transactional
    public int applyDueLimitChanges(){List<Map<String,Object>> rows=jdbc.queryForList("SELECT id,user_id,limit_type,period_type,requested_amount,currency_code,effective_at_utc FROM responsible_gambling_limit_change_requests WHERE status='SCHEDULED' AND effective_at_utc<=UTC_TIMESTAMP(6) ORDER BY effective_at_utc,id LIMIT 500 FOR UPDATE SKIP LOCKED");int applied=0;for(Map<String,Object> r:rows){long id=((Number)r.get("id")).longValue(),user=((Number)r.get("user_id")).longValue();jdbc.update("UPDATE responsible_gambling_limits SET expires_at_utc=? WHERE user_id=? AND limit_type=? AND period_type=? AND effective_at_utc<=? AND (expires_at_utc IS NULL OR expires_at_utc>?)",r.get("effective_at_utc"),user,r.get("limit_type"),r.get("period_type"),r.get("effective_at_utc"),r.get("effective_at_utc"));jdbc.update("INSERT INTO responsible_gambling_limits(user_id,limit_type,period_type,amount,currency_code,effective_at_utc) VALUES(?,?,?,?,?,?)",user,r.get("limit_type"),r.get("period_type"),r.get("requested_amount"),r.get("currency_code"),r.get("effective_at_utc"));jdbc.update("UPDATE responsible_gambling_limit_change_requests SET status='APPLIED',applied_at_utc=UTC_TIMESTAMP(6) WHERE id=? AND status='SCHEDULED'",id);audit(user,"RG_LIMIT_INCREASE_APPLIED","RG_LIMIT_CHANGE",id,Map.of());applied++;}return applied;}

    @Transactional
    public RestrictionView coolingOff(long user,long hours){if(hours<24||hours>8760)throw bad("Cooling-off period must be between 24 hours and one year");RestrictionView view=createRestriction(user,"COOLING_OFF",Instant.now().plus(Duration.ofHours(hours)),user,"PLAYER_COOLING_OFF");notify(user,NotificationEvent.COOLING_OFF_CONFIRMATION,"RG_RESTRICTION",Long.toString(user),"COOLING_OFF:"+user+":"+view.startsAtUtc());return view;}

    @Transactional
    public RestrictionView temporaryRestriction(long user,long actor,long hours,String reason){if(hours<1||hours>8760||reason==null||!reason.matches("[A-Z0-9_]{3,64}"))throw bad("Temporary restriction duration or reason is invalid");lockUser(user);RestrictionView view=createRestriction(user,"TEMPORARY",Instant.now().plus(Duration.ofHours(hours)),actor,reason);notify(user,NotificationEvent.ACCOUNT_RESTRICTION,"RG_RESTRICTION",Long.toString(user),"TEMPORARY_RESTRICTION:"+user+":"+view.startsAtUtc());return view;}

    @Transactional
    public RestrictionView selfExclude(long user,Integer days){if(days!=null&&!Set.of(30,90,180,365).contains(days))throw bad("Choose a 30, 90, 180, or 365 day exclusion; omit duration for indefinite exclusion");lockUser(user);Integer current=jdbc.queryForObject("SELECT COUNT(*) FROM self_exclusions WHERE user_id=? AND status='ACTIVE' AND starts_at_utc<=UTC_TIMESTAMP(6) AND (ends_at_utc IS NULL OR ends_at_utc>UTC_TIMESTAMP(6))",Integer.class,user);if(current!=null&&current>0)throw conflict("Self-exclusion is already active");Timestamp end=days==null?null:Timestamp.from(Instant.now().plus(Duration.ofDays(days)));jdbc.update("INSERT INTO self_exclusions(user_id,status,starts_at_utc,ends_at_utc,requested_at_utc) VALUES(?,'ACTIVE',UTC_TIMESTAMP(6),?,UTC_TIMESTAMP(6))",user,end);jdbc.update("UPDATE customer_profiles SET player_status='SELF_EXCLUDED',version=version+1,updated_at_utc=UTC_TIMESTAMP(6) WHERE user_id=? AND player_status NOT IN ('CLOSED','BLOCKED')",user);cancelPromotions(user);long id=jdbc.queryForObject("SELECT LAST_INSERT_ID()",Long.class);audit(user,"SELF_EXCLUSION_STARTED","SELF_EXCLUSION",id,Map.of("indefinite",days==null));notify(user,NotificationEvent.SELF_EXCLUSION_CONFIRMATION,"SELF_EXCLUSION",Long.toString(id),"SELF_EXCLUSION:"+id);return new RestrictionView("SELF_EXCLUDED",Instant.now(),end==null?null:end.toInstant(),true);}

    @Transactional
    public void closeAccount(long user){lockUser(user);jdbc.update("UPDATE customer_profiles SET player_status='CLOSED',version=version+1,updated_at_utc=UTC_TIMESTAMP(6) WHERE user_id=? AND player_status<>'CLOSED'",user);cancelPromotions(user);audit(user,"PLAYER_ACCOUNT_CLOSED","PLAYER",user,Map.of("playerRequested",true));}

    @Transactional(readOnly=true)
    public List<SupportResource> resources(long user){String language=jdbc.queryForObject("SELECT COALESCE((SELECT preferred_language FROM customer_profiles WHERE user_id=?),'en')",String.class,user);return jdbc.query("SELECT title,description,internal_path FROM responsible_gambling_support_resources WHERE country_code=(SELECT country_code FROM customer_profiles WHERE user_id=?) AND language_code IN (?, 'en') AND active=TRUE ORDER BY language_code=? DESC,resource_key",(r,n)->new SupportResource(r.getString(1),r.getString(2),r.getString(3)),user,language,language);}

    @Transactional(readOnly=true)
    public Map<String,Object> activity(long user,Instant from,Instant to,int page,int size){if(from==null||to==null||from.isAfter(to)||Duration.between(from,to).toDays()>366||page<0||size<1||size>100)throw bad("Invalid activity statement range or pagination");String sql="SELECT activityType,amount,currency,status,occurredAtUtc FROM (SELECT 'DEPOSIT' activityType,amount,currency_code currency,status,created_at_utc occurredAtUtc FROM deposit_requests WHERE user_id=? AND created_at_utc>=? AND created_at_utc<? UNION ALL SELECT 'WITHDRAWAL',amount,currency_code,status,created_at_utc FROM withdrawal_requests WHERE user_id=? AND created_at_utc>=? AND created_at_utc<? UNION ALL SELECT 'BET',stake,currency_code,status,placed_at_utc FROM bet_placements WHERE user_id=? AND placed_at_utc>=? AND placed_at_utc<? UNION ALL SELECT CONCAT('BET_',result),payout_amount,currency_code,result,settled_at_utc FROM bet_settlements s JOIN bet_placements p ON p.id=s.placement_id WHERE p.user_id=? AND s.settled_at_utc>=? AND s.settled_at_utc<?) activity ORDER BY occurredAtUtc DESC LIMIT ? OFFSET ?";Timestamp f=Timestamp.from(from),t=Timestamp.from(to);List<Map<String,Object>> rows=jdbc.queryForList(sql,user,f,t,user,f,t,user,f,t,user,f,t,size,page*size);return Map.of("content",rows,"page",page,"size",size,"fromUtc",from,"toUtc",to);}

    @Transactional(readOnly=true)
    public Map<String,Object> adminDashboard(){return jdbc.queryForMap("SELECT (SELECT COUNT(*) FROM self_exclusions WHERE status='ACTIVE' AND starts_at_utc<=UTC_TIMESTAMP(6) AND (ends_at_utc IS NULL OR ends_at_utc>UTC_TIMESTAMP(6))) activeSelfExclusions,(SELECT COUNT(*) FROM responsible_gambling_restrictions WHERE restriction_type='COOLING_OFF' AND starts_at_utc<=UTC_TIMESTAMP(6) AND (ends_at_utc IS NULL OR ends_at_utc>UTC_TIMESTAMP(6))) activeCoolingOffs,(SELECT COUNT(*) FROM responsible_gambling_restrictions WHERE restriction_type='TEMPORARY' AND starts_at_utc<=UTC_TIMESTAMP(6) AND (ends_at_utc IS NULL OR ends_at_utc>UTC_TIMESTAMP(6))) activeTemporaryRestrictions,(SELECT COUNT(*) FROM responsible_gambling_limit_change_requests WHERE status='SCHEDULED') pendingLimitIncreases,(SELECT COUNT(*) FROM customer_profiles WHERE player_status='CLOSED') closedAccounts");}

    @Transactional
    public void assertDepositAllowed(long user,BigDecimal amount){assertNotRestricted(user,"deposit");checkLimit(user,"DEPOSIT",amount,Instant.now());}

    @Transactional
    public void assertBetAllowed(long user,BigDecimal stake,String sessionId){assertNotRestricted(user,"betting");Instant now=Instant.now();checkLimit(user,"STAKE",stake,now);checkLimit(user,"WAGER",stake,now);checkLossLimit(user,stake,now);checkSession(user,sessionId,now);}

    private void checkLimit(long user,String type,BigDecimal amount,Instant now){for(Map<String,Object> limit:activeLimits(user,type)){Instant start=periodStart(String.valueOf(limit.get("period_type")),now);if(start==null)continue;String table="DEPOSIT".equals(type)?"deposit_requests":"bet_placements",date="DEPOSIT".equals(type)?"created_at_utc":"placed_at_utc";String statuses="DEPOSIT".equals(type)?"('PENDING','VERIFIED','REVIEWED','COMPLETED')":"('ACCEPTED','PENDING_SETTLEMENT','SETTLED')";BigDecimal used=jdbc.queryForObject("SELECT COALESCE(SUM(amount),0) FROM "+table+" WHERE user_id=? AND "+date+">=? AND status IN "+statuses,BigDecimal.class,user,Timestamp.from(start));if(used.add(amount).compareTo((BigDecimal)limit.get("amount"))>0){limitReached(user,type,String.valueOf(limit.get("period_type")),now);throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Responsible gambling "+type.toLowerCase(Locale.ROOT)+" limit would be exceeded");}}}

    private void checkLossLimit(long user,BigDecimal proposedStake,Instant now){for(Map<String,Object> limit:activeLimits(user,"LOSS")){Instant start=periodStart(String.valueOf(limit.get("period_type")),now);if(start==null)continue;BigDecimal netLosses=jdbc.queryForObject("SELECT COALESCE(SUM(p.stake-s.payout_amount),0) FROM bet_placements p JOIN bet_settlements s ON s.placement_id=p.id WHERE p.user_id=? AND s.settled_at_utc>=?",BigDecimal.class,user,Timestamp.from(start));if(netLosses.add(proposedStake).compareTo((BigDecimal)limit.get("amount"))>0){limitReached(user,"LOSS",String.valueOf(limit.get("period_type")),now);throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Responsible gambling loss limit would be exceeded");}}}

    private void checkSession(long user,String sessionId,Instant now){List<Map<String,Object>> limits=activeLimits(user,"SESSION");if(limits.isEmpty())return;if(sessionId==null)throw forbidden("An active authenticated session is required");Map<String,Object> l=limits.getFirst();Integer expired=jdbc.queryForObject("SELECT COUNT(*) FROM auth_sessions WHERE id=? AND user_id=? AND created_at_utc<=UTC_TIMESTAMP(6)-INTERVAL ? MINUTE",Integer.class,sessionId,user,((BigDecimal)l.get("amount")).intValue());if(expired==null||expired>0){limitReached(user,"SESSION",String.valueOf(l.get("period_type")),now);throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Responsible gambling session time limit has been reached");}}

    private List<Map<String,Object>> activeLimits(long user,String type){return jdbc.queryForList("SELECT limit_type,period_type,amount FROM responsible_gambling_limits l WHERE user_id=? AND limit_type=? AND effective_at_utc<=UTC_TIMESTAMP(6) AND (expires_at_utc IS NULL OR expires_at_utc>UTC_TIMESTAMP(6)) AND effective_at_utc=(SELECT MAX(x.effective_at_utc) FROM responsible_gambling_limits x WHERE x.user_id=l.user_id AND x.limit_type=l.limit_type AND x.period_type=l.period_type AND x.effective_at_utc<=UTC_TIMESTAMP(6) AND (x.expires_at_utc IS NULL OR x.expires_at_utc>UTC_TIMESTAMP(6)))",user,type);}
    private void assertNotRestricted(long user,String action){Integer denied=jdbc.queryForObject("SELECT (SELECT COUNT(*) FROM self_exclusions WHERE user_id=? AND status='ACTIVE' AND starts_at_utc<=UTC_TIMESTAMP(6) AND (ends_at_utc IS NULL OR ends_at_utc>UTC_TIMESTAMP(6))) +(SELECT COUNT(*) FROM responsible_gambling_restrictions WHERE user_id=? AND starts_at_utc<=UTC_TIMESTAMP(6) AND (ends_at_utc IS NULL OR ends_at_utc>UTC_TIMESTAMP(6))) +(SELECT COUNT(*) FROM customer_profiles WHERE user_id=? AND player_status IN ('SELF_EXCLUDED','SUSPENDED','BLOCKED','CLOSED'))",Integer.class,user,user,user);if(denied!=null&&denied>0)throw forbidden("Account restrictions prevent "+action+"; withdrawals and support remain available");}
    private RestrictionView createRestriction(long user,String type,Instant end,long actor,String reason){jdbc.update("INSERT INTO responsible_gambling_restrictions(user_id,restriction_type,reason_code,starts_at_utc,ends_at_utc,created_by_user_id,created_at_utc) VALUES(?,?,?,UTC_TIMESTAMP(6),?,?,UTC_TIMESTAMP(6))",user,type,reason,Timestamp.from(end),actor);long id=jdbc.queryForObject("SELECT LAST_INSERT_ID()",Long.class);cancelPromotions(user);audit(actor,type+"_STARTED","RG_RESTRICTION",id,Map.of("subjectUserId",user,"endsAtUtc",end.toString()));return new RestrictionView(type,Instant.now(),end,true);}
    private void cancelPromotions(long user){jdbc.update("UPDATE notification_outbox SET status='CANCELLED',version=version+1 WHERE user_id=? AND status='PENDING' AND (channel='MARKETING' OR template_key LIKE 'PROMO%' OR template_key LIKE 'MARKETING%')",user);}
    private void notify(long user,NotificationEvent event,String type,String id,String dedupe){if(notifications!=null)notifications.essential(user,event,type,id,dedupe);}
    private void limitReached(long user,String type,String period,Instant now){if(notifications!=null)notifications.limitReached(user,"LIMIT:"+user+":"+type+":"+period+":"+(now.getEpochSecond()/300));}
    private void lockUser(long user){if(jdbc.query("SELECT id FROM users WHERE id=? FOR UPDATE",(r,n)->r.getLong(1),user).isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Player not found");}
    private void audit(long actor,String action,String type,long id,Map<String,Object> metadata){jdbc.update("INSERT INTO audit_events(actor_user_id,action_key,target_type,target_id,outcome,safe_metadata,occurred_at_utc) VALUES(?,?,?,?, 'SUCCESS',CAST(? AS JSON),UTC_TIMESTAMP(6))",actor,action,type,Long.toString(id),json(metadata));}
    private static String json(Map<String,Object> data){try{return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(data);}catch(Exception e){throw new IllegalArgumentException(e);}}
    private static Instant periodStart(String period,Instant now){return switch(period.toUpperCase(Locale.ROOT)){case "DAILY","DAY"->now.minus(Duration.ofDays(1));case "WEEKLY","WEEK"->now.minus(Duration.ofDays(7));case "MONTHLY","MONTH"->now.minus(Duration.ofDays(30));default->null;};}
    private static String normalizeType(String raw){String t=raw==null?"":raw.toUpperCase(Locale.ROOT);if(!Set.of("DEPOSIT","STAKE","LOSS","SESSION").contains(t))throw bad("Unsupported responsible gambling limit type");return t;}
    private static String normalizePeriod(String raw,String type){String p=raw==null?"":raw.toUpperCase(Locale.ROOT);if("SESSION".equals(type)){if(!Set.of("PER_SESSION","SESSION").contains(p))throw bad("Session limits use PER_SESSION");return "PER_SESSION";}if(!Set.of("DAILY","WEEKLY","MONTHLY").contains(p))throw bad("Financial limits use DAILY, WEEKLY, or MONTHLY periods");return p;}
    private static ResponseStatusException bad(String m){return new ResponseStatusException(HttpStatus.BAD_REQUEST,m);}private static ResponseStatusException forbidden(String m){return new ResponseStatusException(HttpStatus.FORBIDDEN,m);}private static ResponseStatusException conflict(String m){return new ResponseStatusException(HttpStatus.CONFLICT,m);}
    public record LimitRequest(String limitType,String periodType,BigDecimal amount){}
    public record LimitView(String limitType,String periodType,BigDecimal amount,String currency,Instant effectiveAtUtc){}
    public record LimitChangeView(long id,String limitType,String periodType,BigDecimal currentAmount,BigDecimal requestedAmount,String status,Instant effectiveAtUtc){}
    public record RestrictionView(String type,Instant startsAtUtc,Instant endsAtUtc,boolean active){}
    public record SupportResource(String title,String description,String path){}
}
