package com.sunsetbet.modules.odds;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import com.sunsetbet.modules.reporting.ScheduledJobExecutionRecorder;

@Component
public class OddsExpiryScheduler {
    private final OddsManagementService service;
    private final ScheduledJobExecutionRecorder executions;
    public OddsExpiryScheduler(OddsManagementService service,ScheduledJobExecutionRecorder executions){this.service=service;this.executions=executions;}
    @Scheduled(fixedDelayString="${app.odds.expiry-scan-ms:5000}")
    public void expire(){executions.execute("odds-expiration",service::expireStaleOdds);}
}
