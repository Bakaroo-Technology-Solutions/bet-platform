package com.sunsetbet.modules.sportsdata;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/sports-data")
@PreAuthorize("hasAuthority('PERM_SPORT_DATA_MANAGE')")
public class SportsDataAdminController {
    private final JdbcTemplate jdbc;
    public SportsDataAdminController(JdbcTemplate jdbc){this.jdbc=jdbc;}

    @GetMapping("/health")
    public List<FeedHealthView> health(){
        return jdbc.query("SELECT c.provider_key,c.feed_type,c.enabled,h.freshness_status,h.last_provider_timestamp_utc,h.last_received_at_utc,h.stale_after_seconds,p.circuit_state,p.consecutive_failures,p.last_failure_code FROM sports_data_provider_configs c LEFT JOIN sports_data_feed_health h ON h.provider_key=c.provider_key AND h.feed_type=c.feed_type LEFT JOIN sports_data_provider_health p ON p.provider_key=c.provider_key ORDER BY c.provider_key,c.feed_type",
                (rs,n)->new FeedHealthView(rs.getString(1),rs.getString(2),rs.getBoolean(3),rs.getString(4),rs.getTimestamp(5)==null?null:rs.getTimestamp(5).toInstant(),rs.getTimestamp(6)==null?null:rs.getTimestamp(6).toInstant(),(Integer)rs.getObject(7),rs.getString(8),(Integer)rs.getObject(9),rs.getString(10)));
    }

    public record FeedHealthView(String providerKey,String feedType,boolean enabled,String freshnessStatus,
                                 java.time.Instant providerTimestamp,java.time.Instant receivedAt,Integer staleAfterSeconds,
                                 String circuitState,Integer consecutiveFailures,String lastFailureCode){}
}
