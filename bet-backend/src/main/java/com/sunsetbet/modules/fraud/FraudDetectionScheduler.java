package com.sunsetbet.modules.fraud;

import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import com.sunsetbet.modules.reporting.ScheduledJobExecutionRecorder;

/** A local overlap guard plus unique alert keys make scheduled scans restart-safe and idempotent. */
@Component
public class FraudDetectionScheduler {
    private static final Logger LOG=LoggerFactory.getLogger(FraudDetectionScheduler.class);
    private final FraudDetectionService detection; private final AtomicBoolean running=new AtomicBoolean(); private final ScheduledJobExecutionRecorder executions;
    public FraudDetectionScheduler(FraudDetectionService detection,ScheduledJobExecutionRecorder executions){this.detection=detection;this.executions=executions;}
    @Scheduled(fixedDelayString="${app.fraud.scan-delay-ms:60000}")
    public void scan(){if(!running.compareAndSet(false,true))return;try{executions.execute("fraud-detection-scan",()->{int count=detection.scan();if(count>0)LOG.info("Fraud detection scan emitted {} review signals",count);});}catch(RuntimeException e){LOG.error("Fraud detection scan failed; no automatic account action was taken",e);}finally{running.set(false);}}
}
