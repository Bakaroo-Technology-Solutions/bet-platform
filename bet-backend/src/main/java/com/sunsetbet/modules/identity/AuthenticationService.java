package com.sunsetbet.modules.identity;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import com.sunsetbet.platform.security.PiiProtection;
import com.sunsetbet.modules.notifications.NotificationService;
import com.sunsetbet.modules.notifications.NotificationEvent;

@Service
public class AuthenticationService {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(AuthenticationService.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwords;
    private final AuthTokenService tokens;
    private final MfaCipher mfaCipher;
    private final AuthAuditService audit;
    private final PasswordResetMailer mailer;
    private final Duration refreshTtl;
    private final int minimumPasswordLength;
    private final PiiProtection pii;
    private NotificationService notifications;

    public AuthenticationService(JdbcTemplate jdbc, PasswordEncoder passwords, AuthTokenService tokens,
            MfaCipher mfaCipher, AuthAuditService audit, PasswordResetMailer mailer,
            @Value("${app.security.refresh-token-ttl:P14D}") Duration refreshTtl,
            @Value("${app.security.minimum-password-length:12}") int minimumPasswordLength, PiiProtection pii) {
        this.jdbc = jdbc; this.passwords = passwords; this.tokens = tokens; this.mfaCipher = mfaCipher;
        this.audit = audit; this.mailer = mailer; this.refreshTtl = refreshTtl;
        this.minimumPasswordLength = minimumPasswordLength;
        this.pii = pii;
    }
    @Autowired(required=false) public void setNotificationService(NotificationService service){this.notifications=service;}

    @Transactional(noRollbackFor = ResponseStatusException.class)
    public TokenResponse login(LoginRequest request, String remoteAddress, String userAgent, String correlationId) {
        String identity = request.username().trim().toLowerCase();
        checkRate("login-user", identity, 10, Duration.ofMinutes(15));
        checkRate("login-ip", safe(remoteAddress), 30, Duration.ofMinutes(15));
        Account account = findAccount(identity);
        if (account == null || !passwordMatches(request.password(), account.passwordHash())) {
            if (account != null&&recordFailedPassword(account.id())) notifySecurity(account.id(),NotificationEvent.SUSPICIOUS_LOGIN_DETECTED,"failed-login");
            audit.record(account == null ? null : account.id(), identity, "LOGIN", "DENIED", null, correlationId, safe(remoteAddress));
            throw unauthorized();
        }
        if (!"ACTIVE".equals(account.status()) || account.suspendedAt() != null || (account.lockedUntil() != null && account.lockedUntil().isAfter(Instant.now()))) {
            audit.record(account.id(), identity, "LOGIN", "DENIED_ACCOUNT_STATE", null, correlationId, safe(remoteAddress));
            throw unauthorized();
        }
        boolean staff = account.roles().stream().anyMatch(role -> !"PLAYER".equals(role));
        if (staff && (!account.mfaEnabled() || account.mfaSecret() == null)) {
            audit.record(account.id(), identity, "LOGIN", "MFA_ENROLLMENT_REQUIRED", null, correlationId, safe(remoteAddress));
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Administrator MFA enrollment is required");
        }
        if (staff && !Totp.verify(mfaCipher.decrypt(account.mfaSecret()), request.totpCode(), Instant.now().getEpochSecond())) {
            if(recordFailedPassword(account.id()))notifySecurity(account.id(),NotificationEvent.SUSPICIOUS_LOGIN_DETECTED,"failed-mfa");
            audit.record(account.id(), identity, "LOGIN_MFA", "DENIED", null, correlationId, safe(remoteAddress));
            throw unauthorized();
        }
        jdbc.update("UPDATE users SET failed_login_count=0,locked_until_utc=NULL WHERE id=?", account.id());
        return createSession(account, request.deviceName(), userAgent, remoteAddress, staff, correlationId);
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    public TokenResponse refresh(String rawToken, String deviceName, String userAgent, String remoteAddress, String correlationId) {
        checkRate("refresh", rawToken, 30, Duration.ofMinutes(15));
        String hash = hashToken(rawToken);
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT t.id,t.session_id,t.family_id,t.expires_at_utc,t.consumed_at_utc,t.revoked_at_utc,s.user_id,s.device_name,s.user_agent,s.remote_address,s.mfa_verified,s.expires_at_utc session_expires,s.revoked_at_utc session_revoked,u.status,u.suspended_at_utc,u.locked_until_utc FROM auth_refresh_tokens t JOIN auth_sessions s ON s.id=t.session_id JOIN users u ON u.id=s.user_id WHERE t.token_hash=? FOR UPDATE", hash);
        if (rows.isEmpty()) throw unauthorized();
        Map<String, Object> row = rows.getFirst();
        String sessionId = (String) row.get("session_id");
        String familyId = (String) row.get("family_id");
        if (row.get("consumed_at_utc") != null) {
            jdbc.update("UPDATE auth_refresh_tokens SET revoked_at_utc=COALESCE(revoked_at_utc,UTC_TIMESTAMP(6)) WHERE family_id=?", familyId);
            jdbc.update("UPDATE auth_sessions SET revoked_at_utc=COALESCE(revoked_at_utc,UTC_TIMESTAMP(6)),revoke_reason='REFRESH_REUSE' WHERE id=?", sessionId);
            audit.record(((Number) row.get("user_id")).longValue(), null, "REFRESH_REUSE", "SESSION_REVOKED", sessionId, correlationId, safe(remoteAddress));
            throw unauthorized();
        }
        Instant expiry = instant(row.get("expires_at_utc"));
        if (row.get("revoked_at_utc") != null || row.get("session_revoked") != null || !expiry.isAfter(Instant.now())
                || !instant(row.get("session_expires")).isAfter(Instant.now())
                || !"ACTIVE".equals(row.get("status")) || row.get("suspended_at_utc") != null
                || (row.get("locked_until_utc") != null && instant(row.get("locked_until_utc")).isAfter(Instant.now()))) throw unauthorized();
        UUID newId = UUID.randomUUID();
        String newRaw = newOpaqueToken();
        jdbc.update("UPDATE auth_refresh_tokens SET consumed_at_utc=UTC_TIMESTAMP(6),replaced_by_id=? WHERE id=? AND consumed_at_utc IS NULL AND revoked_at_utc IS NULL", newId.toString(), row.get("id"));
        jdbc.update("INSERT INTO auth_refresh_tokens(id,session_id,token_hash,family_id,issued_at_utc,expires_at_utc) VALUES (?,?,?,?,UTC_TIMESTAMP(6),?)",
                newId.toString(), sessionId, hashToken(newRaw), familyId, Timestamp.from(Instant.now().plus(refreshTtl)));
        jdbc.update("UPDATE auth_sessions SET last_seen_at_utc=UTC_TIMESTAMP(6) WHERE id=?", sessionId);
        long userId = ((Number) row.get("user_id")).longValue();
        Account account = findAccount(userId);
        audit.record(userId, null, "TOKEN_REFRESH", "SUCCESS", sessionId, correlationId, safe(remoteAddress));
        return response(account, sessionId, newRaw, Boolean.TRUE.equals(row.get("mfa_verified")));
    }

    @Transactional
    public void logout(long userId, String sessionId, String correlationId, String remoteAddress) {
        jdbc.update("UPDATE auth_sessions SET revoked_at_utc=COALESCE(revoked_at_utc,UTC_TIMESTAMP(6)),revoke_reason='LOGOUT' WHERE id=? AND user_id=?", sessionId, userId);
        jdbc.update("UPDATE auth_refresh_tokens SET revoked_at_utc=COALESCE(revoked_at_utc,UTC_TIMESTAMP(6)) WHERE session_id=?", sessionId);
        audit.record(userId, null, "LOGOUT", "SUCCESS", sessionId, correlationId, safe(remoteAddress));
    }

    @Transactional
    public void logoutAll(long userId, String correlationId, String remoteAddress) {
        jdbc.update("UPDATE auth_sessions SET revoked_at_utc=COALESCE(revoked_at_utc,UTC_TIMESTAMP(6)),revoke_reason='LOGOUT_ALL' WHERE user_id=? AND revoked_at_utc IS NULL", userId);
        jdbc.update("UPDATE auth_refresh_tokens t JOIN auth_sessions s ON s.id=t.session_id SET t.revoked_at_utc=COALESCE(t.revoked_at_utc,UTC_TIMESTAMP(6)) WHERE s.user_id=?", userId);
        audit.record(userId, null, "LOGOUT_ALL", "SUCCESS", null, correlationId, safe(remoteAddress));
    }

    @Transactional
    public List<SessionView> sessions(long userId, String currentSessionId) {
        return jdbc.query("SELECT id,device_name,user_agent,remote_address,created_at_utc,last_seen_at_utc,expires_at_utc,revoked_at_utc,CASE WHEN revoked_at_utc IS NOT NULL THEN 'REVOKED' WHEN expires_at_utc<=UTC_TIMESTAMP(6) THEN 'EXPIRED' ELSE 'ACTIVE' END session_status FROM auth_sessions WHERE user_id=? AND created_at_utc>=UTC_TIMESTAMP(6)-INTERVAL 90 DAY ORDER BY created_at_utc DESC LIMIT 100",
                (rs, n) -> new SessionView(rs.getString("id"), rs.getString("device_name"), rs.getString("user_agent"), rs.getString("remote_address"), rs.getString("id").equals(currentSessionId), rs.getString("session_status"), rs.getTimestamp("created_at_utc").toInstant(), rs.getTimestamp("last_seen_at_utc").toInstant(), rs.getTimestamp("expires_at_utc").toInstant(), toInstant(rs.getTimestamp("revoked_at_utc"))), userId);
    }

    @Transactional
    public void revokeSession(long userId, String sessionId, String correlationId, String remoteAddress) {
        int changed = jdbc.update("UPDATE auth_sessions SET revoked_at_utc=COALESCE(revoked_at_utc,UTC_TIMESTAMP(6)),revoke_reason='USER_REVOKED' WHERE id=? AND user_id=? AND revoked_at_utc IS NULL", sessionId, userId);
        if (changed == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Session not found");
        jdbc.update("UPDATE auth_refresh_tokens SET revoked_at_utc=COALESCE(revoked_at_utc,UTC_TIMESTAMP(6)) WHERE session_id=?", sessionId);
        audit.record(userId, null, "SESSION_REVOKE", "SUCCESS", sessionId, correlationId, safe(remoteAddress));
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    public void requestPasswordReset(String identity, String remoteAddress, String correlationId) {
        checkRate("password-reset-user", identity.trim().toLowerCase(), 5, Duration.ofHours(1));
        checkRate("password-reset-ip", safe(remoteAddress), 30, Duration.ofHours(1));
        Account account = findAccount(identity.trim().toLowerCase());
        if (account != null && account.email() != null && "ACTIVE".equals(account.status())) {
            String raw = newOpaqueToken();
            jdbc.update("UPDATE password_reset_tokens SET consumed_at_utc=COALESCE(consumed_at_utc,UTC_TIMESTAMP(6)) WHERE user_id=? AND consumed_at_utc IS NULL", account.id());
            jdbc.update("INSERT INTO password_reset_tokens(id,user_id,token_hash,created_at_utc,expires_at_utc) VALUES (?,?,?,UTC_TIMESTAMP(6),?)",
                    UUID.randomUUID().toString(), account.id(), hashToken(raw), Timestamp.from(Instant.now().plus(Duration.ofMinutes(30))));
            try {
                mailer.send(account.email(), raw);
            } catch (RuntimeException exception) {
                LOG.error("Password reset delivery failed for userId={}", account.id());
            }
        }
        audit.record(account == null ? null : account.id(), identity, "PASSWORD_RESET_REQUEST", "ACCEPTED", null, correlationId, safe(remoteAddress));
    }

    @Transactional
    public void resetPassword(String rawToken, String newPassword, String correlationId, String remoteAddress) {
        checkRate("password-reset-confirm-ip", safe(remoteAddress), 30, Duration.ofHours(1));
        checkRate("password-reset-confirm", rawToken, 10, Duration.ofMinutes(15));
        validatePassword(newPassword);
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT id,user_id,expires_at_utc,consumed_at_utc FROM password_reset_tokens WHERE token_hash=? FOR UPDATE", hashToken(rawToken));
        if (rows.isEmpty() || rows.getFirst().get("consumed_at_utc") != null || !instant(rows.getFirst().get("expires_at_utc")).isAfter(Instant.now())) throw unauthorized();
        Map<String, Object> row = rows.getFirst(); long userId = ((Number) row.get("user_id")).longValue();
        jdbc.update("UPDATE users SET password_hash=?,password_changed_at_utc=UTC_TIMESTAMP(6),failed_login_count=0,locked_until_utc=NULL WHERE id=?", passwords.encode(newPassword), userId);
        jdbc.update("UPDATE password_reset_tokens SET consumed_at_utc=UTC_TIMESTAMP(6) WHERE id=?", row.get("id"));
        jdbc.update("UPDATE auth_sessions SET revoked_at_utc=COALESCE(revoked_at_utc,UTC_TIMESTAMP(6)),revoke_reason='PASSWORD_RESET' WHERE user_id=? AND revoked_at_utc IS NULL", userId);
        jdbc.update("UPDATE auth_refresh_tokens t JOIN auth_sessions s ON s.id=t.session_id SET t.revoked_at_utc=COALESCE(t.revoked_at_utc,UTC_TIMESTAMP(6)) WHERE s.user_id=?", userId);
        audit.record(userId, null, "PASSWORD_RESET", "SUCCESS", null, correlationId, safe(remoteAddress));
        notifySecurity(userId,NotificationEvent.PASSWORD_CHANGED,"password-reset:"+row.get("id"));
    }

    @Transactional
    public MfaEnrollmentResponse enrollMfa(MfaEnrollmentRequest request, String correlationId, String remoteAddress) {
        checkRate("mfa-enroll-user", request.username().toLowerCase(), 10, Duration.ofMinutes(15));
        checkRate("mfa-enroll-ip", safe(remoteAddress), 30, Duration.ofMinutes(15));
        Account account = findAccount(request.username().trim().toLowerCase());
        if (account == null || !passwordMatches(request.password(), account.passwordHash()) || account.roles().stream().noneMatch(r -> !"PLAYER".equals(r)) || account.mfaEnabled()) throw unauthorized();
        String secret = account.mfaSecret() == null ? Totp.newSecret() : mfaCipher.decrypt(account.mfaSecret());
        if (account.mfaSecret() == null) jdbc.update("UPDATE users SET mfa_secret_ciphertext=? WHERE id=?", mfaCipher.encrypt(secret), account.id());
        String issuer = URLEncoder.encode("Sunset Bet", StandardCharsets.UTF_8);
        String label = URLEncoder.encode("Sunset Bet:" + account.username(), StandardCharsets.UTF_8);
        audit.record(account.id(), null, "MFA_ENROLL_START", "SUCCESS", null, correlationId, safe(remoteAddress));
        return new MfaEnrollmentResponse(secret, "otpauth://totp/" + label + "?secret=" + secret + "&issuer=" + issuer + "&algorithm=SHA1&digits=6&period=30");
    }

    @Transactional
    public void confirmMfa(MfaConfirmRequest request, String correlationId, String remoteAddress) {
        checkRate("mfa-confirm-user", request.username().toLowerCase(), 10, Duration.ofMinutes(15));
        checkRate("mfa-confirm-ip", safe(remoteAddress), 30, Duration.ofMinutes(15));
        Account account = findAccount(request.username().trim().toLowerCase());
        if (account == null || !passwordMatches(request.password(), account.passwordHash()) || account.roles().stream().noneMatch(r -> !"PLAYER".equals(r)) || account.mfaSecret() == null || account.mfaEnabled() || !Totp.verify(mfaCipher.decrypt(account.mfaSecret()), request.code(), Instant.now().getEpochSecond())) throw unauthorized();
        jdbc.update("UPDATE users SET mfa_enabled=TRUE,mfa_enrolled_at_utc=UTC_TIMESTAMP(6) WHERE id=?", account.id());
        audit.record(account.id(), null, "MFA_ENROLL_CONFIRM", "SUCCESS", null, correlationId, safe(remoteAddress));
    }

    private TokenResponse createSession(Account account, String deviceName, String userAgent, String remoteAddress, boolean mfa, String correlationId) {
        Integer known=jdbc.queryForObject("SELECT COUNT(*) FROM auth_sessions WHERE user_id=? AND device_name <=> ? AND user_agent <=> ?",Integer.class,account.id(),truncate(deviceName,120),truncate(userAgent,512));
        String sessionId = UUID.randomUUID().toString(); String rawRefresh = newOpaqueToken(); String refreshId = UUID.randomUUID().toString(); String familyId = UUID.randomUUID().toString();
        Instant now = Instant.now(); Instant expires = now.plus(refreshTtl);
        jdbc.update("INSERT INTO auth_sessions(id,user_id,device_name,user_agent,remote_address,mfa_verified,created_at_utc,last_seen_at_utc,expires_at_utc) VALUES (?,?,?,?,?,?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6),?)",
                sessionId, account.id(), truncate(deviceName,120), truncate(userAgent,512), truncate(remoteAddress,64), mfa, Timestamp.from(expires));
        jdbc.update("INSERT INTO auth_refresh_tokens(id,session_id,token_hash,family_id,issued_at_utc,expires_at_utc) VALUES (?,?,?, ?,UTC_TIMESTAMP(6),?)",
                refreshId, sessionId, hashToken(rawRefresh), familyId, Timestamp.from(expires));
        audit.record(account.id(), null, "LOGIN", "SUCCESS", sessionId, correlationId, safe(remoteAddress));
        if((known==null||known==0)&&notifications!=null)notifications.essential(account.id(),NotificationEvent.NEW_DEVICE_LOGIN,"AUTH_SESSION",sessionId,"NEW_DEVICE_LOGIN:"+sessionId);
        return response(account, sessionId, rawRefresh, mfa);
    }

    private TokenResponse response(Account account, String sessionId, String refresh, boolean mfa) {
        String access = tokens.issueAccessToken(account.id(), sessionId, account.permissions(), account.roles(), mfa);
        return new TokenResponse("Bearer", access, refresh, tokens.accessTtlSeconds(), sessionId);
    }

    private void checkRate(String type, String subject, int maximum, Duration window) {
        String key = AuthAuditService.hash(type + ":" + subject);
        jdbc.update("INSERT IGNORE INTO auth_rate_limits(bucket_key,attempt_count,window_started_at_utc,updated_at_utc) VALUES (?,0,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))", key);
        Map<String,Object> row = jdbc.queryForMap("SELECT attempt_count,window_started_at_utc,blocked_until_utc FROM auth_rate_limits WHERE bucket_key=? FOR UPDATE", key);
        Instant now = Instant.now(); Object blocked = row.get("blocked_until_utc");
        if (blocked != null && instant(blocked).isAfter(now)) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many authentication attempts");
        Instant started = instant(row.get("window_started_at_utc")); int attempts = ((Number)row.get("attempt_count")).intValue();
        if (!started.plus(window).isAfter(now)) { attempts = 0; started = now; }
        attempts++;
        jdbc.update("UPDATE auth_rate_limits SET attempt_count=?,window_started_at_utc=?,blocked_until_utc=?,updated_at_utc=UTC_TIMESTAMP(6) WHERE bucket_key=?",
                attempts, Timestamp.from(started), attempts >= maximum ? Timestamp.from(now.plus(window)) : null, key);
        if (attempts >= maximum) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many authentication attempts");
    }

    private boolean recordFailedPassword(long userId) {
        jdbc.update("UPDATE users SET failed_login_count=failed_login_count+1,locked_until_utc=IF(failed_login_count+1>=5,UTC_TIMESTAMP(6)+INTERVAL 15 MINUTE,locked_until_utc) WHERE id=?", userId);
        Integer failures = jdbc.queryForObject("SELECT failed_login_count FROM users WHERE id=?", Integer.class, userId);
        if (failures != null && failures == 5) audit.record(userId, null, "ACCOUNT_LOCK", "LOCKED", null, null, null);
        jdbc.update("UPDATE auth_sessions SET revoked_at_utc=COALESCE(revoked_at_utc,UTC_TIMESTAMP(6)),revoke_reason='ACCOUNT_LOCKED' WHERE user_id=? AND revoked_at_utc IS NULL AND (SELECT failed_login_count FROM users WHERE id=?)>=5", userId, userId);
        return failures!=null&&failures==5;
    }
    private void notifySecurity(long user,NotificationEvent event,String trigger){if(notifications!=null)notifications.essential(user,event,"SECURITY",trigger,event.name()+":"+user+":"+(Instant.now().getEpochSecond()/900));}

    private Account findAccount(String identity) {
        String lookup = pii.lookup(identity);
        List<Account> rows = jdbc.query("SELECT u.id,u.username,u.email,u.password_hash,u.status,u.locked_until_utc,u.suspended_at_utc,u.mfa_secret_ciphertext,u.mfa_enabled FROM users u LEFT JOIN customer_profiles p ON p.user_id=u.id WHERE LOWER(u.username)=? OR LOWER(u.email)=? OR p.email_lookup_hash=? OR p.phone_lookup_hash=? LIMIT 1", (rs,n) -> new Account(rs.getLong("id"),rs.getString("username"),rs.getString("email"),rs.getString("password_hash"),rs.getString("status"),toInstant(rs.getTimestamp("locked_until_utc")),toInstant(rs.getTimestamp("suspended_at_utc")),rs.getBytes("mfa_secret_ciphertext"),rs.getBoolean("mfa_enabled"),Set.of(),Set.of()), identity, identity, lookup, lookup);
        return rows.isEmpty() ? null : enrich(rows.getFirst());
    }

    private Account findAccount(long userId) {
        List<Account> rows = jdbc.query("SELECT id,username,email,password_hash,status,locked_until_utc,suspended_at_utc,mfa_secret_ciphertext,mfa_enabled FROM users WHERE id=?", (rs,n) -> new Account(rs.getLong("id"),rs.getString("username"),rs.getString("email"),rs.getString("password_hash"),rs.getString("status"),toInstant(rs.getTimestamp("locked_until_utc")),toInstant(rs.getTimestamp("suspended_at_utc")),rs.getBytes("mfa_secret_ciphertext"),rs.getBoolean("mfa_enabled"),Set.of(),Set.of()), userId);
        return rows.isEmpty() ? null : enrich(rows.getFirst());
    }

    private Account enrich(Account a) {
        Set<String> roles = new HashSet<>(jdbc.queryForList("SELECT r.role_key FROM user_roles ur JOIN roles r ON r.id=ur.role_id WHERE ur.user_id=?", String.class, a.id()));
        Set<String> permissions = new HashSet<>(jdbc.queryForList("SELECT DISTINCT p.permission_key FROM user_roles ur JOIN role_permissions rp ON rp.role_id=ur.role_id JOIN permissions p ON p.id=rp.permission_id WHERE ur.user_id=?", String.class, a.id()));
        return new Account(a.id(),a.username(),a.email(),a.passwordHash(),a.status(),a.lockedUntil(),a.suspendedAt(),a.mfaSecret(),a.mfaEnabled(),roles,permissions.stream().map(p -> "PERM_"+p).collect(java.util.stream.Collectors.toSet()));
    }

    private void validatePassword(String password) {
        if (password.length() < minimumPasswordLength || password.length() > 128 || password.getBytes(StandardCharsets.UTF_8).length > 72 || password.chars().anyMatch(Character::isISOControl)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password does not meet the password policy");
    }

    private boolean passwordMatches(String candidate, String encoded) {
        return candidate != null && candidate.getBytes(StandardCharsets.UTF_8).length <= 72 && passwords.matches(candidate, encoded);
    }

    private String newOpaqueToken() { byte[] bytes = new byte[32]; RANDOM.nextBytes(bytes); return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes); }
    private static String hashToken(String token) { return AuthAuditService.hash(token); }
    private static String safe(String value) { return value == null ? "unknown" : value; }
    private static String truncate(String value, int max) { return value == null ? null : value.substring(0, Math.min(value.length(), max)); }
    private static Instant instant(Object value) { if (value instanceof Timestamp t) return t.toInstant(); if (value instanceof java.time.LocalDateTime t) return t.toInstant(java.time.ZoneOffset.UTC); if (value instanceof Instant i) return i; throw new IllegalArgumentException("Unexpected timestamp type"); }
    private static Instant toInstant(Timestamp value) { return value == null ? null : value.toInstant(); }
    private static ResponseStatusException unauthorized() { return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials or token"); }

    private record Account(long id, String username, String email, String passwordHash, String status,
            Instant lockedUntil, Instant suspendedAt, byte[] mfaSecret, boolean mfaEnabled,
            Set<String> roles, Set<String> permissions) { }
}
