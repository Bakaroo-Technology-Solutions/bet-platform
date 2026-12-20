package com.sunsetbet.modules.markets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sunsetbet.modules.markets.FootballMarketRules.*;
import com.sunsetbet.modules.markets.MarketDtos.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers(disabledWithoutDocker=true)
class FootballMarketIntegrationIT {
    @Container static final MySQLContainer<?> MYSQL=new MySQLContainer<>("mysql:8.4").withDatabaseName("markets_test").withUsername("markets_test").withPassword("test-only-password");
    private static JdbcTemplate jdbc;
    private static FootballMarketService service;
    private static long actor;

    @BeforeAll static void initialize(){
        Flyway.configure().dataSource(MYSQL.getJdbcUrl(),MYSQL.getUsername(),MYSQL.getPassword()).locations("classpath:db/migration").load().migrate();
        jdbc=new JdbcTemplate(new DriverManagerDataSource(MYSQL.getJdbcUrl(),MYSQL.getUsername(),MYSQL.getPassword()));
        String username="market-admin-"+UUID.randomUUID();
        jdbc.update("INSERT INTO users(username,password_hash,status,created_at_utc,updated_at_utc) VALUES(?,'test','ACTIVE',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",username);
        actor=jdbc.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
        service=new FootballMarketService(jdbc,new ObjectMapper());
    }

    @Test void marketRulesAreVersionedAndAcceptedSelectionKeepsOriginalSnapshot(){
        long event=jdbc.queryForObject("SELECT id FROM sports_events WHERE event_key='synthetic:football:et-premier:fixture-1'",Long.class);
        MarketView created=service.create(new MarketCreateRequest(event,"it-"+UUID.randomUUID(),Type.TOTAL_GOALS,new BigDecimal("2.5"),Period.FULL_TIME,ScoringScope.REGULATION_TIME,CancellationRule.VOID_IF_ABANDONED_UNLESS_OFFICIAL,List.of("OVER","UNDER")),actor);
        assertThat(created.status()).isEqualTo(Status.CLOSED);
        assertThat(created.currentRule().version()).isEqualTo(1);

        String username="market-player-"+UUID.randomUUID();
        jdbc.update("INSERT INTO users(username,password_hash,status,created_at_utc,updated_at_utc) VALUES(?,'test','ACTIVE',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",username);
        long user=jdbc.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
        jdbc.update("INSERT INTO bet_slips(user_id,currency_code,status,created_at_utc,updated_at_utc) VALUES(?,'ETB','SUBMITTED',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",user);
        long slip=jdbc.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
        long outcome=jdbc.queryForObject("SELECT id FROM market_outcomes WHERE market_id=? AND outcome_key='OVER'",Long.class,created.id());
        jdbc.update("INSERT INTO bet_slip_items(slip_id,outcome_id,quoted_odds,added_at_utc) VALUES(?,?,2.50000,UTC_TIMESTAMP(6))",slip,outcome);
        jdbc.update("INSERT INTO bet_placements(slip_id,user_id,currency_code,stake,potential_payout,status,idempotency_key,request_hash,placed_at_utc) VALUES(?,?,'ETB',10,25,'ACCEPTED',?,'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa',UTC_TIMESTAMP(6))",slip,user,"idem-"+UUID.randomUUID());
        long placement=jdbc.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
        jdbc.update("INSERT INTO odds_current(outcome_id,decimal_odds,source_version,updated_at_utc,expires_at_utc) VALUES(?,2.50000,1,UTC_TIMESTAMP(6),DATE_ADD(UTC_TIMESTAMP(6),INTERVAL 10 MINUTE))",outcome);
        jdbc.update("INSERT INTO odds_current(outcome_id,decimal_odds,source_version,updated_at_utc,expires_at_utc) VALUES((SELECT id FROM market_outcomes WHERE market_id=? AND outcome_key='UNDER'),1.50000,1,UTC_TIMESTAMP(6),DATE_ADD(UTC_TIMESTAMP(6),INTERVAL 10 MINUTE))",created.id());
        MarketView openedForBet=service.transition(created.id(),actor,new TransitionRequest(created.version(),Status.OPEN,"TEST_OPEN"),false);
        jdbc.update("INSERT INTO bet_selections(placement_id,outcome_id,market_id,market_key_snapshot,outcome_key_snapshot,odds_at_placement,odds_version_snapshot,settlement_rule_version_snapshot,settlement_rule_snapshot) SELECT ?,?,?,?, ?,2.50000,1,r.rule_version,JSON_OBJECT('ruleVersion',r.rule_version,'scoringScope',r.scoring_scope,'matchPeriod',r.match_period,'cancellationRule',r.cancellation_rule,'conditions',r.settlement_conditions) FROM market_settlement_rules r WHERE r.market_id=? AND r.rule_version=1",placement,outcome,created.id(),created.marketKey(),"OVER",created.id());
        MarketView closed=service.transition(created.id(),actor,new TransitionRequest(openedForBet.version(),Status.CLOSED,"TEST_CLOSE"),false);

        MarketView updated=service.changeRules(created.id(),actor,new RuleChangeRequest(closed.version(),ScoringScope.REGULATION_TIME,Period.FULL_TIME,CancellationRule.VOID_IF_CANCELLED));
        assertThat(updated.currentRule().version()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT settlement_rule_version_snapshot FROM bet_selections WHERE placement_id=?",Integer.class,placement)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT odds_version_snapshot FROM bet_selections WHERE placement_id=?",Long.class,placement)).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT cancellation_rule FROM market_settlement_rules WHERE market_id=? AND rule_version=1",String.class,created.id())).isEqualTo("VOID_IF_ABANDONED_UNLESS_OFFICIAL");
        assertThatThrownBy(()->jdbc.update("UPDATE market_settlement_rules SET cancellation_rule='VOID_IF_CANCELLED' WHERE market_id=? AND rule_version=1",created.id())).isInstanceOf(DataAccessException.class);

        long version=updated.version();
        MarketView opened=service.transition(created.id(),actor,new TransitionRequest(version,Status.OPEN,"TRADING_OPENED"),false);
        assertThat(opened.status()).isEqualTo(Status.OPEN);
        assertThatThrownBy(()->service.transition(created.id(),actor,new TransitionRequest(opened.version(),Status.SETTLED,"TRY_SETTLE"),false)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        MarketView voided=service.transition(created.id(),actor,new TransitionRequest(opened.version(),Status.VOIDED,"VOID"),false);
        assertThat(voided.status()).isEqualTo(Status.VOIDED);
        assertThatThrownBy(()->service.transition(created.id(),actor,new TransitionRequest(voided.version(),Status.OPEN,"REOPEN_TERMINAL"),false)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }
}
