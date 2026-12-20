package com.sunsetbet.modules.notifications;

import com.sunsetbet.platform.security.PiiProtection;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Value;
import com.sunsetbet.modules.reporting.ScheduledJobExecutionRecorder;

/** Durable, restart-safe outbox delivery. Provider calls happen after a committed claim. */
@Component
public class NotificationDispatcher {
    private static final Logger LOG=LoggerFactory.getLogger(NotificationDispatcher.class);
    private final JdbcTemplate jdbc; private final LocalizedNotificationTemplates templates; private final PiiProtection pii; private final Map<String,NotificationChannelProvider> providers; private final NotificationDeliveryStore store; private final ScheduledJobExecutionRecorder executions;
    public NotificationDispatcher(JdbcTemplate jdbc,LocalizedNotificationTemplates templates,PiiProtection pii,List<NotificationChannelProvider> providers,NotificationDeliveryStore store,ScheduledJobExecutionRecorder executions,@Value("${app.notifications.live-enabled:false}") boolean liveEnabled){if(liveEnabled)throw new IllegalStateException("Live notification providers are not configured; keep app.notifications.live-enabled=false");this.jdbc=jdbc;this.templates=templates;this.pii=pii;this.store=store;this.executions=executions;this.providers=new HashMap<>();providers.forEach(p->this.providers.put(p.channel(),p));}

    @Scheduled(fixedDelayString="${app.notifications.dispatch-delay-ms:2000}")
    public void dispatchDue(){executions.execute("notification-delivery",()->{for(Map<String,Object> event:store.claimDue()){long id=num(event,"id"),user=num(event,"user_id");String channel=(String)event.get("channel"),key=(String)event.get("template_key");try{if("MARKETING".equals(event.get("category"))&&!store.marketingAllowed(user,channel)){store.cancelMarketing(id,"CONSENT_OR_RESTRICTION");continue;}deliver(id,user,channel,key,(String)event.get("locale_code"),(String)event.get("deduplication_key"));}catch(RuntimeException ex){retry(id,ex);LOG.warn("Notification delivery failed outboxId={} channel={} reason={}",id,channel,ex.getClass().getSimpleName());}}});}

    private void deliver(long id,long user,String channel,String key,String language,String idempotencyKey){
        LocalizedNotificationTemplates.Template template=templates.resolve(key,Locale.forLanguageTag(language==null?"en":language));
        if("IN_APP".equals(channel)){store.inbox(id,user,key,template);return;}
        List<String> destinations=destinations(user,channel);
        if(destinations.isEmpty()){store.skip(id,"NO_ACTIVE_DESTINATION");return;}
        // Push receives only generic, localized copy. Business payloads, balances, identity data, and identifiers are never forwarded.
        NotificationChannelProvider provider=providers.get(channel);if(provider==null)throw new IllegalStateException("Notification provider is not configured");
        boolean delivered=true;String reference=null,failure=null;for(String destination:destinations){var result=provider.deliver(new NotificationChannelProvider.DeliveryMessage(id,user,idempotencyKey,destination,template.title(),template.body(),language));if(!result.delivered()){delivered=false;failure=result.failureCode();if("FCM".equals(channel)&&"UNREGISTERED".equals(result.failureCode()))jdbc.update("UPDATE notification_device_tokens SET status='INVALID',version=version+1,updated_at_utc=UTC_TIMESTAMP(6) WHERE token_hash=?",pii.lookupExact(destination));}else{reference=result.providerReference();if("FCM".equals(channel))jdbc.update("UPDATE notification_device_tokens SET last_used_at_utc=UTC_TIMESTAMP(6) WHERE token_hash=?",pii.lookupExact(destination));}}
        store.result(id,delivered?"SENT":"FAILED",reference,failure);
    }

    private List<String> destinations(long user,String channel){
        if("FCM".equals(channel)){List<byte[]> tokens=jdbc.query("SELECT token_ciphertext FROM notification_device_tokens WHERE user_id=? AND status='ACTIVE' ORDER BY id",(r,n)->r.getBytes(1),user);return tokens.stream().map(pii::decrypt).toList();}
        String field="EMAIL".equals(channel)?"email_ciphertext":"phone_ciphertext";List<byte[]> values=jdbc.query("SELECT "+field+" FROM customer_profiles WHERE user_id=?",(r,n)->r.getBytes(1),user);return values.isEmpty()||values.getFirst()==null?List.of():List.of(pii.decrypt(values.getFirst()));
    }
    private void retry(long id,RuntimeException error){store.result(id,"FAILED",null,"DELIVERY_ERROR");}
    private static long num(Map<String,Object> row,String key){return ((Number)row.get(key)).longValue();}
}
