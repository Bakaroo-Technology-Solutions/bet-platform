package com.sunsetbet.modules.reporting;

import java.util.concurrent.TimeUnit;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Persistent execution history for Spring Scheduler jobs; does not introduce batch processing. */
@Component
public class ScheduledJobExecutionRecorder {
    private static final ThreadLocal<String> MANUAL_JOB=new ThreadLocal<>();
    private final JdbcTemplate jdbc;
    public ScheduledJobExecutionRecorder(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public void execute(String jobKey,Runnable operation){
        if(("settlement-processing".equals(jobKey)&&"false".equalsIgnoreCase(setting("runtime.settlement-processing-enabled")))||("notification-delivery".equals(jobKey)&&"false".equalsIgnoreCase(setting("runtime.notifications-enabled"))))return;
        var config=jdbc.query("SELECT enabled,interval_seconds FROM scheduler_job_configs WHERE job_key=?",(r,n)->new JobConfig(r.getBoolean(1),r.getInt(2)),jobKey);
        if(config.isEmpty()||!config.getFirst().enabled())return;
        if(!jobKey.equals(MANUAL_JOB.get())){Integer due=jdbc.queryForObject("SELECT CASE WHEN MAX(started_at_utc) IS NULL OR MAX(started_at_utc)<=UTC_TIMESTAMP(6)-INTERVAL ? SECOND THEN 1 ELSE 0 END FROM scheduled_job_executions WHERE job_key=?",Integer.class,config.getFirst().intervalSeconds(),jobKey);if(due==null||due!=1)return;}
        String owner=UUID.randomUUID().toString();
        int acquired=jdbc.update("UPDATE scheduler_job_locks SET owner_token=?,lease_until_utc=UTC_TIMESTAMP(6)+INTERVAL 1 HOUR WHERE job_key=? AND (owner_token IS NULL OR lease_until_utc<UTC_TIMESTAMP(6))",owner,jobKey);
        if(acquired!=1)return;
        try { executeLocked(jobKey,operation); }
        finally { jdbc.update("UPDATE scheduler_job_locks SET owner_token=NULL,lease_until_utc=NULL WHERE job_key=? AND owner_token=?",jobKey,owner); }
    }
    public void runManual(String jobKey,long actor,Runnable operation){
        Boolean enabled=jdbc.query("SELECT enabled FROM scheduler_job_configs WHERE job_key=?",(r,n)->r.getBoolean(1),jobKey).stream().findFirst().orElse(null);
        if(enabled==null)throw new IllegalArgumentException("Unknown scheduled job");if(!enabled)throw new IllegalStateException("Disabled scheduled jobs cannot be manually executed");
        jdbc.update("INSERT INTO audit_events(actor_user_id,action_key,target_type,target_id,outcome,safe_metadata,occurred_at_utc) VALUES(?,'SCHEDULED_JOB_MANUAL_RUN_REQUESTED','SCHEDULED_JOB',?,'SUCCESS',JSON_OBJECT('jobKey',?),UTC_TIMESTAMP(6))",actor,jobKey,jobKey);
        MANUAL_JOB.set(jobKey);try{operation.run();jdbc.update("INSERT INTO audit_events(actor_user_id,action_key,target_type,target_id,outcome,safe_metadata,occurred_at_utc) VALUES(?,'SCHEDULED_JOB_MANUAL_RUN_COMPLETED','SCHEDULED_JOB',?,'SUCCESS',JSON_OBJECT('jobKey',?),UTC_TIMESTAMP(6))",actor,jobKey,jobKey);}catch(RuntimeException failure){jdbc.update("INSERT INTO audit_events(actor_user_id,action_key,target_type,target_id,outcome,safe_metadata,occurred_at_utc) VALUES(?,'SCHEDULED_JOB_MANUAL_RUN_FAILED','SCHEDULED_JOB',?,'FAILURE',JSON_OBJECT('jobKey',?,'errorCode',?),UTC_TIMESTAMP(6))",actor,jobKey,jobKey,failure.getClass().getSimpleName());throw failure;}finally{MANUAL_JOB.remove();}
    }
    private String setting(String key){return jdbc.query("SELECT setting_value FROM system_settings WHERE setting_key=?",(r,n)->r.getString(1),key).stream().findFirst().orElse(null);}
    private void executeLocked(String jobKey,Runnable operation){
        jdbc.update("INSERT INTO scheduled_job_executions(job_key,window_started_at_utc,status,started_at_utc) VALUES(?,TIMESTAMP(DATE_FORMAT(UTC_TIMESTAMP(6),'%Y-%m-%d %H:%i:00')),'RUNNING',UTC_TIMESTAMP(6)) ON DUPLICATE KEY UPDATE id=LAST_INSERT_ID(id),run_count=run_count+1,status='RUNNING',started_at_utc=VALUES(started_at_utc),completed_at_utc=NULL,duration_ms=NULL,error_code=NULL",jobKey);
        long id=jdbc.queryForObject("SELECT LAST_INSERT_ID()",Long.class);long started=System.nanoTime();
        try{operation.run();jdbc.update("UPDATE scheduled_job_executions SET status='SUCCEEDED',success_count=success_count+1,completed_at_utc=UTC_TIMESTAMP(6),duration_ms=? WHERE id=?",TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started),id);}
        catch(RuntimeException failure){jdbc.update("UPDATE scheduled_job_executions SET status='FAILED',failure_count=failure_count+1,completed_at_utc=UTC_TIMESTAMP(6),duration_ms=?,error_code=? WHERE id=?",TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started),failure.getClass().getSimpleName(),id);throw failure;}
    }
    private record JobConfig(boolean enabled,int intervalSeconds){}
}
