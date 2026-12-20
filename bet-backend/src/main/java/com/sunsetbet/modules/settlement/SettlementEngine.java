package com.sunsetbet.modules.settlement;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import com.sunsetbet.modules.ledger.LedgerPostingService;
import com.sunsetbet.modules.notifications.NotificationService;
import com.sunsetbet.modules.notifications.NotificationEvent;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Transactional, restart-safe settlement of immutable accepted bet snapshots. */
@Service
public class SettlementEngine {
    private final JdbcTemplate jdbc;
    private final LedgerPostingService ledger;
    private NotificationService notifications;
    @Autowired public SettlementEngine(JdbcTemplate jdbc,LedgerPostingService ledger){this.jdbc=jdbc;this.ledger=ledger;}
    @Autowired(required=false) public void setNotificationService(NotificationService service){this.notifications=service;}
    public SettlementEngine(JdbcTemplate jdbc){this(jdbc,new LedgerPostingService(jdbc));}

    @Transactional
    public void enqueueVerifiedResults(){
        jdbc.update("INSERT IGNORE INTO settlement_jobs(event_id,result_revision,status,attempts,available_at_utc,created_at_utc) SELECT event_id,result_revision,'PENDING',0,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6) FROM sports_event_results WHERE result_status='OFFICIAL' AND verified_at_utc IS NOT NULL");
    }

    @Transactional
    public void process(long jobId){
        List<Job> rows=jdbc.query("SELECT id,event_id,result_revision,status FROM settlement_jobs WHERE id=? FOR UPDATE",(r,n)->new Job(r.getLong(1),r.getLong(2),r.getInt(3),r.getString(4)),jobId);
        if(rows.isEmpty()||"COMPLETED".equals(rows.getFirst().status)||"REVIEW".equals(rows.getFirst().status))return;
        Job job=rows.getFirst();
        try {
            Result result=loadResult(job.eventId,job.revision);
            List<Long> placements=jdbc.query("SELECT DISTINCT p.id FROM bet_placements p JOIN bet_selections s ON s.placement_id=p.id JOIN betting_markets m ON m.id=s.market_id WHERE m.event_id=? AND p.status IN ('ACCEPTED','PENDING_SETTLEMENT','SETTLED','VOIDED') ORDER BY p.id",(r,n)->r.getLong(1),job.eventId);
            for(long placement:placements) settle(placement,job.eventId,job.revision,result,"AUTOMATIC",null,"RESULT:"+job.eventId+":"+job.revision+":"+placement,false);
            jdbc.update("UPDATE settlement_jobs SET status='COMPLETED',completed_at_utc=UTC_TIMESTAMP(6),claimed_at_utc=NULL WHERE id=?",jobId);
        } catch(Review e) {
            jdbc.update("UPDATE settlement_jobs SET status='REVIEW',last_error_code=?,attempts=attempts+1,claimed_at_utc=NULL WHERE id=?",e.code,jobId);
        }
    }

    @Transactional
    public void correctResult(long eventId,SettlementController.ResultCorrection c,long actor){
        if((c.halfTimeHomeScore()==null)!=(c.halfTimeAwayScore()==null))throw bad("Both half-time scores must be supplied together");
        if((c.providerKey()==null)!=(c.providerResultId()==null))throw bad("Provider and external result identifiers must be supplied together");
        if(c.homeScore().stripTrailingZeros().scale()>0||c.awayScore().stripTrailingZeros().scale()>0||(c.halfTimeHomeScore()!=null&&(c.halfTimeHomeScore().stripTrailingZeros().scale()>0||c.halfTimeAwayScore().stripTrailingZeros().scale()>0)))throw bad("Football scores must be whole numbers");
        Map<String,Object> event=jdbc.queryForMap("SELECT status FROM sports_events WHERE id=? FOR UPDATE",eventId);
        if(!"FINISHED".equals(event.get("status")))throw conflict("Only a finished event can receive a result correction");
        Integer current=jdbc.queryForObject("SELECT COALESCE(MAX(result_revision),0) FROM (SELECT result_revision FROM sports_event_results WHERE event_id=? UNION ALL SELECT result_revision FROM sports_event_result_corrections WHERE event_id=?) r",Integer.class,eventId,eventId);
        int revision=current+1;
        jdbc.update("INSERT INTO sports_event_result_corrections(event_id,result_revision,home_score,away_score,half_time_home_score,half_time_away_score,provider_key,provider_result_id,reason_code,verified_by,verified_at_utc) VALUES(?,?,?,?,?,?,?,?,?,?,UTC_TIMESTAMP(6))",eventId,revision,c.homeScore(),c.awayScore(),c.halfTimeHomeScore(),c.halfTimeAwayScore(),c.providerKey(),c.providerResultId(),c.reasonCode(),actor);
        jdbc.update("INSERT INTO settlement_jobs(event_id,result_revision,status,attempts,available_at_utc,created_at_utc) VALUES(?,?,'PENDING',0,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",eventId,revision);
        jdbc.update("INSERT INTO audit_events(actor_user_id,action_key,target_type,target_id,outcome,safe_metadata,occurred_at_utc) VALUES(?,'OFFICIAL_RESULT_CORRECTED','SPORTS_EVENT',?,'SUCCESS',JSON_OBJECT('revision',?,'reasonCode',?),UTC_TIMESTAMP(6))",actor,Long.toString(eventId),revision,c.reasonCode());
    }

    private Result loadResult(long eventId,int revision){
        List<Result> correction=jdbc.query("SELECT home_score,away_score,half_time_home_score,half_time_away_score,verified_at_utc FROM sports_event_result_corrections WHERE event_id=? AND result_revision=?",(r,n)->new Result(r.getBigDecimal(1),r.getBigDecimal(2),r.getBigDecimal(3),r.getBigDecimal(4),"OFFICIAL",r.getTimestamp(5).toInstant()),eventId,revision);
        if(!correction.isEmpty())return correction.getFirst();
        return jdbc.queryForObject("SELECT home_score,away_score,half_time_home_score,half_time_away_score,result_status,verified_at_utc FROM sports_event_results WHERE event_id=? AND result_revision=?",(r,n)->new Result(r.getBigDecimal(1),r.getBigDecimal(2),r.getBigDecimal(3),r.getBigDecimal(4),r.getString(5),r.getTimestamp(6)==null?null:r.getTimestamp(6).toInstant()),eventId,revision);
    }

    @Transactional
    public void requestManual(long placementId,String result,BigDecimal payout,String reason,String key,long maker){
        validateResult(result); if(payout.signum()<0||reason==null||reason.isBlank()||key==null||key.isBlank())throw bad("Settlement result, non-negative payout, reason and idempotency key are required");
        BigDecimal maximum;try{maximum=jdbc.queryForObject("SELECT potential_payout FROM bet_placements WHERE id=?",BigDecimal.class,placementId);}catch(Exception e){throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Bet placement not found");}
        if(payout.compareTo(maximum)>0)throw bad("Manual payout exceeds the accepted potential payout");
        String hash=hash(placementId+"|"+result+"|"+payout.toPlainString()+"|"+reason);
        jdbc.update("INSERT INTO settlement_review_requests(id,placement_id,maker_user_id,requested_result,requested_payout,reason_code,idempotency_key,request_hash,status,created_at_utc) VALUES(?,?,?,?,?,?,?,?, 'PENDING',UTC_TIMESTAMP(6)) ON DUPLICATE KEY UPDATE id=id",UUID.randomUUID().toString(),placementId,maker,result,payout,reason,key,hash);
        String existing=jdbc.queryForObject("SELECT request_hash FROM settlement_review_requests WHERE maker_user_id=? AND idempotency_key=? FOR UPDATE",String.class,maker,key);
        if(!hash.equals(existing))throw conflict("Idempotency key was already used for a different settlement request");
        jdbc.update("INSERT INTO audit_events(actor_user_id,action_key,target_type,target_id,outcome,safe_metadata,occurred_at_utc) VALUES(?,'BET_SETTLEMENT_REQUESTED','BET_PLACEMENT',?,'SUCCESS',JSON_OBJECT('result',?,'reasonCode',?),UTC_TIMESTAMP(6))",maker,Long.toString(placementId),result,reason);
    }

    @Transactional
    public void requestReversal(long placementId,String reason,String key,long maker){
        Integer revisions=jdbc.queryForObject("SELECT COUNT(*) FROM bet_settlement_revisions WHERE placement_id=?",Integer.class,placementId);
        if(revisions==null||revisions==0)throw conflict("Only a previously settled bet can be reversed");
        requestManual(placementId,"VOID",BigDecimal.ZERO,"SETTLEMENT_REVERSAL:"+reason,key,maker);
    }

    @Transactional
    public void approveManual(String requestId,long reviewer){
        Map<String,Object> req; try {req=jdbc.queryForMap("SELECT placement_id,maker_user_id,requested_result,requested_payout,reason_code,status FROM settlement_review_requests WHERE id=? FOR UPDATE",requestId);}catch(Exception e){throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Settlement review request not found");}
        if(!"PENDING".equals(req.get("status")))throw conflict("Settlement request is no longer pending");
        long maker=((Number)req.get("maker_user_id")).longValue(); if(maker==reviewer)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Maker and checker must be different users");
        long placement=((Number)req.get("placement_id")).longValue(); List<Long> event=jdbc.query("SELECT e.id FROM bet_placements p JOIN bet_selections s ON s.placement_id=p.id JOIN betting_markets m ON m.id=s.market_id JOIN sports_events e ON e.id=m.event_id WHERE p.id=? ORDER BY e.id LIMIT 1",(r,n)->r.getLong(1),placement);
        if(event.isEmpty())throw conflict("Bet has no event selection");
        Result neutral=new Result(BigDecimal.ZERO,BigDecimal.ZERO,null,null,"OFFICIAL",Instant.now());
        String reason=(String)req.get("reason_code"); String source=reason.startsWith("SETTLEMENT_REVERSAL:")?"REVERSAL":"MANUAL";
        settle(placement,event.getFirst(),0,neutral,source,reviewer,"MANUAL:"+requestId,true,(String)req.get("requested_result"),(BigDecimal)req.get("requested_payout"),reason);
        jdbc.update("UPDATE settlement_review_requests SET status='APPROVED',reviewer_user_id=?,reviewed_at_utc=UTC_TIMESTAMP(6) WHERE id=?",reviewer,requestId);
        jdbc.update("INSERT INTO audit_events(actor_user_id,action_key,target_type,target_id,outcome,safe_metadata,occurred_at_utc) VALUES(?,'BET_SETTLEMENT_APPROVED','SETTLEMENT_REVIEW',?,'SUCCESS',JSON_OBJECT('placementId',?),UTC_TIMESTAMP(6))",reviewer,requestId,Long.toString(placement));
    }

    @Transactional
    public void rejectManual(String requestId,long reviewer){
        Map<String,Object> req;try{req=jdbc.queryForMap("SELECT maker_user_id,status FROM settlement_review_requests WHERE id=? FOR UPDATE",requestId);}catch(Exception e){throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Settlement review request not found");}
        if(!"PENDING".equals(req.get("status")))throw conflict("Settlement request is no longer pending");
        if(((Number)req.get("maker_user_id")).longValue()==reviewer)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Maker and checker must be different users");
        jdbc.update("UPDATE settlement_review_requests SET status='REJECTED',reviewer_user_id=?,reviewed_at_utc=UTC_TIMESTAMP(6) WHERE id=?",reviewer,requestId);
        jdbc.update("INSERT INTO audit_events(actor_user_id,action_key,target_type,target_id,outcome,safe_metadata,occurred_at_utc) VALUES(?,'BET_SETTLEMENT_REJECTED','SETTLEMENT_REVIEW',?,'SUCCESS',JSON_OBJECT(),UTC_TIMESTAMP(6))",reviewer,requestId);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> exceptions(){return jdbc.queryForList("SELECT item_type,item_id,target_id,status,reason_code,created_at_utc FROM (SELECT 'RESULT_JOB' item_type,CAST(id AS CHAR) item_id,CAST(event_id AS CHAR) target_id,status,last_error_code reason_code,created_at_utc FROM settlement_jobs WHERE status='REVIEW' UNION ALL SELECT 'MANUAL_REVIEW',id,CAST(placement_id AS CHAR),status,reason_code,created_at_utc FROM settlement_review_requests WHERE status='PENDING') reviews ORDER BY created_at_utc DESC LIMIT 200");}

    private void settle(long placement,long event,int resultRevision,Result result,String source,Long actor,String key,boolean forced){
        settle(placement,event,resultRevision,result,source,actor,key,forced,null,null,null);
    }
    private void settle(long placement,long event,int resultRevision,Result result,String source,Long actor,String key,boolean forced,String forcedResult,BigDecimal forcedPayout,String reason){
        Map<String,Object> bet=jdbc.queryForMap("SELECT id,user_id,currency_code,stake,status FROM bet_placements WHERE id=? FOR UPDATE",placement);
        long user=((Number)bet.get("user_id")).longValue(); String currency=(String)bet.get("currency_code"); BigDecimal stake=(BigDecimal)bet.get("stake");
        List<Selection> selections=jdbc.query("SELECT s.id,s.odds_at_placement,s.outcome_key_snapshot,m.market_type,m.line_value,m.status,r.scoring_scope,r.match_period,r.cancellation_rule,e.status event_status,e.id event_id FROM bet_selections s JOIN betting_markets m ON m.id=s.market_id JOIN market_settlement_rules r ON r.market_id=s.market_id AND r.rule_version=s.settlement_rule_version_snapshot JOIN sports_events e ON e.id=m.event_id WHERE s.placement_id=? ORDER BY s.id",(r,n)->new Selection(r.getLong("id"),r.getBigDecimal("odds_at_placement"),r.getString("outcome_key_snapshot"),r.getString("market_type"),r.getBigDecimal("line_value"),r.getString("status"),r.getString("scoring_scope"),r.getString("match_period"),r.getString("cancellation_rule"),r.getString("event_status"),r.getLong("event_id")),placement);
        if(selections.isEmpty())return;
        String aggregate="WON"; BigDecimal factor=BigDecimal.ONE; boolean allVoid=true;
        boolean incomplete=false,hasHalf=false; List<SelectionOutcome> calculated=new ArrayList<>();
        for(Selection s:selections){
            String outcome;
            if(forced) outcome=forcedResult;
            else if(s.eventId==event) outcome=resolve(s,result);
            else {
                List<String> previousOutcome=jdbc.query("SELECT result FROM bet_selection_results WHERE selection_id=? ORDER BY id DESC LIMIT 1",(r,n)->r.getString(1),s.id);
                if(previousOutcome.isEmpty()){incomplete=true;continue;} outcome=previousOutcome.getFirst();
            }
            calculated.add(new SelectionOutcome(s,outcome));
            hasHalf|=outcome.startsWith("HALF_"); factor=factor.multiply(factor(outcome,s.odds)); if(!"VOID".equals(outcome)&&!"PUSH".equals(outcome))allVoid=false;
        }
        for(SelectionOutcome outcome:calculated)if(forced||outcome.selection.eventId==event)jdbc.update("INSERT INTO bet_selection_results(selection_id,result,idempotency_key,recorded_at_utc) VALUES(?,?,?,UTC_TIMESTAMP(6))",outcome.selection.id,outcome.result,key+":SEL:"+outcome.selection.id);
        if(incomplete)return;
        if(forced) { aggregate=forcedResult; factor=forcedPayout.divide(stake,12,RoundingMode.HALF_UP); }
        else if(factor.signum()==0)aggregate="LOST"; else if(factor.compareTo(BigDecimal.ONE)==0)aggregate=allVoid?"VOID":"PUSH"; else if(hasHalf)aggregate=factor.compareTo(BigDecimal.ONE)>0?"HALF_WIN":"HALF_LOSS"; else aggregate="WON";
        BigDecimal payout=(forced?forcedPayout:accumulatorPayout(stake,selections.stream().map(Selection::odds).toList(),selections.stream().map(s->s.eventId==event?resolve(s,result):latestResult(s.id)).toList()));
        int revision=jdbc.queryForObject("SELECT COALESCE(MAX(revision),0)+1 FROM bet_settlement_revisions WHERE placement_id=?",Integer.class,placement);
        List<BigDecimal> previous=jdbc.query("SELECT payout_amount FROM bet_settlement_revisions WHERE placement_id=? ORDER BY revision DESC LIMIT 1",(r,n)->r.getBigDecimal(1),placement);
        BigDecimal prior=previous.isEmpty()?BigDecimal.ZERO:previous.getFirst();
        if(previous.isEmpty()&&"ACCEPTED".equals(bet.get("status"))){
            jdbc.update("INSERT INTO bet_settlements(placement_id,result,payout_amount,currency_code,idempotency_key,settled_at_utc) VALUES(?,?,?,?,?,UTC_TIMESTAMP(6))",placement,aggregate,payout,currency,key);
            int[] changed={0};ledger.mutateWallet(()->changed[0]=jdbc.update("UPDATE wallets SET reserved_balance=reserved_balance-?,available_balance=available_balance+?,version=version+1,updated_at_utc=UTC_TIMESTAMP(6) WHERE user_id=? AND currency_code=? AND reserved_balance>=?",stake,payout,user,currency,stake));
            if(changed[0]!=1)throw conflict("Reserved wallet balance does not cover accepted stake");
            postSettlementJournal(placement,revision,user,currency,stake,payout,key);
        } else {
            BigDecimal delta=payout.subtract(prior);
            if(delta.signum()!=0){int[] changed={0};ledger.mutateWallet(()->changed[0]=jdbc.update("UPDATE wallets SET available_balance=available_balance+?,version=version+1,updated_at_utc=UTC_TIMESTAMP(6) WHERE user_id=? AND currency_code=? AND available_balance+?>=0",delta,user,currency,delta));if(changed[0]!=1)throw conflict("Correction would make the wallet balance negative");postCorrectionJournal(placement,revision,user,currency,stake,prior,payout,key);}
        }
        String revisionSource=previous.isEmpty()?source:(source.equals("REVERSAL")?"REVERSAL":"CORRECTION");
        jdbc.update("INSERT INTO bet_settlement_revisions(placement_id,revision,event_id,result_revision,settlement_result,payout_amount,currency_code,idempotency_key,source_type,actor_user_id,reason_code,supersedes_revision,created_at_utc) VALUES(?,?,?,?,?,?,?,?,?,?,?, ?,UTC_TIMESTAMP(6))",placement,revision,event,resultRevision,aggregate,payout,currency,key,revisionSource,actor,reason,previous.isEmpty()?null:revision-1);
        jdbc.update("UPDATE bet_placements SET status=?,version=version+1 WHERE id=?","VOID".equals(aggregate)?"VOIDED":"SETTLED",placement);
        if(notifications!=null){NotificationEvent notificationEvent=!previous.isEmpty()?NotificationEvent.SETTLEMENT_CORRECTED:"VOID".equals(aggregate)?NotificationEvent.BET_VOIDED:NotificationEvent.BET_SETTLED;String dedupe="SETTLEMENT:"+placement+":"+revision;notifications.essential(user,notificationEvent,"BET_PLACEMENT",Long.toString(placement),dedupe);if("VOID".equals(aggregate))notifications.essential(user,NotificationEvent.REFUND_COMPLETED,"BET_PLACEMENT",Long.toString(placement),dedupe+":REFUND");}
        else jdbc.update("INSERT INTO notification_outbox(user_id,channel,template_key,aggregate_type,aggregate_id,payload,status,created_at_utc,available_at_utc) VALUES(?,'IN_APP','BET_SETTLED','BET_PLACEMENT',?,JSON_OBJECT(), 'PENDING',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",user,Long.toString(placement));
        jdbc.update("INSERT INTO audit_events(actor_user_id,action_key,target_type,target_id,outcome,safe_metadata,occurred_at_utc) VALUES(?,?,'BET_SETTLEMENT',?,'SUCCESS',JSON_OBJECT('result',?,'revision',?,'source',?),UTC_TIMESTAMP(6))",actor,"BET_SETTLED",Long.toString(placement),aggregate,revision,source);
    }

    private void postSettlementJournal(long placement,int revision,long user,String currency,BigDecimal stake,BigDecimal payout,String key){
        List<LedgerPostingService.Line> lines=new ArrayList<>();
        lines.add(new LedgerPostingService.Line("BETTING_LIABILITY",user,"DEBIT",stake));
        if(payout.signum()>0)lines.add(new LedgerPostingService.Line("PLAYER_AVAILABLE",user,"CREDIT",payout));
        if(payout.compareTo(stake)>0)lines.add(new LedgerPostingService.Line("PAYOUT_EXPENSE",null,"DEBIT",payout.subtract(stake)));
        else if(payout.compareTo(stake)<0)lines.add(new LedgerPostingService.Line("OPERATOR_REVENUE",null,"CREDIT",stake.subtract(payout)));
        ledger.post("BET_SETTLEMENT",placement+":"+revision,"SETTLEMENT",key,currency,"Bet settlement",lines,new LedgerPostingService.WalletTransaction(walletId(user,currency),"BET_SETTLEMENT",stake));
    }

    private void postCorrectionJournal(long placement,int revision,long user,String currency,BigDecimal stake,BigDecimal previous,BigDecimal corrected,String key){
        BigDecimal delta=corrected.subtract(previous);List<LedgerPostingService.Line> lines=new ArrayList<>();
        if(delta.signum()>0){
            lines.add(new LedgerPostingService.Line("PLAYER_AVAILABLE",user,"CREDIT",delta));
            BigDecimal reverseRevenue=stake.subtract(previous).max(BigDecimal.ZERO).min(delta);
            if(reverseRevenue.signum()>0)lines.add(new LedgerPostingService.Line("OPERATOR_REVENUE",null,"DEBIT",reverseRevenue));
            BigDecimal expense=delta.subtract(reverseRevenue);if(expense.signum()>0)lines.add(new LedgerPostingService.Line("PAYOUT_EXPENSE",null,"DEBIT",expense));
        }else{
            BigDecimal amount=delta.abs();lines.add(new LedgerPostingService.Line("PLAYER_AVAILABLE",user,"DEBIT",amount));
            BigDecimal reverseExpense=previous.subtract(stake).max(BigDecimal.ZERO).min(amount);
            if(reverseExpense.signum()>0)lines.add(new LedgerPostingService.Line("PAYOUT_EXPENSE",null,"CREDIT",reverseExpense));
            BigDecimal revenue=amount.subtract(reverseExpense);if(revenue.signum()>0)lines.add(new LedgerPostingService.Line("OPERATOR_REVENUE",null,"CREDIT",revenue));
        }
        ledger.post("BET_SETTLEMENT",placement+":"+revision,"CORRECTION",key,currency,"Compensating bet settlement correction",lines,new LedgerPostingService.WalletTransaction(walletId(user,currency),"BET_SETTLEMENT_CORRECTION",delta.abs()));
    }
    private long walletId(long user,String currency){return jdbc.queryForObject("SELECT id FROM wallets WHERE user_id=? AND currency_code=?",Long.class,user,currency);}

    static String resolve(Selection s,Result r){
        if("CANCELLED".equals(s.eventStatus)||"POSTPONED".equals(s.eventStatus))return "VOID";
        if("ABANDONED".equals(s.eventStatus)&&!"VOID_IF_ABANDONED_UNLESS_OFFICIAL".equals(s.cancellation))return "VOID";
        if(!"FINISHED".equals(s.eventStatus)&&!"ABANDONED".equals(s.eventStatus))throw new Review("EVENT_NOT_FINAL");
        BigDecimal h=r.home,a=r.away;
        if("FIRST_HALF".equals(s.period)){if(r.halfHome==null||r.halfAway==null)throw new Review("HALF_TIME_RESULT_MISSING");h=r.halfHome;a=r.halfAway;}
        BigDecimal total=h.add(a); int match=h.compareTo(a); String o=s.outcome.toUpperCase(Locale.ROOT);
        return switch(s.market){
            case "FULL_TIME_RESULT","HALF_TIME_RESULT" -> o.equals("HOME")?(match>0?"WON":"LOST"):o.equals("AWAY")?(match<0?"WON":"LOST"):(match==0?"WON":"LOST");
            case "DOUBLE_CHANCE" -> ((o.equals("1X")&&match>=0)||(o.equals("12")&&match!=0)||(o.equals("X2")&&match<=0))?"WON":"LOST";
            case "BOTH_TEAMS_TO_SCORE" -> ((h.signum()>0&&a.signum()>0)==o.equals("YES"))?"WON":"LOST";
            case "TOTAL_GOALS" -> asian(total.subtract(s.line),o.equals("OVER"));
            case "DRAW_NO_BET" -> match==0?"PUSH":((match>0)==o.equals("HOME"))?"WON":"LOST";
            case "ASIAN_HANDICAP" -> asian(o.equals("HOME")?h.subtract(a).add(s.line):a.subtract(h).subtract(s.line),true);
            case "CORRECT_SCORE" -> o.equals(h.stripTrailingZeros().toPlainString()+"-"+a.stripTrailingZeros().toPlainString())?"WON":"LOST";
            default -> throw new Review("UNSUPPORTED_MARKET");
        };
    }
    private static String asian(BigDecimal margin,boolean over){
        BigDecimal scaled=margin.multiply(new BigDecimal("4"));
        if(scaled.remainder(BigDecimal.ONE).compareTo(BigDecimal.ZERO)!=0)return margin.signum()==0?"PUSH":(margin.signum()>0)==over?"WON":"LOST";
        if(scaled.abs().remainder(new BigDecimal("2")).compareTo(BigDecimal.ONE)==0){
            BigDecimal offset=margin.signum()>=0?new BigDecimal("0.25"):new BigDecimal("-0.25");
            String x=single(margin.subtract(offset),over),y=single(margin.add(offset),over);
            if(x.equals(y))return x;
            return x.equals("WON")||y.equals("WON")?"HALF_WIN":"HALF_LOSS";
        }
        return single(margin,over);
    }
    private static String single(BigDecimal m,boolean over){if(m.signum()==0)return "PUSH";return (m.signum()>0)==over?"WON":"LOST";}
    private static BigDecimal factor(String result,BigDecimal odds){return switch(result){case "WON"->odds;case "HALF_WIN"->BigDecimal.ONE.add(odds).divide(new BigDecimal("2"),12,RoundingMode.HALF_UP);case "HALF_LOSS"->new BigDecimal("0.5");case "VOID","PUSH"->BigDecimal.ONE;default->BigDecimal.ZERO;};}
    static BigDecimal accumulatorPayout(BigDecimal stake,List<BigDecimal> odds,List<String> outcomes){BigDecimal product=BigDecimal.ONE;for(int i=0;i<odds.size();i++)product=product.multiply(factor(outcomes.get(i),odds.get(i)));return stake.multiply(product).setScale(2,RoundingMode.HALF_UP);}
    private String latestResult(long selectionId){return jdbc.query("SELECT result FROM bet_selection_results WHERE selection_id=? ORDER BY id DESC LIMIT 1",(r,n)->r.getString(1),selectionId).stream().findFirst().orElseThrow(()->new Review("SELECTION_RESULT_PENDING"));}
    private static void validateResult(String r){if(!Set.of("WON","LOST","VOID","PUSH","HALF_WIN","HALF_LOSS").contains(r))throw bad("Unsupported settlement result");}
    private static String hash(String value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
    private static ResponseStatusException bad(String s){return new ResponseStatusException(HttpStatus.BAD_REQUEST,s);} private static ResponseStatusException conflict(String s){return new ResponseStatusException(HttpStatus.CONFLICT,s);}
    record Job(long id,long eventId,int revision,String status){} record Result(BigDecimal home,BigDecimal away,BigDecimal halfHome,BigDecimal halfAway,String status,Instant verifiedAt){} record Selection(long id,BigDecimal odds,String outcome,String market,BigDecimal line,String marketStatus,String scope,String period,String cancellation,String eventStatus,long eventId){}
    private record SelectionOutcome(Selection selection,String result){}
    private static final class Review extends RuntimeException{final String code;Review(String c){code=c;}}
}
