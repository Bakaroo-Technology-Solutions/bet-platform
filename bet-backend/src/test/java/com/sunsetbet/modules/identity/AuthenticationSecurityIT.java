package com.sunsetbet.modules.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers(disabledWithoutDocker = true)
class AuthenticationSecurityIT {
    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("auth_test").withUsername("auth_test").withPassword("test-only-password");
    private static JdbcTemplate jdbc;
    private static BCryptPasswordEncoder encoder;
    private static AuthTokenService tokens;
    private static MfaCipher mfaCipher;
    private static AuthAuditService audit;
    private static final String TEST_KEY = Base64.getEncoder().encodeToString(new byte[32]);

    @BeforeAll
    static void initializeSchema() {
        Flyway.configure().dataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword())
                .locations("classpath:db/migration").load().migrate();
        var dataSource = new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        encoder = new BCryptPasswordEncoder(4);
        tokens = new AuthTokenService(TEST_KEY, java.time.Duration.ofMinutes(5));
        mfaCipher = new MfaCipher(TEST_KEY);
        audit = new AuthAuditService(jdbc);
    }

    @Test
    void playerLoginRefreshRotationAndReplayDetectionRevokeTheSession() {
        long user = createUser("PLAYER", false, null);
        AuthenticationService auth = service(new AtomicReference<>());
        TokenResponse first = auth.login(new LoginRequest(username(user), "CorrectHorseBattery1!", null, "Android phone"), "192.0.2.1", "SunsetBet/1", "trace-a");
        assertThat(first.accessToken()).isNotBlank();
        assertThat(first.refreshToken()).isNotEqualTo(first.accessToken());
        assertThat(auth.sessions(user, first.sessionId())).singleElement().satisfies(s -> {
            assertThat(s.current()).isTrue();
            assertThat(s.deviceName()).isEqualTo("Android phone");
        });

        TokenResponse rotated = auth.refresh(first.refreshToken(), "Android phone", "SunsetBet/1", "192.0.2.1", "trace-b");
        assertThat(rotated.refreshToken()).isNotEqualTo(first.refreshToken());
        assertThat(rotated.sessionId()).isEqualTo(first.sessionId());
        assertThatThrownBy(() -> auth.refresh(first.refreshToken(), null, null, "192.0.2.1", "trace-c"))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> auth.refresh(rotated.refreshToken(), null, null, "192.0.2.1", "trace-d"))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(jdbc.queryForObject("SELECT revoked_at_utc IS NOT NULL FROM auth_sessions WHERE id=?", Boolean.class, first.sessionId())).isTrue();
    }

    @Test
    void logoutRevokesTheCurrentSessionAndItsRefreshToken() {
        long user = createUser("PLAYER", false, null);
        AuthenticationService auth = service(new AtomicReference<>());
        TokenResponse signedIn = auth.login(new LoginRequest(username(user), "CorrectHorseBattery1!", null, null), "192.0.2.7", null, "trace-logout-login");
        auth.logout(user, signedIn.sessionId(), "trace-logout", "192.0.2.7");
        assertThatThrownBy(() -> auth.refresh(signedIn.refreshToken(), null, null, "192.0.2.7", "trace-logout-refresh"))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(auth.sessions(user, signedIn.sessionId())).anySatisfy(session -> assertThat(session.status()).isEqualTo("REVOKED"));
    }

    @Test
    void failedLoginsLockTheAccountAndPreventGoodCredentialsDuringLockout() {
        long user = createUser("PLAYER", false, null);
        AuthenticationService auth = service(new AtomicReference<>());
        for (int attempt = 0; attempt < 5; attempt++) {
            assertThatThrownBy(() -> auth.login(new LoginRequest(username(user), "incorrect", null, null), "192.0.2.2", null, "trace-lock"))
                    .isInstanceOf(ResponseStatusException.class);
        }
        assertThat(jdbc.queryForObject("SELECT failed_login_count FROM users WHERE id=?", Integer.class, user)).isEqualTo(5);
        assertThatThrownBy(() -> auth.login(new LoginRequest(username(user), "CorrectHorseBattery1!", null, null), "192.0.2.2", null, "trace-locked"))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void passwordResetIsDeliveredOnceUpdatesPasswordAndRevokesSessions() {
        long user = createUser("PLAYER", false, null);
        AtomicReference<String> deliveredToken = new AtomicReference<>();
        AuthenticationService auth = service(deliveredToken);
        TokenResponse active = auth.login(new LoginRequest(username(user), "CorrectHorseBattery1!", null, null), "192.0.2.3", null, "trace-reset-login");
        auth.requestPasswordReset(username(user), "192.0.2.3", "trace-reset-request");
        assertThat(deliveredToken.get()).isNotBlank();
        auth.resetPassword(deliveredToken.get(), "AnotherCorrectBattery2!", "trace-reset-confirm", "192.0.2.3");
        assertThat(jdbc.queryForObject("SELECT revoked_at_utc IS NOT NULL FROM auth_sessions WHERE id=?", Boolean.class, active.sessionId())).isTrue();
        assertThatThrownBy(() -> auth.resetPassword(deliveredToken.get(), "ThirdCorrectBattery3!", "trace-reset-repeat", "192.0.2.3"))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> auth.login(new LoginRequest(username(user), "CorrectHorseBattery1!", null, null), "192.0.2.3", null, "trace-old-password"))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(auth.login(new LoginRequest(username(user), "AnotherCorrectBattery2!", null, null), "192.0.2.3", null, "trace-new-password").accessToken()).isNotBlank();
    }

    @Test
    void staffMustEnrollTotpBeforeLoginAndMustProvideAValidCode() {
        long staff = createUser("ADMIN", false, null);
        AuthenticationService auth = service(new AtomicReference<>());
        assertThatThrownBy(() -> auth.login(new LoginRequest(username(staff), "CorrectHorseBattery1!", null, null), "192.0.2.4", null, "trace-mfa-required"))
                .isInstanceOf(ResponseStatusException.class);
        MfaEnrollmentResponse enrollment = auth.enrollMfa(new MfaEnrollmentRequest(username(staff), "CorrectHorseBattery1!"), "trace-enroll", "192.0.2.4");
        assertThat(enrollment.provisioningUri()).startsWith("otpauth://totp/");
        String currentCode = Totp.code(enrollment.secret(), Instant.now().getEpochSecond() / 30);
        auth.confirmMfa(new MfaConfirmRequest(username(staff), "CorrectHorseBattery1!", currentCode), "trace-confirm", "192.0.2.4");
        String wrongCode = "000000".equals(currentCode) ? "000001" : "000000";
        assertThatThrownBy(() -> auth.login(new LoginRequest(username(staff), "CorrectHorseBattery1!", wrongCode, null), "192.0.2.4", null, "trace-mfa-invalid"))
                .isInstanceOf(ResponseStatusException.class);
        TokenResponse signedIn = auth.login(new LoginRequest(username(staff), "CorrectHorseBattery1!", Totp.code(enrollment.secret(), Instant.now().getEpochSecond() / 30), null), "192.0.2.4", null, "trace-mfa-valid");
        assertThat(signedIn.accessToken()).isNotBlank();
    }

    @Test
    void suspensionRevokesExistingSessionsAndReinstatementAllowsFreshLogin() {
        long operator = createUser("ADMIN", true, null);
        long player = createUser("PLAYER", false, null);
        AuthenticationService auth = service(new AtomicReference<>());
        TokenResponse signedIn = auth.login(new LoginRequest(username(player), "CorrectHorseBattery1!", null, null), "192.0.2.6", null, "trace-suspend-login");
        var accounts = new AccountAdministrationService(jdbc, audit, new SensitiveActionPolicy());
        accounts.suspend(operator, player, "trace-suspend", "192.0.2.6");
        assertThat(auth.sessions(player, signedIn.sessionId())).anySatisfy(session -> {
            assertThat(session.status()).isEqualTo("REVOKED");
        });
        assertThatThrownBy(() -> auth.refresh(signedIn.refreshToken(), null, null, "192.0.2.6", "trace-suspend-refresh"))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> auth.login(new LoginRequest(username(player), "CorrectHorseBattery1!", null, null), "192.0.2.6", null, "trace-suspended-login"))
                .isInstanceOf(ResponseStatusException.class);
        accounts.reinstate(operator, player, "trace-reinstate", "192.0.2.6");
        assertThat(auth.login(new LoginRequest(username(player), "CorrectHorseBattery1!", null, null), "192.0.2.6", null, "trace-reinstated-login").accessToken()).isNotBlank();
    }

    @Test
    void roleAssignmentCannotSelfGrantEscalateOrCombineFinanceDuties() {
        long admin = createUser("ADMIN", true, null);
        long player = createUser("PLAYER", true, null);
        var service = new AccountAdministrationService(jdbc, audit, new SensitiveActionPolicy());
        assertThatThrownBy(() -> service.assignRole(admin, admin, "RISK_MANAGER", "trace-self", "192.0.2.5"))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.assignRole(admin, player, "FINANCE_CHECKER", "trace-escalate", "192.0.2.5"))
                .isInstanceOf(ResponseStatusException.class);

        long superAdmin = createUser("SUPER_ADMIN", true, null);
        service.assignRole(superAdmin, player, "FINANCE_MAKER", "trace-maker", "192.0.2.5");
        assertThatThrownBy(() -> service.assignRole(superAdmin, player, "FINANCE_CHECKER", "trace-checker", "192.0.2.5"))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.assignRole(superAdmin, player, "SUPER_ADMIN", "trace-root", "192.0.2.5"))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void sensitiveAdministrativeChangeRequiresASeparateAuthorizedApproverAndIsIdempotent() {
        long maker = createUser("ADMIN", true, null);
        long reviewer = createUser("ADMIN", true, null);
        long target = createUser("PLAYER", false, null);
        var accounts = new AccountAdministrationService(jdbc, audit, new SensitiveActionPolicy());
        String requestId = accounts.requestChange(maker, target, "SUSPEND", null, "suspend-target-1", "trace-admin-request", "192.0.2.8");
        assertThat(accounts.requestChange(maker, target, "SUSPEND", null, "suspend-target-1", "trace-admin-retry", "192.0.2.8")).isEqualTo(requestId);
        assertThat(accounts.pendingChanges(reviewer)).anySatisfy(change -> assertThat(change.requestId()).isEqualTo(requestId));
        assertThatThrownBy(() -> accounts.approveChange(maker, requestId, "trace-maker-approval", "192.0.2.8"))
                .isInstanceOf(ResponseStatusException.class);
        accounts.approveChange(reviewer, requestId, "trace-reviewer-approval", "192.0.2.9");
        assertThat(jdbc.queryForObject("SELECT suspended_at_utc IS NOT NULL FROM users WHERE id=?", Boolean.class, target)).isTrue();
        assertThatThrownBy(() -> accounts.approveChange(reviewer, requestId, "trace-repeat-approval", "192.0.2.9"))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> accounts.requestChange(maker, target, "REINSTATE", null, "suspend-target-1", "trace-conflicting-idempotency", "192.0.2.8"))
                .isInstanceOf(ResponseStatusException.class);
    }

    private static AuthenticationService service(AtomicReference<String> deliveredToken) {
        PasswordResetMailer mailer = (email, rawToken) -> deliveredToken.set(rawToken);
        return new AuthenticationService(jdbc, encoder, tokens, mfaCipher, audit, mailer,
                java.time.Duration.ofDays(14), 12, new com.sunsetbet.platform.security.PiiProtection(TEST_KEY, TEST_KEY));
    }

    private static long createUser(String role, boolean mfaEnabled, String encryptedSecret) {
        String unique = UUID.randomUUID().toString().replace("-", "");
        String username = "auth" + unique;
        jdbc.update("INSERT INTO users(username,email,password_hash,status,created_at_utc,updated_at_utc,mfa_enabled,mfa_secret_ciphertext) VALUES (?,?,?,'ACTIVE',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6),?,?)",
                username, username + "@example.test", encoder.encode("CorrectHorseBattery1!"), mfaEnabled, encryptedSecret);
        long id = jdbc.queryForObject("SELECT id FROM users WHERE username=?", Long.class, username);
        jdbc.update("INSERT INTO user_roles(user_id,role_id,granted_at_utc) SELECT ?,id,UTC_TIMESTAMP(6) FROM roles WHERE role_key=?", id, role);
        return id;
    }

    private static String username(long userId) { return jdbc.queryForObject("SELECT username FROM users WHERE id=?", String.class, userId); }
}
