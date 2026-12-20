package com.sunsetbet.modules.customer;

import com.sunsetbet.platform.security.PiiProtection;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.TOO_MANY_REQUESTS;

@Component
public class RegistrationRateLimiter {
    private final JdbcTemplate jdbc;
    private final PiiProtection pii;

    public RegistrationRateLimiter(JdbcTemplate jdbc,PiiProtection pii) { this.jdbc=jdbc; this.pii=pii; }

    @Transactional(noRollbackFor=ResponseStatusException.class)
    public void check(String remoteAddress) {
        pii.requireConfigured();
        String bucket=pii.lookup("registration:"+(remoteAddress==null?"unknown":remoteAddress));
        jdbc.update("INSERT INTO auth_rate_limits(bucket_key,attempt_count,window_started_at_utc,updated_at_utc) VALUES(?,1,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)) ON DUPLICATE KEY UPDATE blocked_until_utc=CASE WHEN window_started_at_utc<UTC_TIMESTAMP(6)-INTERVAL 1 HOUR OR blocked_until_utc<=UTC_TIMESTAMP(6) THEN NULL WHEN attempt_count>=9 THEN UTC_TIMESTAMP(6)+INTERVAL 1 HOUR ELSE blocked_until_utc END,attempt_count=IF(window_started_at_utc<UTC_TIMESTAMP(6)-INTERVAL 1 HOUR OR blocked_until_utc<=UTC_TIMESTAMP(6),1,attempt_count+1),window_started_at_utc=IF(window_started_at_utc<UTC_TIMESTAMP(6)-INTERVAL 1 HOUR OR blocked_until_utc<=UTC_TIMESTAMP(6),UTC_TIMESTAMP(6),window_started_at_utc),updated_at_utc=UTC_TIMESTAMP(6)",bucket);
        Map<String,Object> row=jdbc.queryForMap("SELECT attempt_count,blocked_until_utc FROM auth_rate_limits WHERE bucket_key=?",bucket);
        if(((Number)row.get("attempt_count")).intValue()>10 || row.get("blocked_until_utc")!=null) throw new ResponseStatusException(TOO_MANY_REQUESTS,"Registration is temporarily rate limited");
    }
}
