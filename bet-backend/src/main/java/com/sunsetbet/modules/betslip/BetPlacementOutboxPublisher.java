package com.sunsetbet.modules.betslip;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import com.sunsetbet.modules.reporting.ScheduledJobExecutionRecorder;

/** Dispatches the transactional outbox at least once; consumers deduplicate by eventId. */
@Component
public class BetPlacementOutboxPublisher {
    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher events;
    private final ScheduledJobExecutionRecorder executions;
    public BetPlacementOutboxPublisher(JdbcTemplate jdbc,ApplicationEventPublisher events,ScheduledJobExecutionRecorder executions){this.jdbc=jdbc;this.events=events;this.executions=executions;}

    @Scheduled(fixedDelayString="${app.betting.outbox-poll-ms:500}")
    @Transactional
    public void publishPending(){
        executions.execute("bet-placement-outbox",this::publishPendingInternal);
    }
    private void publishPendingInternal(){
        List<Pending> pending=jdbc.query("SELECT id,event_id,placement_id,payload,attempts FROM bet_placement_outbox WHERE status='PENDING' AND available_at_utc<=UTC_TIMESTAMP(6) ORDER BY id LIMIT 50 FOR UPDATE SKIP LOCKED",(r,n)->new Pending(r.getLong(1),UUID.fromString(r.getString(2)),r.getLong(3),r.getString(4),r.getInt(5)));
        for(Pending item:pending){
            try {
                events.publishEvent(new BetPlacementPublished(item.eventId,item.placementId,item.payload));
                jdbc.update("UPDATE bet_placement_outbox SET status='PUBLISHED',published_at_utc=UTC_TIMESTAMP(6),attempts=attempts+1 WHERE id=? AND status='PENDING'",item.id);
            } catch(RuntimeException failure) {
                int attempts=item.attempts+1;
                long delay=Math.min(3600L,1L<<Math.min(attempts,11));
                jdbc.update("UPDATE bet_placement_outbox SET attempts=?,available_at_utc=DATE_ADD(UTC_TIMESTAMP(6),INTERVAL ? SECOND) WHERE id=? AND status='PENDING'",attempts,delay,item.id);
            }
        }
    }
    public record BetPlacementPublished(UUID eventId,long placementId,String payload){}
    private record Pending(long id,UUID eventId,long placementId,String payload,int attempts){}
}
