package com.sunsetbet.modules.responsibleplay;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import com.sunsetbet.modules.reporting.ScheduledJobExecutionRecorder;

@Component
public class ResponsibleGamblingScheduler {
    private static final Logger LOG=LoggerFactory.getLogger(ResponsibleGamblingScheduler.class);
    private final ResponsibleGamblingService service;
    private final ScheduledJobExecutionRecorder executions;
    public ResponsibleGamblingScheduler(ResponsibleGamblingService service,ScheduledJobExecutionRecorder executions){this.service=service;this.executions=executions;}
    @Scheduled(fixedDelayString="${app.responsible-gambling.apply-delay-ms:30000}")
    public void applyScheduledLimitChanges(){try{executions.execute("responsible-gambling-limit-changes",()->{int count=service.applyDueLimitChanges();if(count>0)LOG.info("Applied {} scheduled responsible gambling limit changes",count);});}catch(RuntimeException e){LOG.error("Responsible gambling limit scheduler failed; scheduled increases remain pending",e);}}
}
