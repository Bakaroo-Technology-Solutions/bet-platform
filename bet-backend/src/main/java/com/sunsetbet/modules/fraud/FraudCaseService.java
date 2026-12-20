package com.sunsetbet.modules.fraud;

import static com.sunsetbet.modules.fraud.FraudDtos.*;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sunsetbet.platform.security.PiiProtection;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class FraudCaseService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final PiiProtection pii;
    public FraudCaseService(JdbcTemplate jdbc,ObjectMapper json,PiiProtection pii){this.jdbc=jdbc;this.json=json;this.pii=pii;}

    @Transactional(readOnly=true)
    public Map<String,Object> list(String status,String priority,String search,int page,int size){
        validatePage(page,size);
        String where=" FROM fraud_cases c JOIN fraud_alerts a ON a.id=c.alert_id WHERE (? IS NULL OR c.status=?) AND (? IS NULL OR c.priority=?) AND (? IS NULL OR CAST(c.id AS CHAR)=? OR c.case_type LIKE CONCAT('%',?,'%') OR a.reason_code LIKE CONCAT('%',?,'%'))";
        List<Map<String,Object>> content=jdbc.queryForList("SELECT c.id,c.case_number caseNumber,c.subject_user_id subjectUserId,c.case_type caseType,c.priority,c.status,c.assigned_to_user_id assignedToUserId,c.opened_at_utc openedAtUtc,c.updated_at_utc updatedAtUtc,a.reason_code reasonCode,a.summary,a.confidence,a.detected_at_utc detectedAtUtc"+where+" ORDER BY FIELD(c.priority,'URGENT','HIGH','MEDIUM','LOW'),c.opened_at_utc DESC LIMIT ? OFFSET ?",nil(status),nil(status),nil(priority),nil(priority),nil(search),nil(search),nil(search),nil(search),size,page*size);
        Integer total=jdbc.queryForObject("SELECT COUNT(*)"+where,Integer.class,nil(status),nil(status),nil(priority),nil(priority),nil(search),nil(search),nil(search),nil(search));
        return Map.of("content",content,"page",page,"size",size,"totalElements",total==null?0:total,"totalPages",total==null?0:(total+size-1)/size);
    }

    @Transactional
    public Map<String,Object> alerts(String priority,String rule,String search,int page,int size,long actor){
        validatePage(page,size);
        String where=" FROM fraud_alerts a LEFT JOIN fraud_cases c ON c.alert_id=a.id WHERE (? IS NULL OR a.priority=?) AND (? IS NULL OR a.rule_key=?) AND (? IS NULL OR a.rule_key LIKE CONCAT('%',?,'%') OR a.reason_code LIKE CONCAT('%',?,'%') OR a.summary LIKE CONCAT('%',?,'%'))";
        List<Map<String,Object>> content=jdbc.queryForList("SELECT a.id,a.subject_user_id subjectUserId,a.rule_key ruleKey,a.reason_code reasonCode,a.priority,a.confidence,a.summary,a.detected_at_utc detectedAtUtc,c.id caseId,c.status caseStatus"+where+" ORDER BY FIELD(a.priority,'URGENT','HIGH','MEDIUM','LOW'),a.detected_at_utc DESC LIMIT ? OFFSET ?",nil(priority),nil(priority),nil(rule),nil(rule),nil(search),nil(search),nil(search),nil(search),size,page*size);
        Integer total=jdbc.queryForObject("SELECT COUNT(*)"+where,Integer.class,nil(priority),nil(priority),nil(rule),nil(rule),nil(search),nil(search),nil(search),nil(search));audit(actor,"FRAUD_ALERT_QUEUE_VIEWED",0,Map.of("resultCount",total==null?0:total));
        return Map.of("content",content,"page",page,"size",size,"totalElements",total==null?0:total,"totalPages",total==null?0:(total+size-1)/size);
    }

    @Transactional
    public Map<String,Object> detail(long id,long actor){
        Map<String,Object> c=caseRow(id);
        List<Map<String,Object>> alert=jdbc.queryForList("SELECT id,rule_key ruleKey,reason_code reasonCode,priority,confidence,summary,safe_evidence safeEvidence,detected_at_utc detectedAtUtc FROM fraud_alerts WHERE id=?",c.get("alert_id"));
        List<Map<String,Object>> evidence=jdbc.queryForList("SELECT id,evidence_type evidenceType,evidence_reference reference,safe_metadata safeMetadata,created_at_utc createdAtUtc,description_ciphertext FROM fraud_case_evidence WHERE case_id=? ORDER BY id",id);
        evidence.forEach(row->{byte[] secret=(byte[])row.remove("description_ciphertext");row.put("description",pii.decrypt(secret));});
        List<Map<String,Object>> history=jdbc.queryForList("SELECT h.action_key actionKey,h.from_status fromStatus,h.to_status toStatus,h.reason_code reasonCode,h.occurred_at_utc occurredAtUtc,u.username actor FROM fraud_case_history h LEFT JOIN users u ON u.id=h.actor_user_id WHERE h.case_id=? ORDER BY h.id",id);
        byte[] note=(byte[])c.remove("resolution_note_ciphertext");c.put("resolutionNote",pii.decrypt(note));
        c.put("alert",alert.isEmpty()?Map.of():alert.getFirst());c.put("evidence",evidence);c.put("history",history);
        audit(actor,"FRAUD_CASE_VIEWED",id,Map.of());
        return c;
    }

    @Transactional
    public Map<String,Object> assign(long id,long actor,long assignee,long expectedVersion){
        Map<String,Object> c=lockCase(id); ensureVersion(c,expectedVersion); terminal((String)c.get("status"));
        Integer staff=jdbc.queryForObject("SELECT COUNT(*) FROM users u JOIN user_roles ur ON ur.user_id=u.id JOIN role_permissions rp ON rp.role_id=ur.role_id JOIN permissions p ON p.id=rp.permission_id WHERE u.id=? AND u.status='ACTIVE' AND p.permission_key='FRAUD_CASE_MANAGE'",Integer.class,assignee);
        if(staff==null||staff==0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Assignee must be active and authorized to manage fraud cases");
        String from=(String)c.get("status"),to="ASSIGNED".equals(from)?from:"ASSIGNED";
        int changed=jdbc.update("UPDATE fraud_cases SET assigned_to_user_id=?,status=?,version=version+1,updated_at_utc=UTC_TIMESTAMP(6) WHERE id=? AND version=?",assignee,to,id,expectedVersion);
        if(changed!=1)throw conflict("Fraud case changed; reload before assigning");
        history(id,actor,"ASSIGNED",from,to,"CASE_ASSIGNED",Map.of("assigneeUserId",assignee));audit(actor,"FRAUD_CASE_ASSIGNED",id,Map.of("assigneeUserId",assignee));return safeCaseRow(id);
    }

    @Transactional
    public Map<String,Object> transition(long id,long actor,CaseTransition request){
        Map<String,Object> c=lockCase(id);ensureVersion(c,request.expectedVersion());String from=(String)c.get("status"),to=request.status();
        if(!FraudRulePolicy.allowsTransition(from,to))throw conflict("Fraud case status transition is not allowed");
        if(("RESOLVED".equals(to)||"DISMISSED".equals(to))&&request.reasonCode().isBlank())throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Resolution reason is required");
        byte[] note=request.note()==null||request.note().isBlank()?null:pii.encrypt(clean(request.note()));
        int n=jdbc.update("UPDATE fraud_cases SET status=?,resolution_code=IF(? IN ('RESOLVED','DISMISSED'),?,resolution_code),resolution_note_ciphertext=IF(? IN ('RESOLVED','DISMISSED'),?,resolution_note_ciphertext),resolved_at_utc=IF(? IN ('RESOLVED','DISMISSED'),UTC_TIMESTAMP(6),NULL),version=version+1,updated_at_utc=UTC_TIMESTAMP(6) WHERE id=? AND version=?",to,to,request.reasonCode(),to,note,to,id,request.expectedVersion());
        if(n!=1)throw conflict("Fraud case changed; reload before updating");
        history(id,actor,"STATUS_CHANGED",from,to,request.reasonCode(),Map.of());audit(actor,"FRAUD_CASE_"+to,id,Map.of("reasonCode",request.reasonCode()));return safeCaseRow(id);
    }

    @Transactional
    public Map<String,Object> addEvidence(long id,long actor,Evidence request){
        Map<String,Object> c=lockCase(id);terminal((String)c.get("status"));Map<String,Object> metadata=safeMetadata(request.safeMetadata());
        jdbc.update("INSERT INTO fraud_case_evidence(case_id,added_by_user_id,evidence_type,evidence_reference,description_ciphertext,safe_metadata,created_at_utc) VALUES(?,?,?,?,?,CAST(? AS JSON),UTC_TIMESTAMP(6))",id,actor,request.evidenceType(),safeReference(request.reference()),pii.encrypt(clean(request.description())),encode(metadata));
        history(id,actor,"EVIDENCE_ADDED",(String)c.get("status"),(String)c.get("status"),request.evidenceType(),Map.of());audit(actor,"FRAUD_CASE_EVIDENCE_ADDED",id,Map.of("evidenceType",request.evidenceType()));return Map.of("caseId",id,"evidenceCount",jdbc.queryForObject("SELECT COUNT(*) FROM fraud_case_evidence WHERE case_id=?",Integer.class,id));
    }

    @Transactional(readOnly=true)
    public List<RuleView> rules(){return jdbc.query("SELECT rule_key,description,enabled,threshold_count,window_minutes,priority,version FROM fraud_detection_rules ORDER BY rule_key",(r,n)->new RuleView(r.getString(1),r.getString(2),r.getBoolean(3),r.getInt(4),r.getInt(5),r.getString(6),r.getLong(7)));}

    @Transactional
    public RuleView updateRule(String key,long actor,RuleUpdate request){
        int changed=jdbc.update("UPDATE fraud_detection_rules SET enabled=?,threshold_count=?,window_minutes=?,priority=?,version=version+1,updated_by_user_id=?,updated_at_utc=UTC_TIMESTAMP(6) WHERE rule_key=? AND version=?",request.enabled(),request.thresholdCount(),request.windowMinutes(),request.priority(),actor,key,request.expectedVersion());
        if(changed!=1)throw conflict("Fraud rule changed or was not found; reload before updating");
        jdbc.update("INSERT INTO audit_events(actor_user_id,action_key,target_type,target_id,outcome,safe_metadata,occurred_at_utc) VALUES(?,'FRAUD_RULE_CHANGED','FRAUD_RULE',?,'SUCCESS',JSON_OBJECT('enabled',?,'thresholdCount',?,'windowMinutes',?,'priority',?),UTC_TIMESTAMP(6))",actor,key,request.enabled(),request.thresholdCount(),request.windowMinutes(),request.priority());
        return rules().stream().filter(r->r.ruleKey().equals(key)).findFirst().orElseThrow();
    }

    Map<String,Object> rule(String key){return jdbc.queryForMap("SELECT rule_key,enabled,threshold_count,window_minutes,priority FROM fraud_detection_rules WHERE rule_key=?",key);}

    @Transactional
    public void createAlert(String rule,String reason,long user,String confidence,String summary,String scope,Map<String,Object> evidence){
        Map<String,Object> config=rule(rule);String priority=(String)config.get("priority");int window=((Number)config.get("window_minutes")).intValue();long bucket=Instant.now().getEpochSecond()/(window*60L);
        String dedupe=sha256(rule+"|"+user+"|"+scope+"|"+bucket);
        jdbc.update("INSERT IGNORE INTO fraud_alerts(subject_user_id,rule_key,reason_code,priority,confidence,summary,safe_evidence,dedupe_key,detected_at_utc) VALUES(?,?,?,?,?,?,CAST(? AS JSON),?,UTC_TIMESTAMP(6))",user,rule,reason,priority,confidence,summary,encode(evidence),dedupe);
        Long alertId=jdbc.queryForObject("SELECT id FROM fraud_alerts WHERE dedupe_key=?",Long.class,dedupe);
        Integer exists=jdbc.queryForObject("SELECT COUNT(*) FROM fraud_cases WHERE alert_id=?",Integer.class,alertId);
        if(exists!=null&&exists>0)return;
        String number=UUID.randomUUID().toString();int inserted=jdbc.update("INSERT IGNORE INTO fraud_cases(case_number,alert_id,subject_user_id,case_type,priority,status,opened_at_utc,updated_at_utc) VALUES(?,?,?,? ,?,'OPEN',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",number,alertId,user,rule,priority);if(inserted==0)return;
        Long caseId=jdbc.queryForObject("SELECT id FROM fraud_cases WHERE case_number=?",Long.class,number);
        jdbc.update("INSERT INTO fraud_case_history(case_id,actor_user_id,action_key,from_status,to_status,reason_code,safe_metadata,occurred_at_utc) VALUES(?,NULL,'AUTO_OPENED',NULL,'OPEN',?,CAST(? AS JSON),UTC_TIMESTAMP(6))",caseId,reason,encode(Map.of("ruleKey",rule,"confidence",confidence)));
    }

    private Map<String,Object> lockCase(long id){try{return jdbc.queryForMap("SELECT id,alert_id,subject_user_id subjectUserId,case_type caseType,priority,status,assigned_to_user_id assignedToUserId,resolution_code resolutionCode,resolution_note_ciphertext,opened_at_utc openedAtUtc,updated_at_utc updatedAtUtc,resolved_at_utc resolvedAtUtc,version FROM fraud_cases WHERE id=? FOR UPDATE",id);}catch(org.springframework.dao.EmptyResultDataAccessException e){throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Fraud case not found");}}
    private Map<String,Object> caseRow(long id){try{return jdbc.queryForMap("SELECT id,alert_id,case_number caseNumber,subject_user_id subjectUserId,case_type caseType,priority,status,assigned_to_user_id assignedToUserId,resolution_code resolutionCode,resolution_note_ciphertext,opened_at_utc openedAtUtc,updated_at_utc updatedAtUtc,resolved_at_utc resolvedAtUtc,version FROM fraud_cases WHERE id=?",id);}catch(org.springframework.dao.EmptyResultDataAccessException e){throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Fraud case not found");}}
    private Map<String,Object> safeCaseRow(long id){Map<String,Object> row=caseRow(id);byte[] note=(byte[])row.remove("resolution_note_ciphertext");row.put("resolutionNote",pii.decrypt(note));return row;}
    private void history(long id,long actor,String action,String from,String to,String reason,Map<String,Object> metadata){jdbc.update("INSERT INTO fraud_case_history(case_id,actor_user_id,action_key,from_status,to_status,reason_code,safe_metadata,occurred_at_utc) VALUES(?,?,?,?,?,?,CAST(? AS JSON),UTC_TIMESTAMP(6))",id,actor,action,from,to,reason,encode(metadata));}
    private void audit(long actor,String action,long id,Map<String,Object> metadata){jdbc.update("INSERT INTO audit_events(actor_user_id,action_key,target_type,target_id,outcome,safe_metadata,occurred_at_utc) VALUES(?,?, 'FRAUD_CASE',?,'SUCCESS',CAST(? AS JSON),UTC_TIMESTAMP(6))",actor,action,Long.toString(id),encode(metadata));}
    private static void ensureVersion(Map<String,Object> row,long expected){if(((Number)row.get("version")).longValue()!=expected)throw conflict("Fraud case changed; reload before updating");}
    private static void terminal(String status){if("RESOLVED".equals(status)||"DISMISSED".equals(status))throw conflict("Closed fraud cases cannot be changed");}
    private static void validatePage(int page,int size){if(page<0||size<1||size>100)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid page or size");}
    private static String clean(String s){if(s==null||s.isBlank()||s.length()>500||s.chars().anyMatch(Character::isISOControl))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Case note must be plain text up to 500 characters");return s.trim();}
    private static String safeReference(String value){if(value==null||value.isBlank())return null;if(!value.matches("[A-Za-z0-9._:/-]{1,140}")||value.contains(".."))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Evidence reference is invalid");return value;}
    private static Map<String,Object> safeMetadata(Map<String,Object> input){if(input==null||input.isEmpty())return Map.of();if(input.size()>10)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Evidence metadata has too many fields");Map<String,Object> safe=new LinkedHashMap<>();for(var entry:input.entrySet()){String key=entry.getKey();Object value=entry.getValue();if(key==null||!key.matches("[A-Za-z][A-Za-z0-9_]{0,39}")||key.matches("(?i).*(name|phone|email|address|ip|device|password|token|account|identity).*"))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Sensitive or unsupported evidence metadata field");if(!(value instanceof String||value instanceof Number||value instanceof Boolean))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Evidence metadata values must be scalar");if(value instanceof String s&&s.length()>120)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Evidence metadata value is too long");safe.put(key,value);}return safe;}
    private String encode(Object value){try{return json.writeValueAsString(value);}catch(JsonProcessingException e){throw new IllegalArgumentException("Fraud evidence is not serializable",e);}}
    private static String sha256(String s){try{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
    private static Object nil(String s){return s==null||s.isBlank()?null:s;}
    private static ResponseStatusException conflict(String message){return new ResponseStatusException(HttpStatus.CONFLICT,message);}
}
