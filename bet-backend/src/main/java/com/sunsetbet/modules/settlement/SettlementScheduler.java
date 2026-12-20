package com.sunsetbet.modules.settlement;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import com.sunsetbet.modules.reporting.ScheduledJobExecutionRecorder;

/** Calls the proxied transactional engine so each durable job is atomic. */
@Component
public class SettlementScheduler {
    private static final System.Logger LOG=System.getLogger(SettlementScheduler.class.getName());
    private final JdbcTemplate jdbc;
    private final SettlementEngine engine;
    private final ScheduledJobExecutionRecorder executions;
    public SettlementScheduler(JdbcTemplate jdbc,SettlementEngine engine,ScheduledJobExecutionRecorder executions){this.jdbc=jdbc;this.engine=engine;this.executions=executions;}
    @Scheduled(fixedDelayString="${app.settlement.poll-ms:2000}")
    public void poll(){executions.execute("settlement-processing",this::pollInternal);}
    private void pollInternal(){
        engine.enqueueVerifiedResults();
        List<Long> jobs=jdbc.query("SELECT id FROM settlement_jobs WHERE status IN ('PENDING','FAILED') AND available_at_utc<=UTC_TIMESTAMP(6) ORDER BY id LIMIT 25",(r,n)->r.getLong(1));
        for(long id:jobs)try{engine.process(id);}catch(RuntimeException failure){LOG.log(System.Logger.Level.ERROR,"Settlement job {0} failed and remains retryable",id);}
    }
}
