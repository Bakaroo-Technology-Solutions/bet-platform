package com.sunsetbet.modules.identity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class AuthAuditService {
    private final JdbcTemplate jdbc;
    AuthAuditService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    void record(Long userId, String subject, String action, String outcome, String sessionId,
                String correlationId, String remoteAddress) {
        jdbc.update("INSERT INTO security_audit_events(user_id,subject_key_hash,action_key,outcome,session_id,correlation_id,remote_address,safe_metadata,occurred_at_utc) VALUES (?,?,?,?,?,?,?,JSON_OBJECT(),?)",
                userId, subject == null ? null : hash(subject.toLowerCase()), action, outcome, sessionId,
                correlationId, remoteAddress, Timestamp.from(Instant.now()));
    }

    static String hash(String value) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) { throw new IllegalStateException(exception); }
    }
}
