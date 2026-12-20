package com.sunsetbet.modules.sportsdata;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sunsetbet.modules.sportsdata.SportsDataContracts.FeedMessage;
import com.sunsetbet.modules.sportsdata.SportsDataContracts.FeedType;
import com.sunsetbet.modules.markets.SportsDataMarketSafetyService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers(disabledWithoutDocker=true)
class SportsDataIntegrationIT {
    @Container static final MySQLContainer<?> MYSQL=new MySQLContainer<>("mysql:8.4").withDatabaseName("sports_data_test").withUsername("sports_data_test").withPassword("test-only-password");
    private static JdbcTemplate jdbc;

    @BeforeAll static void initialize(){
        Flyway.configure().dataSource(MYSQL.getJdbcUrl(),MYSQL.getUsername(),MYSQL.getPassword()).locations("classpath:db/migration").load().migrate();
        jdbc=new JdbcTemplate(new DriverManagerDataSource(MYSQL.getJdbcUrl(),MYSQL.getUsername(),MYSQL.getPassword()));
    }

    @Test void inboxIsIdempotentAndStaleOddsSuspendOpenMarkets(){
        long eventId=jdbc.queryForObject("SELECT id FROM sports_events WHERE event_key='synthetic:football:et-premier:fixture-1'",Long.class);
        String provider="it-"+UUID.randomUUID().toString().substring(0,8);
        String external="fixture-"+UUID.randomUUID();
        jdbc.update("INSERT INTO event_external_identifiers(event_id,provider_key,external_id,created_at_utc) VALUES(?,?,?,UTC_TIMESTAMP(6))",eventId,provider,external);
        jdbc.update("INSERT INTO sports_data_provider_configs(provider_key,feed_type,enabled,poll_interval_seconds,stale_after_seconds,max_future_skew_seconds,updated_at_utc) VALUES(?, 'ODDS',FALSE,30,1,30,UTC_TIMESTAMP(6))",provider);
        jdbc.update("INSERT INTO betting_markets(event_id,market_key,market_type,status,created_at_utc,updated_at_utc) VALUES(?,'it-market','MATCH_RESULT','OPEN',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",eventId);
        long marketId=jdbc.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
        SportsDataIngestionService service=new SportsDataIngestionService(jdbc,new ObjectMapper(),new SportsDataMarketSafetyService(jdbc),List.of());
        Instant now=Instant.now();
        FeedMessage message=new FeedMessage(provider,FeedType.ODDS,"message-1",external,now,1L,"{\"odds\":\"2.10\"}");
        assertThat(service.ingest(message,now).status()).isEqualTo("PROCESSED");
        assertThat(service.ingest(message,now.plusSeconds(1)).status()).isEqualTo("DUPLICATE");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sports_data_inbox WHERE provider_key=?",Integer.class,provider)).isEqualTo(1);
        service.refreshStaleFeeds(now.plusSeconds(5));
        assertThat(jdbc.queryForObject("SELECT status FROM betting_markets WHERE id=?",String.class,marketId)).isEqualTo("SUSPENDED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sports_data_market_suspensions WHERE market_id=?",Integer.class,marketId)).isEqualTo(1);
    }
}
