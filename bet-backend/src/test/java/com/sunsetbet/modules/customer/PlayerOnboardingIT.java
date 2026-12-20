package com.sunsetbet.modules.customer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sunsetbet.modules.customer.PlayerOnboardingDtos.RegistrationRequest;
import com.sunsetbet.modules.customer.PlayerOnboardingDtos.VerificationDecisionRequest;
import com.sunsetbet.platform.security.PiiProtection;
import java.time.LocalDate;
import java.util.Base64;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers(disabledWithoutDocker = true)
class PlayerOnboardingIT {
    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("player_test").withUsername("player_test").withPassword("test-only-password");
    private static JdbcTemplate jdbc;
    private static PlayerOnboardingService service;
    private static long reviewer;

    @BeforeAll
    static void initialize() {
        Flyway.configure().dataSource(MYSQL.getJdbcUrl(),MYSQL.getUsername(),MYSQL.getPassword()).locations("classpath:db/migration").load().migrate();
        jdbc=new JdbcTemplate(new DriverManagerDataSource(MYSQL.getJdbcUrl(),MYSQL.getUsername(),MYSQL.getPassword()));
        String id=UUID.randomUUID().toString().replace("-","");
        jdbc.update("INSERT INTO users(username,password_hash,status,created_at_utc,updated_at_utc) VALUES(?,'hash','ACTIVE',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))","reviewer"+id);
        reviewer=jdbc.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
        String key=Base64.getEncoder().encodeToString(new byte[32]);
        service=new PlayerOnboardingService(jdbc,new BCryptPasswordEncoder(4),new PiiProtection(key,Base64.getEncoder().encodeToString(new byte[32])),"Africa/Addis_Ababa",false,"v1","v1");
    }

    @Test
    void registrationEncryptsPersonalDataAndDoesNotTreatContactAsIdentity() {
        long player=register();
        assertThat(jdbc.queryForObject("SELECT player_status FROM customer_profiles WHERE user_id=?",String.class,player)).isEqualTo("PENDING_VERIFICATION");
        assertThat(jdbc.queryForObject("SELECT status FROM identity_verification_cases WHERE user_id=?",String.class,player)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM customer_consents WHERE user_id=? AND decision='GRANTED'",Integer.class,player)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT first_name_ciphertext IS NOT NULL AND birth_date_ciphertext IS NOT NULL AND address_ciphertext IS NOT NULL FROM customer_profiles WHERE user_id=?",Boolean.class,player)).isTrue();
        assertThat(jdbc.queryForObject("SELECT email IS NULL AND phone_e164 IS NULL FROM users WHERE id=?",Boolean.class,player)).isTrue();
        var eligibility=service.assess(player);
        assertThat(eligibility.eligibleToBet()).isFalse();
        assertThat(eligibility.reasons()).contains("PLAYER_STATUS_PENDING_VERIFICATION","IDENTITY_PENDING");
    }

    @Test
    void complianceIdentityDecisionActivatesEligiblePlayerButRealMoneyStaysOff() {
        long player=register();
        long caseId=jdbc.queryForObject("SELECT id FROM identity_verification_cases WHERE user_id=?",Long.class,player);
        service.decide(caseId,reviewer,new VerificationDecisionRequest("VERIFIED","DOCUMENT_REVIEWED","checked through approved workflow"));
        var eligibility=service.assess(player);
        assertThat(eligibility.eligibleToBet()).isTrue();
        assertThat(eligibility.eligibleForRealMoney()).isFalse();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM identity_verification_decisions WHERE case_id=?",Integer.class,caseId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT player_status FROM customer_profiles WHERE user_id=?",String.class,player)).isEqualTo("ACTIVE");
    }

    @Test
    void rejectedIdentityBlocksPlayerAndPersistsDecision() {
        long player=register();
        long caseId=jdbc.queryForObject("SELECT id FROM identity_verification_cases WHERE user_id=?",Long.class,player);
        service.decide(caseId,reviewer,new VerificationDecisionRequest("REJECTED","DOCUMENT_INVALID","identity review rejected"));
        var eligibility=service.assess(player);
        assertThat(eligibility.eligibleToBet()).isFalse();
        assertThat(eligibility.reasons()).contains("PLAYER_STATUS_BLOCKED","IDENTITY_REJECTED");
    }

    @Test
    void selfExcludedIdentityCannotRegisterAgainWithDifferentContactDetails() {
        long player=register();
        jdbc.update("UPDATE customer_profiles SET player_status='SELF_EXCLUDED' WHERE user_id=?",player);
        var duplicate=new RegistrationRequest("Ada","Player","+251922000111","new-account@example.test",LocalDate.now().minusYears(25),"AnotherSecurePass1!","ET","Different street 12","en","v1","v1",true,true);
        assertThatThrownBy(()->service.register(duplicate))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .hasMessageContaining("Unable to create an account");
    }

    @Test
    void publicRegistrationIsRateLimitedByAnIrreversibleKeyedNetworkBucket() {
        RegistrationRateLimiter limiter=new RegistrationRateLimiter(jdbc,new PiiProtection(Base64.getEncoder().encodeToString(new byte[32]),Base64.getEncoder().encodeToString(new byte[32])));
        for(int attempt=0;attempt<9;attempt++) limiter.check("192.0.2.44");
        org.assertj.core.api.Assertions.assertThatThrownBy(()->limiter.check("192.0.2.44"))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .hasMessageContaining("rate limited");
    }

    private long register() {
        String nonce=UUID.randomUUID().toString().substring(0,8);
        var request=new RegistrationRequest("Ada","Player","+251911"+String.format("%06d",Math.abs(nonce.hashCode())%1_000_000),"ada"+nonce+"@example.test",LocalDate.now().minusYears(25),"CorrectHorseBattery1!","ET","Example street 10","en","v1","v1",true,true);
        return service.register(request).playerId();
    }
}
