package com.sunsetbet.modules.betslip;

import static com.sunsetbet.modules.betslip.BetSlipDtos.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;

import com.sunsetbet.modules.customer.PlayerOnboardingService;
import com.sunsetbet.modules.odds.OddsAcceptancePolicy;
import com.sunsetbet.modules.odds.OddsManagementService;
import com.sunsetbet.modules.responsibleplay.ResponsibleGamblingService;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.flywaydb.core.Flyway;

@Testcontainers(disabledWithoutDocker=true)
class BetPlacementConcurrencyIT {
    @Container static final MySQLContainer<?> MYSQL=new MySQLContainer<>("mysql:8.4").withDatabaseName("bet_engine").withUsername("bet_engine").withPassword("test-only-password");
    static JdbcTemplate jdbc; static TransactionTemplate tx; static BetSlipService slips; static PlayerOnboardingService eligibility;
    @BeforeAll static void start(){
        String url=MYSQL.getJdbcUrl();
        DataSource ds=new DriverManagerDataSource(url+(url.contains("?")?"&":"?")+"connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true",MYSQL.getUsername(),MYSQL.getPassword());
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();
        jdbc=new JdbcTemplate(ds); tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        eligibility=mock(PlayerOnboardingService.class); doNothing().when(eligibility).assertEligibleToBet(org.mockito.ArgumentMatchers.anyLong());
        var odds=new OddsManagementService(jdbc,mock(SimpMessagingTemplate.class),new OddsAcceptancePolicy(),event->{});
        slips=new BetSlipService(jdbc,odds,eligibility);
        slips.setResponsibleGamblingService(new ResponsibleGamblingService(jdbc,24));
    }

    @Test void duplicateConcurrentRetryReturnsOneReceiptAndPostsOneReservation(){
        Fixture f=fixture(new BigDecimal("20.00")); SubmitBetRequest request=f.request("retry-"+UUID.randomUUID());
        var start=new CountDownLatch(1); ExecutorService pool=Executors.newFixedThreadPool(2);
        try {
            Future<BetAcceptedView> a=pool.submit(()->{start.await();return place(f.userId,request);});
            Future<BetAcceptedView> b=pool.submit(()->{start.await();return place(f.userId,request);}); start.countDown();
            BetAcceptedView first=a.get(),second=b.get();
            assertThat(first.receiptId()).isEqualTo(second.receiptId());
            assertThat(first.selections()).hasSize(1);
            assertThat(first.potentialGrossReturns()).isEqualByComparingTo("20.00");
            assertThat(jdbc.queryForObject("SELECT available_balance FROM wallets WHERE id=?",BigDecimal.class,f.walletId)).isEqualByComparingTo("10.00");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bet_placements WHERE user_id=?",Integer.class,f.userId)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM wallet_transactions WHERE wallet_id=?",Integer.class,f.walletId)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ledger_entries le JOIN ledger_journals j ON j.id=le.journal_id WHERE j.source_type='BET_PLACEMENT' AND j.source_id IN (SELECT CAST(id AS CHAR) FROM bet_placements WHERE user_id=?)",Integer.class,f.userId)).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bet_placement_outbox WHERE placement_id=?",Integer.class,first.placementId())).isEqualTo(1);
        } catch(Exception e){throw new AssertionError(e);} finally {pool.shutdownNow();}
    }

    @Test void simultaneousDifferentSubmissionsCannotOverdrawOneWallet(){
        Fixture f=fixture(new BigDecimal("10.00"));
        SubmitBetRequest first=f.request("compete-a-"+UUID.randomUUID()),second=f.request("compete-b-"+UUID.randomUUID());
        var start=new CountDownLatch(1); ExecutorService pool=Executors.newFixedThreadPool(2);
        try {
            Future<BetAcceptedView> a=pool.submit(()->{start.await();return place(f.userId,first);});
            Future<BetAcceptedView> b=pool.submit(()->{start.await();return place(f.userId,second);}); start.countDown();
            int accepted=0; try{a.get();accepted++;}catch(Exception ignored){} try{b.get();accepted++;}catch(Exception ignored){}
            assertThat(accepted).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT available_balance FROM wallets WHERE id=?",BigDecimal.class,f.walletId)).isEqualByComparingTo("0.00");
            assertThat(jdbc.queryForObject("SELECT reserved_balance FROM wallets WHERE id=?",BigDecimal.class,f.walletId)).isEqualByComparingTo("10.00");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bet_placements WHERE user_id=?",Integer.class,f.userId)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ledger_entries le JOIN ledger_journals j ON j.id=le.journal_id WHERE j.source_type='BET_PLACEMENT' AND j.source_id IN (SELECT CAST(id AS CHAR) FROM bet_placements WHERE user_id=?)",Integer.class,f.userId)).isEqualTo(2);
        } catch(Exception e){throw new AssertionError(e);} finally {pool.shutdownNow();}
    }

    @Test void staleReviewedOddsCannotBeAccepted(){
        Fixture f=fixture(new BigDecimal("20.00"));
        jdbc.update("UPDATE odds_current SET decimal_odds=1.90000,source_version=2,updated_at_utc=UTC_TIMESTAMP(6) WHERE outcome_id=?",f.outcomeId);
        assertThatThrownBy(()->place(f.userId,f.request("stale-"+UUID.randomUUID())))
                .hasMessageContaining("Odds changed after review");
        assertThat(jdbc.queryForObject("SELECT available_balance FROM wallets WHERE id=?",BigDecimal.class,f.walletId)).isEqualByComparingTo("20.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bet_placements WHERE user_id=?",Integer.class,f.userId)).isZero();
    }

    @Test void closedMarketAndExpiredCutoffAreRejected(){
        Fixture f=fixture(new BigDecimal("20.00"));
        jdbc.update("UPDATE betting_markets SET status='CLOSED' WHERE id=?",f.marketId);
        assertThatThrownBy(()->place(f.userId,f.request("closed-"+UUID.randomUUID()))).hasMessageContaining("closed or suspended");
        jdbc.update("UPDATE betting_markets SET status='OPEN',betting_cutoff_at_utc=UTC_TIMESTAMP(6)-INTERVAL 1 SECOND WHERE id=?",f.marketId);
        assertThatThrownBy(()->place(f.userId,f.request("cutoff-"+UUID.randomUUID()))).hasMessageContaining("cutoff");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bet_placements WHERE user_id=?",Integer.class,f.userId)).isZero();
    }

    @Test void potentialReturnRiskLimitIsAppliedBeforeReservation(){
        Fixture f=fixture(new BigDecimal("20.00"));
        jdbc.update("UPDATE betting_risk_controls SET maximum_event_liability=5.00 WHERE id=1");
        assertThatThrownBy(()->place(f.userId,f.request("risk-"+UUID.randomUUID()))).hasMessageContaining("risk exposure");
        assertThat(jdbc.queryForObject("SELECT available_balance FROM wallets WHERE id=?",BigDecimal.class,f.walletId)).isEqualByComparingTo("20.00");
        jdbc.update("UPDATE betting_risk_controls SET maximum_event_liability=1000000.00 WHERE id=1");
    }

    @Test void concurrentDifferentEventsCannotCrossOperatorLiabilityLimit(){
        Fixture a=fixture(new BigDecimal("20.00")),b=fixture(new BigDecimal("20.00"));
        BigDecimal baseline=jdbc.queryForObject("SELECT COALESCE(SUM(potential_payout),0) FROM bet_placements WHERE status IN ('ACCEPTED','PENDING_SETTLEMENT')",BigDecimal.class);
        jdbc.update("UPDATE betting_risk_controls SET maximum_operator_liability=? WHERE id=1",baseline.add(new BigDecimal("25.00")));
        var start=new CountDownLatch(1); ExecutorService pool=Executors.newFixedThreadPool(2);
        try {
            Future<BetAcceptedView> first=pool.submit(()->{start.await();return place(a.userId,a.request("operator-a-"+UUID.randomUUID()));});
            Future<BetAcceptedView> second=pool.submit(()->{start.await();return place(b.userId,b.request("operator-b-"+UUID.randomUUID()));}); start.countDown();
            int accepted=0; try{first.get();accepted++;}catch(Exception ignored){} try{second.get();accepted++;}catch(Exception ignored){}
            assertThat(accepted).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COALESCE(SUM(potential_payout),0) FROM bet_placements WHERE status IN ('ACCEPTED','PENDING_SETTLEMENT')",BigDecimal.class)).isLessThanOrEqualTo(baseline.add(new BigDecimal("25.00")));
        } catch(Exception e){throw new AssertionError(e);} finally {pool.shutdownNow();jdbc.update("UPDATE betting_risk_controls SET maximum_operator_liability=5000000.0000 WHERE id=1");}
    }

    @Test void selfExcludedPlayerCannotBypassEligibilityAndPlaceBet(){
        Fixture f=fixture(new BigDecimal("20.00"));
        jdbc.update("UPDATE customer_profiles SET player_status='SELF_EXCLUDED' WHERE user_id=?",f.userId);
        jdbc.update("INSERT INTO self_exclusions(user_id,status,starts_at_utc,requested_at_utc) VALUES(?,'ACTIVE',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",f.userId);
        assertThatThrownBy(()->place(f.userId,f.request("excluded-"+UUID.randomUUID())))
                .hasMessageContaining("restrictions prevent betting");
        assertThat(jdbc.queryForObject("SELECT available_balance FROM wallets WHERE id=?",BigDecimal.class,f.walletId)).isEqualByComparingTo("20.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bet_placements WHERE user_id=?",Integer.class,f.userId)).isZero();
    }

    @Test void concurrentBetsCannotExceedPlayerStakeLimit(){
        Fixture f=fixture(new BigDecimal("30.00"));
        jdbc.update("INSERT INTO responsible_gambling_limits(user_id,limit_type,period_type,amount,currency_code,effective_at_utc) VALUES(?,'STAKE','DAILY',15.00,'ETB',UTC_TIMESTAMP(6))",f.userId);
        SubmitBetRequest a=f.request("limit-a-"+UUID.randomUUID()),b=f.request("limit-b-"+UUID.randomUUID());
        var start=new CountDownLatch(1); ExecutorService pool=Executors.newFixedThreadPool(2);
        try {
            Future<BetAcceptedView> first=pool.submit(()->{start.await();return place(f.userId,a);});
            Future<BetAcceptedView> second=pool.submit(()->{start.await();return place(f.userId,b);}); start.countDown();
            int accepted=0; try{first.get();accepted++;}catch(Exception ignored){} try{second.get();accepted++;}catch(Exception ignored){}
            assertThat(accepted).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COALESCE(SUM(stake),0) FROM bet_placements WHERE user_id=?",BigDecimal.class,f.userId)).isLessThanOrEqualTo(new BigDecimal("15.00"));
        } catch(Exception e){throw new AssertionError(e);} finally {pool.shutdownNow();}
    }

    private static BetAcceptedView place(long user,SubmitBetRequest request){return tx.execute(status->slips.submit(user,request));}
    private Fixture fixture(BigDecimal balance){
        jdbc.update("UPDATE betting_risk_controls SET maximum_player_liability=200000.00,maximum_event_liability=1000000.00,maximum_market_liability=500000.0000,maximum_operator_liability=5000000.0000,enabled=TRUE WHERE id=1");
        String suffix=UUID.randomUUID().toString().replace("-","");
        jdbc.update("INSERT INTO users(username,password_hash,status,created_at_utc,updated_at_utc) VALUES(?,'test-hash','ACTIVE',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))","engine-"+suffix);
        long user=jdbc.queryForObject("SELECT id FROM users WHERE username=?",Long.class,"engine-"+suffix);
        jdbc.update("INSERT INTO customer_profiles(user_id,country_code,preferred_language,time_zone,currency_code,created_at_utc,updated_at_utc,player_status) VALUES(?,'ET','en','Africa/Addis_Ababa','ETB',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6),'ACTIVE')",user);
        jdbc.update("INSERT INTO wallets(user_id,currency_code,available_balance,reserved_balance,status,created_at_utc,updated_at_utc) VALUES(?,'ETB',?,0,'ACTIVE',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",user,balance);
        long wallet=jdbc.queryForObject("SELECT id FROM wallets WHERE user_id=? AND currency_code='ETB'",Long.class,user);
        long competition=jdbc.queryForObject("SELECT id FROM competitions WHERE competition_key='et-premier-league-2026-27'",Long.class);
        long home=jdbc.queryForObject("SELECT id FROM participants WHERE participant_key='et-addis-fc'",Long.class),away=jdbc.queryForObject("SELECT id FROM participants WHERE participant_key='et-awash-united'",Long.class);
        jdbc.update("INSERT INTO sports_events(competition_id,home_participant_id,away_participant_id,event_key,scheduled_at_utc,status,created_at_utc,updated_at_utc) VALUES(?,?,?, ?,UTC_TIMESTAMP(6)+INTERVAL 2 DAY,'SCHEDULED',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",competition,home,away,"engine:"+suffix);
        long event=jdbc.queryForObject("SELECT id FROM sports_events WHERE event_key=?",Long.class,"engine:"+suffix);
        jdbc.update("INSERT INTO betting_markets(event_id,market_key,market_type,status,match_period,scoring_scope,created_at_utc,updated_at_utc) VALUES(?,'ft-result','FULL_TIME_RESULT','CLOSED','FULL_TIME','REGULATION_TIME',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",event);
        long market=jdbc.queryForObject("SELECT id FROM betting_markets WHERE event_id=? AND market_key='ft-result'",Long.class,event);
        jdbc.update("INSERT INTO market_settlement_rules(market_id,rule_version,scoring_scope,match_period,cancellation_rule,settlement_conditions,created_at_utc) VALUES(?,1,'REGULATION_TIME','FULL_TIME','VOID_IF_CANCELLED',JSON_OBJECT('algorithm','FOOTBALL_1X2'),UTC_TIMESTAMP(6))",market);
        jdbc.update("UPDATE betting_markets SET current_rule_version=1 WHERE id=?",market);
        jdbc.update("INSERT INTO market_outcomes(market_id,outcome_key,label,status) VALUES(?,'HOME','Home win','ACTIVE')",market);
        long outcome=jdbc.queryForObject("SELECT id FROM market_outcomes WHERE market_id=? AND outcome_key='HOME'",Long.class,market);
        jdbc.update("UPDATE betting_markets SET status='OPEN' WHERE id=?",market);
        jdbc.update("INSERT INTO odds_current(outcome_id,decimal_odds,source_version,updated_at_utc,expires_at_utc) VALUES(?,2.00000,1,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)+INTERVAL 1 HOUR)",outcome);
        tx.execute(status->slips.add(user,outcome));
        return new Fixture(user,wallet,outcome,market,event);
    }
    private record Fixture(long userId,long walletId,long outcomeId,long marketId,long eventId){SubmitBetRequest request(String key){return new SubmitBetRequest(new BigDecimal("10.00"),false,List.of(new AcceptedOddsVersion(outcomeId,1)),key);}}
}
