package com.sunsetbet.platform.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.HashSet;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers(disabledWithoutDocker = true)
class DomainSchemaMigrationTest {
  @Container
  static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
      .withDatabaseName("sunsetbet").withUsername("sunsetbet").withPassword("test-only-password");

  @BeforeAll
  static void migrate() {
    Flyway.configure().dataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword())
        .locations("classpath:db/migration").load().migrate();
  }

  @Test
  void migrationCreatesDomainTablesAndEtbCurrency() throws SQLException {
    try (Connection connection = connection()) {
      var tables = connection.getMetaData().getTables("sunsetbet", null, "%", new String[] {"TABLE"});
      var names = new HashSet<String>();
      while (tables.next()) names.add(tables.getString("TABLE_NAME"));
      assertThat(names).contains("users", "customer_profiles", "sports_events", "betting_markets",
          "odds_history", "bet_placements", "bet_selections", "bet_selection_results", "bet_settlements", "wallets",
          "ledger_entries", "deposit_requests", "withdrawal_requests", "risk_assessments",
          "self_exclusions", "notification_outbox", "report_runs", "system_settings", "audit_events",
          "auth_sessions", "auth_refresh_tokens", "password_reset_tokens", "auth_rate_limits", "security_audit_events", "administrative_change_requests",
          "jurisdiction_eligibility_policies", "identity_verification_cases", "identity_verification_decisions", "customer_eligibility_assessments",
          "countries","leagues","seasons","teams","event_external_identifiers","competition_external_identifiers","participant_external_identifiers","sports_event_results","sports_event_status_history","sports_event_schedule_history",
          "market_type_definitions","market_settlement_rules","market_odds_settings","betting_controls","betting_risk_controls","bet_placement_outbox");
      assertThat(names).contains("fraud_detection_rules", "fraud_signal_events", "fraud_alerts", "fraud_cases", "fraud_case_evidence", "fraud_case_history");
      assertThat(names).contains("responsible_gambling_restrictions", "responsible_gambling_limit_change_requests", "responsible_gambling_support_resources");
      assertThat(names).contains("notification_user_settings", "notification_device_tokens", "player_notifications", "notification_preference_history");
      assertThat(names).contains("runtime_betting_controls", "sport_betting_controls", "runtime_settings_history", "scheduler_job_configs", "scheduler_job_locks", "scheduler_job_config_history");
      var currentColumns=new HashSet<String>();
      var columns=connection.getMetaData().getColumns("sunsetbet",null,"odds_current","%");
      while(columns.next())currentColumns.add(columns.getString("COLUMN_NAME"));
      assertThat(currentColumns).contains("decimal_odds","source_version","source_kind","provider_key","source_timestamp_utc","expires_at_utc","applied_margin","changed_by");
      var historyColumns=new HashSet<String>();
      columns=connection.getMetaData().getColumns("sunsetbet",null,"odds_history","%");
      while(columns.next())historyColumns.add(columns.getString("COLUMN_NAME"));
      assertThat(historyColumns).contains("raw_decimal_odds","source_kind","provider_message_id","source_timestamp_utc","change_id","expires_at_utc");
      var selectionColumns=new HashSet<String>();
      columns=connection.getMetaData().getColumns("sunsetbet",null,"bet_selections","%");
      while(columns.next())selectionColumns.add(columns.getString("COLUMN_NAME"));
      assertThat(selectionColumns).contains("odds_at_placement","odds_version_snapshot");
      var placementColumns=new HashSet<String>();
      columns=connection.getMetaData().getColumns("sunsetbet",null,"bet_placements","%");
      while(columns.next())placementColumns.add(columns.getString("COLUMN_NAME"));
      assertThat(placementColumns).contains("accepted_changed_odds","receipt_id","potential_net_winnings");
      try (var marketTypes = connection.createStatement().executeQuery("SELECT market_type FROM market_type_definitions WHERE sport_id=(SELECT id FROM sports WHERE sport_key='football')")) {
        var definitions = new HashSet<String>();
        while (marketTypes.next()) definitions.add(marketTypes.getString(1));
        assertThat(definitions).contains("FULL_TIME_RESULT", "DOUBLE_CHANCE", "BOTH_TEAMS_TO_SCORE", "TOTAL_GOALS", "DRAW_NO_BET", "HALF_TIME_RESULT", "ASIAN_HANDICAP", "CORRECT_SCORE");
      }
      try (var roleQuery = connection.createStatement().executeQuery("SELECT role_key FROM roles")) {
        var roles = new HashSet<String>();
        while (roleQuery.next()) roles.add(roleQuery.getString(1));
        assertThat(roles).contains("SUPER_ADMIN", "ADMIN", "SPORTS_MANAGER", "TRADER", "RISK_MANAGER",
            "FINANCE_MAKER", "FINANCE_CHECKER", "COMPLIANCE_OFFICER", "CUSTOMER_SUPPORT", "AUDITOR", "PLAYER");
      }
      var indexes = connection.getMetaData().getIndexInfo("sunsetbet", null, "sports_events", false, false);
      var indexNames = new HashSet<String>();
      while (indexes.next()) {
        if (indexes.getString("INDEX_NAME") != null) indexNames.add(indexes.getString("INDEX_NAME"));
      }
      assertThat(indexNames).contains("ix_events_competition_schedule", "ix_events_status_schedule");
      try (var policy = connection.createStatement().executeQuery("SELECT enabled,real_money_approved,minimum_age FROM jurisdiction_eligibility_policies WHERE country_code='ET'")) {
        assertThat(policy.next()).isTrue();
        assertThat(policy.getBoolean("enabled")).isTrue();
        assertThat(policy.getBoolean("real_money_approved")).isFalse();
        assertThat(policy.getInt("minimum_age")).isEqualTo(18);
      }
      try (var query = connection.createStatement().executeQuery("SELECT minor_units FROM currencies WHERE code='ETB'")) {
        assertThat(query.next()).isTrue();
        assertThat(query.getInt(1)).isEqualTo(2);
      }
    }
  }

  @Test
  void runtimeJobsHaveSafeIntervalsAndEmergencyControlsStartEnabled() throws SQLException {
    try (Connection connection=connection();var statement=connection.createStatement()) {
      try(var controls=statement.executeQuery("SELECT enabled,maintenance_mode FROM runtime_betting_controls WHERE id=1")) {
        assertThat(controls.next()).isTrue();assertThat(controls.getBoolean(1)).isTrue();assertThat(controls.getBoolean(2)).isFalse();
      }
      try(var jobs=statement.executeQuery("SELECT job_key FROM scheduler_job_configs")) {
        var keys=new HashSet<String>();while(jobs.next())keys.add(jobs.getString(1));
        assertThat(keys).contains("sports-data-synchronization","odds-synchronization","event-status-updates","market-closure","settlement-processing","daily-financial-reconciliation","notification-delivery","fraud-detection-scan","auth-rate-limit-cleanup","operational-health-checks");
      }
      try(var invalid=connection.prepareStatement("UPDATE scheduler_job_configs SET interval_seconds=minimum_interval_seconds-1 WHERE job_key='odds-synchronization'")) {
        assertThatThrownBy(invalid::executeUpdate).isInstanceOf(SQLException.class);
      }
    }
  }

  @Test
  void foreignKeysIdempotencyAndImmutableRecordsAreEnforced() throws SQLException {
    try (Connection connection = connection(); var statement = connection.createStatement()) {
      statement.executeUpdate("INSERT INTO users(username,password_hash,status,created_at_utc,updated_at_utc) VALUES ('player','hash','ACTIVE',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
      statement.executeUpdate("INSERT INTO bet_slips(user_id,currency_code,status,created_at_utc,updated_at_utc) VALUES (1,'ETB','DRAFT',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
      statement.executeUpdate("INSERT INTO bet_placements(slip_id,user_id,currency_code,stake,potential_payout,potential_net_winnings,receipt_id,status,idempotency_key,request_hash,placed_at_utc) VALUES (1,1,'ETB',10.00,20.00,10.00,UUID(),'ACCEPTED','request-1',REPEAT('a',64),UTC_TIMESTAMP(6))");
      assertThatThrownBy(() -> statement.executeUpdate("INSERT INTO bet_placements(slip_id,user_id,currency_code,stake,potential_payout,potential_net_winnings,receipt_id,status,idempotency_key,request_hash,placed_at_utc) VALUES (1,1,'ETB',10.00,20.00,10.00,UUID(),'ACCEPTED','request-1',REPEAT('a',64),UTC_TIMESTAMP(6))"))
          .isInstanceOf(SQLException.class);
      assertThatThrownBy(() -> statement.executeUpdate("DELETE FROM bet_placements WHERE id=1"))
          .isInstanceOf(SQLException.class);
      assertThatThrownBy(() -> statement.executeUpdate("INSERT INTO bet_slips(user_id,currency_code,status,created_at_utc,updated_at_utc) VALUES (999,'ETB','DRAFT',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))"))
          .isInstanceOf(SQLException.class);
    }
  }

  @Test
  void fraudRulesAndReasonCodedReviewPermissionsAreSeeded() throws SQLException {
    try (Connection connection = connection(); var statement = connection.createStatement()) {
      try (var rules = statement.executeQuery("SELECT rule_key FROM fraud_detection_rules")) {
        var keys = new HashSet<String>();
        while (rules.next()) keys.add(rules.getString(1));
        assertThat(keys).contains("DUPLICATE_IDENTITY_CANDIDATE", "SHARED_DEVICE_ACCOUNTS", "SHARED_NETWORK_ACCOUNTS",
            "ACCOUNT_TAKEOVER_INDICATOR", "DUPLICATE_DEPOSIT_REFERENCE", "RESTRICTION_BYPASS_ATTEMPT", "COORDINATED_BETTING_PATTERN");
      }
      try (var permissions = statement.executeQuery("SELECT permission_key FROM permissions WHERE permission_key LIKE 'FRAUD_%'")) {
        var keys = new HashSet<String>();
        while (permissions.next()) keys.add(permissions.getString(1));
        assertThat(keys).contains("FRAUD_ALERT_READ", "FRAUD_CASE_MANAGE", "FRAUD_RULES_MANAGE");
      }
    }
  }

  @Test
  void promotionalOutboxMessagesAreSuppressedForSelfExcludedPlayers() throws SQLException {
    try (Connection connection = connection(); var statement = connection.createStatement()) {
      statement.executeUpdate("INSERT INTO users(username,password_hash,status,created_at_utc,updated_at_utc) VALUES ('rg-promo-test','hash','ACTIVE',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
      statement.executeUpdate("SET @rg_test_user=LAST_INSERT_ID()");
      statement.executeUpdate("INSERT INTO self_exclusions(user_id,status,starts_at_utc,requested_at_utc) VALUES (@rg_test_user,'ACTIVE',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
      statement.executeUpdate("INSERT INTO notification_outbox(user_id,channel,template_key,aggregate_type,aggregate_id,payload,status,created_at_utc,available_at_utc) VALUES (@rg_test_user,'EMAIL','PROMO_WEEKEND','PLAYER','test',JSON_OBJECT(),'PENDING',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
      try (var query = statement.executeQuery("SELECT status FROM notification_outbox WHERE template_key='PROMO_WEEKEND'")) {
        assertThat(query.next()).isTrue();
        assertThat(query.getString(1)).isEqualTo("CANCELLED");
      }
    }
  }

  @Test
  void marketingOutboxRequiresPreferenceAndRestrictionTriggerCancelsIt() throws SQLException {
    try (Connection connection = connection(); var statement = connection.createStatement()) {
      String username="rg-marketing-"+java.util.UUID.randomUUID();
      statement.executeUpdate("INSERT INTO users(username,password_hash,status,created_at_utc,updated_at_utc) VALUES ('"+username+"','hash','ACTIVE',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
      statement.executeUpdate("SET @marketing_user=LAST_INSERT_ID()");
      statement.executeUpdate("INSERT INTO notification_preferences(user_id,channel,category,enabled,consent_updated_at_utc,consent_source) VALUES(@marketing_user,'EMAIL','MARKETING',TRUE,UTC_TIMESTAMP(6),'PLAYER_SETTINGS')");
      statement.executeUpdate("INSERT INTO self_exclusions(user_id,status,starts_at_utc,requested_at_utc) VALUES(@marketing_user,'ACTIVE',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
      statement.executeUpdate("INSERT INTO notification_outbox(user_id,channel,template_key,aggregate_type,aggregate_id,payload,status,created_at_utc,available_at_utc,category,deduplication_key,locale_code) VALUES(@marketing_user,'EMAIL','offer.notice','PROMOTION','event-1',JSON_OBJECT(),'PENDING',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6),'MARKETING','rg-marketing-test','en')");
      try (var query = statement.executeQuery("SELECT status FROM notification_outbox WHERE deduplication_key='rg-marketing-test'")) {
        assertThat(query.next()).isTrue();
        assertThat(query.getString(1)).isEqualTo("CANCELLED");
      }
    }
  }

  private Connection connection() throws SQLException {
    return DriverManager.getConnection(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
  }
}
