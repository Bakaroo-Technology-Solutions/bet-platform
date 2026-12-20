package com.sunsetbet.modules.notifications;

import com.sunsetbet.platform.security.PiiProtection;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Writes notification intent into the business transaction's durable outbox. */
@Service
public class NotificationService {
    private final JdbcTemplate jdbc; private final PiiProtection pii;
    public NotificationService(JdbcTemplate jdbc,PiiProtection pii){this.jdbc=jdbc;this.pii=pii;}

    @Transactional
    public List<Long> essential(long user,NotificationEvent event,String aggregateType,String aggregateId,String idempotencyKey){return enqueue(user,event,aggregateType,aggregateId,idempotencyKey,"ESSENTIAL");}

    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public List<Long> limitReached(long user,String idempotencyKey){return enqueue(user,NotificationEvent.LIMIT_REACHED,"RESPONSIBLE_GAMBLING",Long.toString(user),idempotencyKey,"ESSENTIAL");}

    /** Marketing is opt-in by channel and is also checked against restriction state by the outbox trigger. */
    @Transactional
    public List<Long> marketing(long user,String templateKey,String aggregateType,String aggregateId,String idempotencyKey){return enqueue(user,templateKey,aggregateType,aggregateId,idempotencyKey,"MARKETING");}

    private List<Long> enqueue(long user,Object event,String aggregateType,String aggregateId,String idempotencyKey,String category){
        if(user<=0||aggregateType==null||!aggregateType.matches("[A-Z0-9_]{2,40}")||aggregateId==null||aggregateId.length()>100||idempotencyKey==null||idempotencyKey.isBlank()||idempotencyKey.length()>100)throw bad("Notification event identity is invalid");
        String template=event instanceof NotificationEvent e?e.templateKey():String.valueOf(event).toLowerCase(Locale.ROOT).replace('_','.');
        String locale=jdbc.queryForObject("SELECT COALESCE((SELECT preferred_language FROM customer_profiles WHERE user_id=?),(SELECT preferred_language FROM admin_user_preferences WHERE user_id=?),'en')",String.class,user,user);
        Set<String> channels=new LinkedHashSet<>();
        if("ESSENTIAL".equals(category))channels.add("IN_APP");
        String consentSql="MARKETING".equals(category)?"SELECT channel FROM notification_preferences WHERE user_id=? AND category=? AND enabled=TRUE AND consent_source='PLAYER_SETTINGS' ORDER BY channel":"SELECT channel FROM notification_preferences WHERE user_id=? AND category=? AND enabled=TRUE ORDER BY channel";
        jdbc.query(consentSql,(r,n)->channels.add(r.getString(1)),user,category);
        if("MARKETING".equals(category)){
            Integer restricted=jdbc.queryForObject("SELECT (SELECT COUNT(*) FROM customer_profiles WHERE user_id=? AND player_status IN ('SELF_EXCLUDED','SUSPENDED','BLOCKED','CLOSED'))+(SELECT COUNT(*) FROM self_exclusions WHERE user_id=? AND status='ACTIVE' AND starts_at_utc<=UTC_TIMESTAMP(6) AND (ends_at_utc IS NULL OR ends_at_utc>UTC_TIMESTAMP(6)))+(SELECT COUNT(*) FROM responsible_gambling_restrictions WHERE user_id=? AND starts_at_utc<=UTC_TIMESTAMP(6) AND (ends_at_utc IS NULL OR ends_at_utc>UTC_TIMESTAMP(6)) )",Integer.class,user,user,user);
            if(restricted!=null&&restricted>0)return List.of();
        }
        List<Long> ids=new ArrayList<>();
        for(String channel:channels){if(!Set.of("IN_APP","FCM","EMAIL","SMS").contains(channel))continue;String dedupe=idempotencyKey+":"+channel;if(dedupe.length()>160)dedupe=dedupe.substring(0,160);
            Instant available=nextAllowed(user,channel,Instant.now());
            jdbc.update("INSERT INTO notification_outbox(user_id,channel,template_key,aggregate_type,aggregate_id,payload,status,created_at_utc,available_at_utc,category,deduplication_key,locale_code) VALUES(?,?,?,?,?,'{}','PENDING',UTC_TIMESTAMP(6),?,?,?,?) ON DUPLICATE KEY UPDATE id=id",user,channel,template,aggregateType,aggregateId,java.sql.Timestamp.from(available),category,dedupe,locale==null?"en":locale);
            ids.add(jdbc.queryForObject("SELECT id FROM notification_outbox WHERE deduplication_key=?",Long.class,dedupe));
        }
        return List.copyOf(ids);
    }

    @Transactional
    public Map<String,Object> updatePreferences(long user,List<PreferenceInput> requested){
        Set<String> seen=new HashSet<>();for(PreferenceInput p:requested){if(!Set.of("IN_APP","FCM","EMAIL","SMS").contains(p.channel())||!Set.of("ESSENTIAL","MARKETING").contains(p.category())||!seen.add(p.channel()+":"+p.category()))throw bad("Notification preference is invalid or duplicated");if("IN_APP".equals(p.channel())&&"ESSENTIAL".equals(p.category())&&!p.enabled())throw bad("Essential in-app notifications cannot be disabled");
            if("MARKETING".equals(p.category())&&p.enabled()){Integer restricted=jdbc.queryForObject("SELECT (SELECT COUNT(*) FROM customer_profiles WHERE user_id=? AND player_status IN ('SELF_EXCLUDED','SUSPENDED','BLOCKED','CLOSED'))+(SELECT COUNT(*) FROM self_exclusions WHERE user_id=? AND status='ACTIVE')+(SELECT COUNT(*) FROM responsible_gambling_restrictions WHERE user_id=? AND starts_at_utc<=UTC_TIMESTAMP(6) AND (ends_at_utc IS NULL OR ends_at_utc>UTC_TIMESTAMP(6)))",Integer.class,user,user,user);if(restricted!=null&&restricted>0)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Marketing notifications are unavailable while account restrictions are active");}
            jdbc.update("INSERT INTO notification_preferences(user_id,channel,category,enabled,consent_updated_at_utc,consent_source) VALUES(?,?,?, ?,UTC_TIMESTAMP(6),'PLAYER_SETTINGS') ON DUPLICATE KEY UPDATE enabled=VALUES(enabled),consent_updated_at_utc=UTC_TIMESTAMP(6),consent_source='PLAYER_SETTINGS',version=version+1",user,p.channel(),p.category(),p.enabled());
            jdbc.update("INSERT INTO notification_preference_history(user_id,channel,category,enabled,consent_source,changed_at_utc) VALUES(?,?,?,?,'PLAYER_SETTINGS',UTC_TIMESTAMP(6))",user,p.channel(),p.category(),p.enabled());
            if("MARKETING".equals(p.category())&&!p.enabled())jdbc.update("UPDATE notification_outbox SET status='CANCELLED',version=version+1 WHERE user_id=? AND channel=? AND category='MARKETING' AND status='PENDING'",user,p.channel());
        }
        return preferences(user);
    }
    @Transactional(readOnly=true) public Map<String,Object> preferences(long user){List<Map<String,Object>> rows=jdbc.queryForList("SELECT channel,category,enabled,version,consent_source,consent_updated_at_utc FROM notification_preferences WHERE user_id=? ORDER BY category,channel",user);List<Map<String,Object>> settings=jdbc.queryForList("SELECT time_zone,quiet_start,quiet_end,version FROM notification_user_settings WHERE user_id=?",user);return Map.of("channels",rows,"quietHours",settings.isEmpty()?Map.of("timeZone","Africa/Addis_Ababa","start",nullValue(),"end",nullValue()):settings.getFirst());}
    @Transactional public Map<String,Object> updateQuietHours(long user,String timeZone,LocalTime start,LocalTime end){try{ZoneId.of(timeZone);}catch(Exception e){throw bad("Timezone is invalid");}if((start==null)!=(end==null)||start!=null&&start.equals(end))throw bad("Quiet hours need a valid start and end");jdbc.update("INSERT INTO notification_user_settings(user_id,time_zone,quiet_start,quiet_end,updated_at_utc) VALUES(?,?,?,?,UTC_TIMESTAMP(6)) ON DUPLICATE KEY UPDATE time_zone=VALUES(time_zone),quiet_start=VALUES(quiet_start),quiet_end=VALUES(quiet_end),version=version+1,updated_at_utc=UTC_TIMESTAMP(6)",user,timeZone,start,end);return preferences(user);}
    @Transactional public Map<String,Object> registerDevice(long user,String platform,String token){if(!Set.of("ANDROID","IOS","WEB").contains(platform)||token==null||token.length()<16||token.length()>900||token.chars().anyMatch(Character::isISOControl))throw bad("Push device details are invalid");String hash=pii.lookupExact(token);if(hash==null)throw new IllegalStateException("Device token protection is unavailable");List<Long> owners=jdbc.query("SELECT user_id FROM notification_device_tokens WHERE token_hash=? FOR UPDATE",(r,n)->r.getLong(1),hash);if(!owners.isEmpty()&&owners.getFirst()!=user)throw new ResponseStatusException(HttpStatus.CONFLICT,"Push token is already registered to another account");jdbc.update("INSERT INTO notification_device_tokens(user_id,platform,token_ciphertext,token_hash,status,created_at_utc,updated_at_utc) VALUES(?,?,?,?, 'ACTIVE',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)) ON DUPLICATE KEY UPDATE platform=VALUES(platform),token_ciphertext=VALUES(token_ciphertext),status='ACTIVE',version=version+1,updated_at_utc=UTC_TIMESTAMP(6)",user,platform,pii.encrypt(token),hash);return Map.of("status","ACTIVE","platform",platform);}
    @Transactional public int revokeDevice(long user,String token){if(token==null||token.length()<16||token.length()>900)throw bad("Push token is invalid");String hash=pii.lookupExact(token);int changed=jdbc.update("UPDATE notification_device_tokens SET status='REVOKED',version=version+1,updated_at_utc=UTC_TIMESTAMP(6) WHERE user_id=? AND token_hash=? AND status='ACTIVE'",user,hash);if(changed>0)jdbc.update("INSERT INTO audit_events(actor_user_id,action_key,target_type,target_id,outcome,safe_metadata,occurred_at_utc) VALUES(?,'NOTIFICATION_DEVICE_REVOKED','NOTIFICATION_DEVICE',?,'SUCCESS',JSON_OBJECT(),UTC_TIMESTAMP(6))",user,hash);return changed;}
    @Transactional(readOnly=true) public Map<String,Object> inbox(long user,int page,int size){if(page<0||size<1||size>100)throw new IllegalArgumentException("Invalid notification pagination");List<Map<String,Object>> rows=jdbc.queryForList("SELECT id,template_key eventKey,title,body,created_at_utc createdAtUtc,read_at_utc readAtUtc FROM player_notifications WHERE user_id=? ORDER BY created_at_utc DESC,id DESC LIMIT ? OFFSET ?",user,size,page*size);Long total=jdbc.queryForObject("SELECT COUNT(*) FROM player_notifications WHERE user_id=?",Long.class,user);return Map.of("content",rows,"page",page,"size",size,"totalElements",total==null?0:total);}
    @Transactional public boolean markRead(long user,long id){return jdbc.update("UPDATE player_notifications SET read_at_utc=COALESCE(read_at_utc,UTC_TIMESTAMP(6)) WHERE id=? AND user_id=?",id,user)>0;}
    @Transactional(readOnly=true) public Map<String,Object> deliveries(int page,int size){if(page<0||size<1||size>100)throw bad("Invalid notification pagination");List<Map<String,Object>> content=jdbc.queryForList("SELECT d.id,d.outbox_id,o.user_id,o.channel,o.template_key,o.category,d.attempt_number,d.status,d.failure_code,d.attempted_at_utc FROM notification_deliveries d JOIN notification_outbox o ON o.id=d.outbox_id ORDER BY d.attempted_at_utc DESC,d.id DESC LIMIT ? OFFSET ?",size,page*size);Long total=jdbc.queryForObject("SELECT COUNT(*) FROM notification_deliveries",Long.class);long count=total==null?0:total;return Map.of("content",content,"page",page,"size",size,"totalElements",count,"totalPages",(int)Math.ceil((double)count/size));}
    private Instant nextAllowed(long user,String channel,Instant now){if("IN_APP".equals(channel))return now;List<Map<String,Object>> rows=jdbc.queryForList("SELECT time_zone,quiet_start,quiet_end FROM notification_user_settings WHERE user_id=?",user);if(rows.isEmpty()||rows.getFirst().get("quiet_start")==null)return now;Map<String,Object> row=rows.getFirst();ZoneId zone=ZoneId.of((String)row.get("time_zone"));LocalTime start=toLocalTime(row.get("quiet_start")),end=toLocalTime(row.get("quiet_end")),time=now.atZone(zone).toLocalTime();boolean crossesMidnight=start.isAfter(end);boolean quiet=crossesMidnight?!time.isBefore(start)||time.isBefore(end):!time.isBefore(start)&&time.isBefore(end);if(!quiet)return now;ZonedDateTime local=now.atZone(zone);LocalDate endDate=!crossesMidnight||time.isBefore(end)?local.toLocalDate():local.toLocalDate().plusDays(1);return ZonedDateTime.of(endDate,end,zone).toInstant();}
    private static LocalTime toLocalTime(Object value){return value instanceof LocalTime t?t:value instanceof java.sql.Time t?t.toLocalTime():LocalTime.parse(value.toString());}
    private static Object nullValue(){return "";}
    private static ResponseStatusException bad(String detail){return new ResponseStatusException(HttpStatus.BAD_REQUEST,detail);}
    public record PreferenceInput(String channel,String category,boolean enabled){}
}
