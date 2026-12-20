package com.sunsetbet.modules.sportsdata;

import com.sunsetbet.modules.sportsdata.SportsDataContracts.*;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import com.sunsetbet.modules.reporting.ScheduledJobExecutionRecorder;

@Component
public class SportsDataScheduler {
    private final JdbcTemplate jdbc;
    private final List<SportsDataAdapter> adapters;
    private final ProviderAuthentication authentication;
    private final SportsDataIngestionService ingestion;
    private final ProviderPollRateLimiter rateLimiter;
    private final ScheduledJobExecutionRecorder executions;

    public SportsDataScheduler(JdbcTemplate jdbc,List<SportsDataAdapter> adapters,ProviderAuthentication authentication,SportsDataIngestionService ingestion,ProviderPollRateLimiter rateLimiter,ScheduledJobExecutionRecorder executions) {
        this.jdbc=jdbc;this.adapters=adapters;this.authentication=authentication;this.ingestion=ingestion;this.rateLimiter=rateLimiter;this.executions=executions;
    }

    @Scheduled(fixedDelayString="${app.sports-data.scheduler-delay-ms:15000}")
    public void pollAndMaintain() {executions.execute("sports-data-synchronization",()->pollAndMaintainInternal(Set.of(FeedType.SPORTS_CATALOG,FeedType.COMPETITIONS,FeedType.UPCOMING_FIXTURES,FeedType.MATCH_STATISTICS)));}
    @Scheduled(fixedDelayString="${app.sports-data.odds-delay-ms:5000}") public void pollOdds(){executions.execute("odds-synchronization",()->pollAndMaintainInternal(Set.of(FeedType.ODDS)));}
    @Scheduled(fixedDelayString="${app.sports-data.event-status-delay-ms:15000}") public void pollEventStatuses(){executions.execute("event-status-updates",()->pollAndMaintainInternal(Set.of(FeedType.LIVE_SCORES,FeedType.FINAL_RESULTS,FeedType.RESULT_CORRECTIONS)));}
    public void runOddsNow(){pollOdds();}
    public void runEventStatusesNow(){pollEventStatuses();}
    private void pollAndMaintainInternal(Set<FeedType> feeds) {
        Instant now=Instant.now();
        ingestion.retryDue(now);
        for(AdapterFeed configured: enabledFeeds().stream().filter(feed->feeds.contains(feed.type())).toList()) {
            SportsDataAdapter adapter=adapters.stream().filter(a->a.providerKey().equals(configured.provider())).findFirst().orElse(null);
            if(adapter==null||!ingestion.mayPoll(configured.provider(),now)||!rateLimiter.tryAcquire(configured.provider(),configured.type().name(),now,configured.intervalSeconds())) continue;
            try {
                ProviderPoll poll=adapter.poll(configured.type(),authentication);
                ingestion.recordPollSuccess(configured.provider(),Instant.now());
                for(FeedMessage message:poll.messages()) ingestion.ingest(message,Instant.now());
            } catch(ProviderRateLimitException limited) {
                Instant retryAt=Instant.now().plus(limited.retryAfter());
                jdbc.update("INSERT INTO sports_data_provider_health(provider_key,circuit_state,consecutive_failures,next_poll_at_utc,last_failure_at_utc,last_failure_code,updated_at_utc) VALUES(?,'CLOSED',0,?,?,'RATE_LIMITED',?) ON DUPLICATE KEY UPDATE next_poll_at_utc=VALUES(next_poll_at_utc),last_failure_at_utc=VALUES(last_failure_at_utc),last_failure_code='RATE_LIMITED',updated_at_utc=VALUES(updated_at_utc)",configured.provider(),Timestamp.from(retryAt),Timestamp.from(Instant.now()),Timestamp.from(Instant.now()));
            } catch(RuntimeException failure) {
                Instant failedAt=Instant.now();
                int previous=jdbc.query("SELECT consecutive_failures FROM sports_data_provider_health WHERE provider_key=?",(rs,n)->rs.getInt(1),configured.provider()).stream().findFirst().orElse(0);
                int failures=previous+1;
                Instant nextPoll=failedAt.plusSeconds(Math.min(300L,(long)Math.pow(2,Math.min(failures,8))));
                jdbc.update("INSERT INTO sports_data_provider_health(provider_key,circuit_state,consecutive_failures,opened_until_utc,next_poll_at_utc,last_failure_at_utc,last_failure_code,updated_at_utc) VALUES(?,?,?,?,?,?,'POLL_FAILURE',?) ON DUPLICATE KEY UPDATE consecutive_failures=VALUES(consecutive_failures),circuit_state=VALUES(circuit_state),opened_until_utc=VALUES(opened_until_utc),next_poll_at_utc=VALUES(next_poll_at_utc),last_failure_at_utc=VALUES(last_failure_at_utc),last_failure_code='POLL_FAILURE',updated_at_utc=VALUES(updated_at_utc)",configured.provider(),failures>=5?"OPEN":"CLOSED",failures,failures>=5?Timestamp.from(failedAt.plusSeconds(60)):null,Timestamp.from(nextPoll),Timestamp.from(failedAt),Timestamp.from(failedAt));
            }
        }
        ingestion.refreshStaleFeeds(Instant.now());
    }

    private List<AdapterFeed> enabledFeeds(){return jdbc.query("SELECT provider_key,feed_type,poll_interval_seconds FROM sports_data_provider_configs WHERE enabled=TRUE",(rs,n)->new AdapterFeed(rs.getString(1),FeedType.valueOf(rs.getString(2)),rs.getInt(3)));}
    private record AdapterFeed(String provider,FeedType type,int intervalSeconds){}
}
