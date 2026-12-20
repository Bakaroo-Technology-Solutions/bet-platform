package com.sunsetbet.modules.administration;

import com.sunsetbet.modules.reporting.ScheduledJobExecutionRecorder;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Restart-safe operational jobs. Event status itself remains provider-owned; this closes markets only after an authoritative terminal status. */
@Component
public class ScheduledOperationalJobs {
    private final JdbcTemplate jdbc; private final ScheduledJobExecutionRecorder executions;
    public ScheduledOperationalJobs(JdbcTemplate jdbc,ScheduledJobExecutionRecorder executions){this.jdbc=jdbc;this.executions=executions;}
    @Scheduled(fixedDelayString="${app.markets.closure-scan-ms:30000}") public void closeTerminalEventMarkets(){executions.execute("market-closure",this::closeTerminalMarkets);}
    @Scheduled(fixedDelayString="${app.operations.health-scan-ms:60000}") public void checkOperationalHealth(){executions.execute("operational-health-checks",this::checkHealth);}
    public void runMarketClosure(){closeTerminalEventMarkets();}
    public void runHealthCheck(){checkOperationalHealth();}
    private void closeTerminalMarkets(){
        List<Long> ids=jdbc.query("SELECT m.id FROM betting_markets m JOIN sports_events e ON e.id=m.event_id WHERE m.status='OPEN' AND e.status IN ('FINISHED','CANCELLED','ABANDONED') ORDER BY m.id LIMIT 500",(r,n)->r.getLong(1));
        for(long id:ids){if(jdbc.update("UPDATE betting_markets SET status='CLOSED',version=version+1,updated_at_utc=UTC_TIMESTAMP(6) WHERE id=? AND status='OPEN'",id)==1)jdbc.update("INSERT INTO audit_events(action_key,target_type,target_id,outcome,safe_metadata,occurred_at_utc) VALUES('SCHEDULED_MARKET_CLOSURE','BETTING_MARKET',?,'SUCCESS',JSON_OBJECT('reason','EVENT_TERMINAL'),UTC_TIMESTAMP(6))",Long.toString(id));}
    }
    private void checkHealth(){
        // Health evaluation is read-only: feed and scheduler state remains visible in their durable health/history tables.
        jdbc.queryForObject("SELECT COUNT(*) FROM sports_data_provider_health WHERE circuit_state='OPEN'",Integer.class);
        jdbc.queryForObject("SELECT COUNT(*) FROM scheduled_job_executions WHERE status='FAILED' AND started_at_utc>=UTC_TIMESTAMP(6)-INTERVAL 1 DAY",Integer.class);
    }
}
