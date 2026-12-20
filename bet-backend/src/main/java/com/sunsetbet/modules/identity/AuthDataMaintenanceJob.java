package com.sunsetbet.modules.identity;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import com.sunsetbet.modules.reporting.ScheduledJobExecutionRecorder;

@Component
public class AuthDataMaintenanceJob {
    private final JdbcTemplate jdbc;
    private final ScheduledJobExecutionRecorder executions;
    public AuthDataMaintenanceJob(JdbcTemplate jdbc,ScheduledJobExecutionRecorder executions) { this.jdbc = jdbc;this.executions=executions; }

    @Scheduled(fixedDelayString = "${app.auth.cleanup-poll-ms:3600000}")
    public void removeExpiredRateLimitBuckets() {
        executions.execute("auth-rate-limit-cleanup",()->jdbc.update("DELETE FROM auth_rate_limits WHERE updated_at_utc<UTC_TIMESTAMP(6)-INTERVAL 30 DAY AND (blocked_until_utc IS NULL OR blocked_until_utc<UTC_TIMESTAMP(6))"));
    }
    public void runNow(){removeExpiredRateLimitBuckets();}
}
