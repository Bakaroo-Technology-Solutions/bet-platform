package com.sunsetbet.modules.odds;

import static com.sunsetbet.modules.markets.FootballMarketRules.*;
import static org.assertj.core.api.Assertions.assertThat;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sunsetbet.modules.markets.FootballMarketService;
import com.sunsetbet.modules.markets.MarketDtos.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.support.ExecutorSubscribableChannel;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers(disabledWithoutDocker=true)
class OddsConcurrencyIT {
    @Container static final MySQLContainer<?> MYSQL=new MySQLContainer<>("mysql:8.4").withDatabaseName("odds_test").withUsername("odds_test").withPassword("test-only-password");
    static JdbcTemplate jdbc; static OddsManagementService odds; static TransactionTemplate tx; static long actor; static long event;
    @BeforeAll static void init(){
        Flyway.configure().dataSource(MYSQL.getJdbcUrl(),MYSQL.getUsername(),MYSQL.getPassword()).locations("classpath:db/migration").load().migrate();
        var ds=new DriverManagerDataSource(MYSQL.getJdbcUrl(),MYSQL.getUsername(),MYSQL.getPassword()); jdbc=new JdbcTemplate(ds); tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        jdbc.update("INSERT INTO users(username,password_hash,status,created_at_utc,updated_at_utc) VALUES(?,'test','ACTIVE',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))","odds-admin-"+UUID.randomUUID()); actor=jdbc.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
        event=jdbc.queryForObject("SELECT id FROM sports_events WHERE event_key='synthetic:football:et-premier:fixture-1'",Long.class);
        odds=new OddsManagementService(jdbc,new SimpMessagingTemplate(new ExecutorSubscribableChannel()));
    }

    @Test void concurrentManualAdjustmentsWithSameExpectedVersionOnlyCommitOne(){
        var market=new FootballMarketService(jdbc,new ObjectMapper()).create(new MarketCreateRequest(event,"odds-race-"+UUID.randomUUID(),Type.FULL_TIME_RESULT,null,Period.FULL_TIME,ScoringScope.REGULATION_TIME,CancellationRule.VOID_IF_CANCELLED,List.of("HOME","DRAW","AWAY")),actor);
        var outcome=market.outcomes().getFirst();
        new FootballMarketService(jdbc,new ObjectMapper()).transition(market.id(),actor,new TransitionRequest(market.version(),Status.OPEN,"TEST_OPEN"),false);
        var gate=new CountDownLatch(1); var pool=Executors.newFixedThreadPool(2);
        try{
            Callable<Boolean> adjust=()->{gate.await();try{tx.executeWithoutResult(s->odds.manualAdjustment(outcome.id(),new OddsDtos.ManualOddsRequest(new BigDecimal("2.05"),0L,"test concurrent adjustment",UUID.randomUUID()),actor));return true;}catch(ResponseStatusException conflict){return false;}};
            var a=pool.submit(adjust);var b=pool.submit(adjust);gate.countDown();
            assertThat(List.of(a.get(10,TimeUnit.SECONDS),b.get(10,TimeUnit.SECONDS))).containsExactlyInAnyOrder(true,false);
            assertThat(jdbc.queryForObject("SELECT source_version FROM odds_current WHERE outcome_id=?",Long.class,outcome.id())).isEqualTo(1L);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM odds_history WHERE outcome_id=?",Integer.class,outcome.id())).isEqualTo(1);
        }catch(Exception e){throw new AssertionError(e);}finally{pool.shutdownNow();}
    }

    @Test void providerMessagesAreIdempotentAndRejectOutOfOrderTimestamps(){
        var market=new FootballMarketService(jdbc,new ObjectMapper()).create(new MarketCreateRequest(event,"odds-provider-"+UUID.randomUUID(),Type.FULL_TIME_RESULT,null,Period.FULL_TIME,ScoringScope.REGULATION_TIME,CancellationRule.VOID_IF_CANCELLED,List.of("HOME","DRAW","AWAY")),actor);
        new FootballMarketService(jdbc,new ObjectMapper()).transition(market.id(),actor,new TransitionRequest(market.version(),Status.OPEN,"TEST_OPEN"),false);
        var prices=java.util.Map.of("HOME",new BigDecimal("1.90"),"DRAW",new BigDecimal("3.50"),"AWAY",new BigDecimal("4.10"));
        Instant timestamp=Instant.now().minusSeconds(2);var message=new OddsDtos.ProviderMarketOddsRequest(market.id(),"mock-provider","message-"+UUID.randomUUID(),timestamp,prices);
        tx.executeWithoutResult(s->odds.updateProviderMarket(message)); tx.executeWithoutResult(s->odds.updateProviderMarket(message));
        long first=jdbc.queryForObject("SELECT MAX(source_version) FROM odds_current c JOIN market_outcomes o ON o.id=c.outcome_id WHERE o.market_id=?",Long.class,market.id());
        assertThat(first).isEqualTo(1L);
        var older=new OddsDtos.ProviderMarketOddsRequest(market.id(),"mock-provider","new-message-"+UUID.randomUUID(),timestamp.minusSeconds(1),prices);
        org.assertj.core.api.Assertions.assertThatThrownBy(()->tx.executeWithoutResult(s->odds.updateProviderMarket(older))).isInstanceOf(ResponseStatusException.class);
    }
}
