package com.sunsetbet.modules.administration;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import com.sunsetbet.modules.betslip.BetSlipService;
import com.sunsetbet.modules.betslip.BetSlipDtos;
import com.sunsetbet.modules.wallet.WalletFinanceService;

@RestController
@RequestMapping("/api/v1/admin/runtime")
@PreAuthorize("hasAuthority('PERM_SYSTEM_SETTINGS_MANAGE')")
public class RuntimeConfigurationController {
    private final RuntimeConfigurationService configuration; private final JdbcTemplate jdbc; private final RuntimeJobOperations jobs; private final BetSlipService betting; private final WalletFinanceService finance;
    public RuntimeConfigurationController(RuntimeConfigurationService configuration,JdbcTemplate jdbc,RuntimeJobOperations jobs,BetSlipService betting,WalletFinanceService finance){this.configuration=configuration;this.jdbc=jdbc;this.jobs=jobs;this.betting=betting;this.finance=finance;}
    @GetMapping("/settings") public List<RuntimeConfigurationService.SettingView> settings(){return configuration.settings();}
    @PutMapping("/settings/{key}") public RuntimeConfigurationService.SettingView update(@PathVariable String key,@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody SettingUpdate request){return configuration.update(key,request.value(),request.expectedVersion(),user(jwt));}
    @GetMapping("/betting") public BettingView betting(){return new BettingView(configuration.availability(),configuration.sports());}
    @PutMapping("/betting") public RuntimeConfigurationService.BettingAvailability updateBetting(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody BettingUpdate request){return configuration.updateAvailability(request.enabled(),request.maintenanceMode(),request.expectedVersion(),user(jwt));}
    @PutMapping("/sports/{sportId}") public RuntimeConfigurationService.SportAvailability updateSport(@PathVariable long sportId,@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody SportUpdate request){return configuration.updateSport(sportId,request.enabled(),request.reason(),request.expectedVersion(),user(jwt));}
    @GetMapping("/policies") public Policies policies(){return new Policies(betting.bettingControls(),finance.depositPolicy(),finance.withdrawalPolicy());}
    @PutMapping("/policies/betting") public BetSlipDtos.BettingControlsView bettingPolicy(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody BetSlipDtos.BettingControlsRequest request){return betting.updateBettingControls(user(jwt),request);}
    @PutMapping("/policies/deposits") public WalletFinanceService.DepositPolicyView depositPolicy(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody WalletFinanceService.DepositPolicyRequest request){return finance.updateDepositPolicy(request,user(jwt));}
    @PutMapping("/policies/withdrawals") public WalletFinanceService.WithdrawalPolicyView withdrawalPolicy(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody WalletFinanceService.WithdrawalPolicyRequest request){return finance.updateWithdrawalPolicy(request,user(jwt));}
    @GetMapping("/jobs") public List<JobView> jobList(){return jdbc.query("SELECT job_key,enabled,interval_seconds,minimum_interval_seconds,version,updated_at_utc FROM scheduler_job_configs ORDER BY job_key",(r,n)->new JobView(r.getString(1),r.getBoolean(2),r.getInt(3),r.getInt(4),r.getLong(5),r.getTimestamp(6).toInstant()));}
    @PutMapping("/jobs/{jobKey}") @org.springframework.transaction.annotation.Transactional public JobView updateJob(@PathVariable String jobKey,@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody JobUpdate request){List<JobView> existing=jdbc.query("SELECT job_key,enabled,interval_seconds,minimum_interval_seconds,version,updated_at_utc FROM scheduler_job_configs WHERE job_key=? FOR UPDATE",(r,n)->new JobView(r.getString(1),r.getBoolean(2),r.getInt(3),r.getInt(4),r.getLong(5),r.getTimestamp(6).toInstant()),jobKey);if(existing.isEmpty()||existing.getFirst().version()!=request.expectedVersion()||request.intervalSeconds()<existing.getFirst().minimumIntervalSeconds())throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,"Job configuration was changed, is unknown, or interval is below its safe minimum");JobView old=existing.getFirst();long actor=user(jwt);int changed=jdbc.update("UPDATE scheduler_job_configs SET enabled=?,interval_seconds=?,version=version+1,updated_by_user_id=?,updated_at_utc=UTC_TIMESTAMP(6) WHERE job_key=? AND version=?",request.enabled(),request.intervalSeconds(),actor,jobKey,request.expectedVersion());if(changed!=1)throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,"Job configuration changed; reload before updating");jdbc.update("INSERT INTO scheduler_job_config_history(job_key,previous_enabled,new_enabled,previous_interval_seconds,new_interval_seconds,version,actor_user_id,changed_at_utc) VALUES(?,?,?,?,?,?,?,UTC_TIMESTAMP(6))",jobKey,old.enabled(),request.enabled(),old.intervalSeconds(),request.intervalSeconds(),request.expectedVersion()+1,actor);jdbc.update("INSERT INTO audit_events(actor_user_id,action_key,target_type,target_id,outcome,safe_metadata,occurred_at_utc) VALUES(?,'SCHEDULED_JOB_CONFIGURATION_CHANGED','SCHEDULED_JOB',?,'SUCCESS',JSON_OBJECT('oldEnabled',?,'enabled',?,'oldIntervalSeconds',?,'intervalSeconds',?,'version',?),UTC_TIMESTAMP(6))",actor,jobKey,old.enabled(),request.enabled(),old.intervalSeconds(),request.intervalSeconds(),request.expectedVersion()+1);return jobList().stream().filter(j->j.jobKey().equals(jobKey)).findFirst().orElseThrow();}
    @PostMapping("/jobs/{jobKey}/run") public ManualRun runJob(@PathVariable String jobKey,@AuthenticationPrincipal Jwt jwt){jobs.runNow(jobKey,user(jwt));return new ManualRun(jobKey,"COMPLETED");}
    @GetMapping("/jobs/history") public List<ExecutionView> history(@RequestParam(defaultValue="50") @Min(1) int size){int bounded=Math.max(1,Math.min(size,200));return jdbc.query("SELECT job_key,status,run_count,success_count,failure_count,started_at_utc,completed_at_utc,duration_ms,error_code FROM scheduled_job_executions ORDER BY started_at_utc DESC LIMIT ?",(r,n)->new ExecutionView(r.getString(1),r.getString(2),r.getInt(3),r.getInt(4),r.getInt(5),r.getTimestamp(6).toInstant(),r.getTimestamp(7)==null?null:r.getTimestamp(7).toInstant(),r.getObject(8)==null?null:r.getLong(8),r.getString(9)),bounded);}
    private static long user(Jwt jwt){return Long.parseLong(jwt.getSubject());}
    public record SettingUpdate(@NotBlank String value,@Min(0) long expectedVersion){}
    public record BettingUpdate(boolean enabled,boolean maintenanceMode,@Min(0) long expectedVersion){}
    public record SportUpdate(boolean enabled,@NotBlank String reason,@Min(0) long expectedVersion){}
    public record JobUpdate(boolean enabled,@Min(1) int intervalSeconds,@Min(0) long expectedVersion){}
    public record BettingView(RuntimeConfigurationService.BettingAvailability global,List<RuntimeConfigurationService.SportAvailability> sports){}
    public record Policies(BetSlipDtos.BettingControlsView betting,WalletFinanceService.DepositPolicyView deposits,WalletFinanceService.WithdrawalPolicyView withdrawals){}
    public record JobView(String jobKey,boolean enabled,int intervalSeconds,int minimumIntervalSeconds,long version,java.time.Instant updatedAtUtc){}
    public record ManualRun(String jobKey,String status){}
    public record ExecutionView(String jobKey,String status,int runs,int successes,int failures,java.time.Instant startedAtUtc,java.time.Instant completedAtUtc,Long durationMs,String errorCode){}
}
