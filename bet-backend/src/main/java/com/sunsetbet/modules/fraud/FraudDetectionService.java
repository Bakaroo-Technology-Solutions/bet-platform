package com.sunsetbet.modules.fraud;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Rule-based signal detection only. Matches open review cases; no account, wallet or bet action is taken. */
@Service
public class FraudDetectionService {
    private final JdbcTemplate jdbc; private final FraudCaseService cases; private final ObjectMapper json;
    public FraudDetectionService(JdbcTemplate jdbc,FraudCaseService cases,ObjectMapper json){this.jdbc=jdbc;this.cases=cases;this.json=json;}

    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void recordSignal(String ruleKey,long userId,String sourceKey,Map<String,Object> safeMetadata){
        Map<String,Object> rule=jdbc.queryForMap("SELECT enabled FROM fraud_detection_rules WHERE rule_key=?",ruleKey);
        if(!Boolean.TRUE.equals(rule.get("enabled")))return;
        String dedupe=hash(ruleKey+"|"+userId+"|"+(sourceKey==null?UUID.randomUUID():sourceKey));
        jdbc.update("INSERT IGNORE INTO fraud_signal_events(rule_key,subject_user_id,dedupe_key,safe_metadata,observed_at_utc) VALUES(?,?,?,CAST(? AS JSON),UTC_TIMESTAMP(6))",ruleKey,userId,dedupe,encode(safeMetadata==null?Map.of():safeMetadata));
    }

    @Transactional
    public int scan(){
        List<Map<String,Object>> rules=jdbc.queryForList("SELECT rule_key,threshold_count,window_minutes FROM fraud_detection_rules WHERE enabled=TRUE");
        Map<String,Map<String,Object>> config=new HashMap<>();rules.forEach(r->config.put((String)r.get("rule_key"),r));int alerts=0;
        alerts+=scanSignalInbox(config);
        alerts+=scanRule(config,"ACCOUNT_CREATION_NETWORK_CLUSTER","SELECT user_id,account_count observed_count,registration_ip_hash scope_key FROM (SELECT p.user_id,p.registration_ip_hash,COUNT(*) OVER(PARTITION BY p.registration_ip_hash) account_count FROM customer_profiles p WHERE p.registration_ip_hash IS NOT NULL AND p.created_at_utc>=UTC_TIMESTAMP(6)-INTERVAL ? MINUTE) x WHERE account_count>=?", "POSSIBLE_ACCOUNT_CREATION_CLUSTER","LOW","Several accounts share a registration network; this is a review signal, not proof of shared control",2);
        alerts+=scanRule(config,"DUPLICATE_IDENTITY_CANDIDATE","SELECT user_id,match_count observed_count,identity_match_hash scope_key FROM (SELECT p.user_id,p.identity_match_hash,COUNT(*) OVER(PARTITION BY p.identity_match_hash) match_count FROM customer_profiles p WHERE p.identity_match_hash IS NOT NULL AND p.created_at_utc>=UTC_TIMESTAMP(6)-INTERVAL ? MINUTE) x WHERE match_count>=?", "POSSIBLE_DUPLICATE_IDENTITY","LOW","A keyed identity fingerprint matched another account; names and birth dates can legitimately coincide",2);
        alerts+=scanRule(config,"SHARED_DEVICE_ACCOUNTS","SELECT s.user_id,g.account_count observed_count,g.device_hash scope_key FROM auth_sessions s JOIN (SELECT SHA2(LOWER(TRIM(device_name)),256) device_hash,COUNT(DISTINCT user_id) account_count FROM auth_sessions WHERE device_name IS NOT NULL AND TRIM(device_name)<>'' AND created_at_utc>=UTC_TIMESTAMP(6)-INTERVAL ? MINUTE GROUP BY SHA2(LOWER(TRIM(device_name)),256) HAVING COUNT(DISTINCT user_id)>=?) g ON g.device_hash=SHA2(LOWER(TRIM(s.device_name)),256) WHERE s.created_at_utc>=UTC_TIMESTAMP(6)-INTERVAL ? MINUTE", "SHARED_DEVICE_REVIEW","LOW","Multiple accounts report the same device label; shared or generic devices are not conclusive evidence",4);
        alerts+=scanRule(config,"SHARED_NETWORK_ACCOUNTS","SELECT s.user_id,g.account_count observed_count,g.network_hash scope_key FROM auth_sessions s JOIN (SELECT SHA2(remote_address,256) network_hash,COUNT(DISTINCT user_id) account_count FROM auth_sessions WHERE remote_address IS NOT NULL AND created_at_utc>=UTC_TIMESTAMP(6)-INTERVAL ? MINUTE GROUP BY SHA2(remote_address,256) HAVING COUNT(DISTINCT user_id)>=?) g ON g.network_hash=SHA2(s.remote_address,256) WHERE s.remote_address IS NOT NULL AND s.created_at_utc>=UTC_TIMESTAMP(6)-INTERVAL ? MINUTE", "SHARED_NETWORK_REVIEW","LOW","Multiple accounts used the same network address; households and shared networks are common",4);
        alerts+=scanRule(config,"UNUSUAL_LOGIN_ACTIVITY","SELECT user_id,COUNT(DISTINCT SHA2(remote_address,256)) observed_count,CONCAT('login:',user_id) scope_key FROM security_audit_events WHERE action_key='LOGIN' AND outcome='SUCCESS' AND remote_address IS NOT NULL AND occurred_at_utc>=UTC_TIMESTAMP(6)-INTERVAL ? MINUTE GROUP BY user_id HAVING observed_count>=?", "MULTIPLE_LOGIN_NETWORKS","MEDIUM","An account had successful logins from several network addresses; location changes are not proof of account compromise",2);
        alerts+=scanRule(config,"ACCOUNT_TAKEOVER_INDICATOR","SELECT s.user_id,COUNT(DISTINCT d.id) observed_count,CONCAT('takeover:',s.user_id) scope_key FROM security_audit_events s JOIN security_audit_events d ON d.user_id=s.user_id AND d.action_key='LOGIN' AND d.outcome='DENIED' AND d.occurred_at_utc<s.occurred_at_utc AND d.occurred_at_utc>=UTC_TIMESTAMP(6)-INTERVAL ? MINUTE AND d.remote_address IS NOT NULL AND s.remote_address IS NOT NULL AND d.remote_address<>s.remote_address WHERE s.action_key='LOGIN' AND s.outcome='SUCCESS' AND s.occurred_at_utc>=UTC_TIMESTAMP(6)-INTERVAL ? MINUTE GROUP BY s.user_id HAVING observed_count>=?", "FAILED_LOGIN_THEN_DISTANT_SUCCESS","HIGH","A successful login followed failed attempts from a different network; review the session and account context",3);
        alerts+=scanRule(config,"DUPLICATE_DEPOSIT_REFERENCE","SELECT d.user_id,COUNT(*) observed_count,CONCAT('payment-reference:',c.provider_key,':',SHA2(c.payment_reference,256)) scope_key FROM payment_provider_callbacks c JOIN deposit_requests d ON d.id=c.deposit_request_id WHERE c.payment_reference IS NOT NULL AND c.received_at_utc>=UTC_TIMESTAMP(6)-INTERVAL ? MINUTE GROUP BY c.provider_key,c.payment_reference,d.user_id HAVING COUNT(*)>=?", "REPEATED_PAYMENT_REFERENCE","MEDIUM","A payment reference was observed repeatedly and needs payment reconciliation review",2);
        alerts+=scanRule(config,"SUSPICIOUS_PAYMENT_PATTERN","SELECT user_id,COUNT(*) observed_count,CONCAT('deposit:',user_id) scope_key FROM deposit_requests WHERE amount>=10000 AND created_at_utc>=UTC_TIMESTAMP(6)-INTERVAL ? MINUTE GROUP BY user_id HAVING observed_count>=?", "REPEATED_HIGH_VALUE_DEPOSITS","MEDIUM","Repeated higher-value deposit requests need a human payment review",2);
        alerts+=scanRule(config,"UNUSUAL_WITHDRAWAL_ACTIVITY","SELECT user_id,COUNT(*) observed_count,CONCAT('withdrawal:',user_id) scope_key FROM withdrawal_requests WHERE created_at_utc>=UTC_TIMESTAMP(6)-INTERVAL ? MINUTE GROUP BY user_id HAVING observed_count>=?", "REPEATED_WITHDRAWAL_REQUESTS","MEDIUM","Several withdrawal requests were made in the configured review window",2);
        alerts+=scanRule(config,"INCONSISTENT_IDENTITY_INFORMATION","SELECT c.user_id,COUNT(*) observed_count,CONCAT('identity-rejections:',c.user_id) scope_key FROM identity_verification_decisions d JOIN identity_verification_cases c ON c.id=d.case_id WHERE d.decision='REJECTED' AND d.decided_at_utc>=UTC_TIMESTAMP(6)-INTERVAL ? MINUTE GROUP BY c.user_id HAVING observed_count>=?", "REPEATED_IDENTITY_REJECTIONS","MEDIUM","Repeated identity verification rejections need a compliance review",2);
        alerts+=scanRule(config,"COORDINATED_BETTING_PATTERN","SELECT p.user_id,cluster.account_count observed_count,CONCAT('outcome:',s.outcome_id) scope_key FROM bet_selections s JOIN bet_placements p ON p.id=s.placement_id JOIN (SELECT s2.outcome_id,COUNT(DISTINCT p2.user_id) account_count FROM bet_selections s2 JOIN bet_placements p2 ON p2.id=s2.placement_id WHERE p2.placed_at_utc>=UTC_TIMESTAMP(6)-INTERVAL ? MINUTE AND p2.status IN ('ACCEPTED','PENDING_SETTLEMENT') GROUP BY s2.outcome_id HAVING COUNT(DISTINCT p2.user_id)>=?) cluster ON cluster.outcome_id=s.outcome_id WHERE p.placed_at_utc>=UTC_TIMESTAMP(6)-INTERVAL ? MINUTE AND p.status IN ('ACCEPTED','PENDING_SETTLEMENT') GROUP BY p.user_id,s.outcome_id,cluster.account_count", "COORDINATED_OUTCOME_ACTIVITY","LOW","Several accounts selected the same outcome in a short interval; popular outcomes can naturally cluster",4);
        return alerts;
    }

    private int scanSignalInbox(Map<String,Map<String,Object>> config){int found=0;for(String key:List.of("DUPLICATE_DEPOSIT_REFERENCE","RESTRICTION_BYPASS_ATTEMPT","SUSPICIOUS_PAYMENT_PATTERN")){Map<String,Object> rule=config.get(key);if(rule==null)continue;int window=((Number)rule.get("window_minutes")).intValue(),threshold=((Number)rule.get("threshold_count")).intValue();List<Map<String,Object>> rows=jdbc.queryForList("SELECT subject_user_id,COUNT(*) observed_count,MIN(dedupe_key) scope_key FROM fraud_signal_events WHERE rule_key=? AND observed_at_utc>=UTC_TIMESTAMP(6)-INTERVAL ? MINUTE AND subject_user_id IS NOT NULL GROUP BY subject_user_id HAVING observed_count>=?",key,window,threshold);for(Map<String,Object> r:rows){long user=((Number)r.get("subject_user_id")).longValue();emit(config,key,user,key,"MEDIUM","Repeated sensitive workflow signals need human review",String.valueOf(r.get("scope_key")),((Number)r.get("observed_count")).longValue());found++;}}return found;}

    private int scanRule(Map<String,Map<String,Object>> config,String key,String sql,String reason,String confidence,String summary,int queryArgs){Map<String,Object> rule=config.get(key);if(rule==null)return 0;int window=((Number)rule.get("window_minutes")).intValue(),threshold=((Number)rule.get("threshold_count")).intValue();Object[] args=queryArgs==3?new Object[]{window,window,threshold}:queryArgs==4?new Object[]{window,threshold,window}:new Object[]{window,threshold};List<Map<String,Object>> rows=jdbc.queryForList(sql,args);for(Map<String,Object> row:rows)emit(config,key,((Number)row.get("user_id")).longValue(),reason,confidence,summary,String.valueOf(row.get("scope_key")),((Number)row.get("observed_count")).longValue());return rows.size();}

    private void emit(Map<String,Map<String,Object>> config,String key,long user,String reason,String confidence,String summary,String scope,long count){
        if(!FraudRulePolicy.thresholdReached(count,((Number)config.get(key).get("threshold_count")).intValue()))return;
        String reviewConfidence=FraudRulePolicy.isNonConclusiveReason(key)?"LOW":confidence;
        cases.createAlert(key,reason,user,reviewConfidence,summary,scope,Map.of("observedCount",count,"windowMinutes",config.get(key).get("window_minutes"),"humanReviewRequired",true));
    }

    private String encode(Object o){try{return json.writeValueAsString(o);}catch(JsonProcessingException e){throw new IllegalStateException(e);}}
    private static String hash(String s){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
}
