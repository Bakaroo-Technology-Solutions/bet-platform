package com.sunsetbet.modules.sports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sunsetbet.modules.sports.SportsCatalogDtos.EventTransitionRequest;
import com.sunsetbet.modules.sports.SportsCatalogDtos.ScheduleChangeRequest;
import java.sql.Timestamp;
import java.time.Instant;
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
class SportsCatalogIT {
    @Container
    static final MySQLContainer<?> MYSQL=new MySQLContainer<>("mysql:8.4").withDatabaseName("sports_test").withUsername("sports_test").withPassword("test-only-password");
    private static JdbcTemplate jdbc;
    private static SportsCatalogService service;
    private static long actorId;

    @BeforeAll
    static void initialize() {
        Flyway.configure().dataSource(MYSQL.getJdbcUrl(),MYSQL.getUsername(),MYSQL.getPassword()).locations("classpath:db/migration").load().migrate();
        jdbc=new JdbcTemplate(new DriverManagerDataSource(MYSQL.getJdbcUrl(),MYSQL.getUsername(),MYSQL.getPassword()));
        String uname="sports-admin-"+UUID.randomUUID();
        jdbc.update("INSERT INTO users(username,password_hash,status,created_at_utc,updated_at_utc) VALUES(?,'test','ACTIVE',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",uname);
        actorId=jdbc.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
        service=new SportsCatalogService(jdbc);
    }

    @Test
    void seededFootballCatalogHasSyntheticFixtureAndLifecycleIsEnforced() {
        long eventId=jdbc.queryForObject("SELECT id FROM sports_events WHERE event_key='synthetic:football:et-premier:fixture-1'",Long.class);
        long version=jdbc.queryForObject("SELECT version FROM sports_events WHERE id=?",Long.class,eventId);
        Instant scheduled=jdbc.queryForObject("SELECT scheduled_at_utc FROM sports_events WHERE id=?",Timestamp.class,eventId).toInstant();
        service.reschedule(eventId,actorId,new ScheduleChangeRequest(version,scheduled.plusSeconds(86_400),"LEAGUE_SCHEDULE_UPDATE"));
        version++;
        service.transition(eventId,actorId,new EventTransitionRequest(version,"LIVE","MATCH_STARTED",null,null));
        version++;
        long staleVersion=version;
        assertThatThrownBy(()->service.transition(eventId,actorId,new EventTransitionRequest(staleVersion,"POSTPONED","INVALID_TRANSITION",null,null)))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        service.transition(eventId,actorId,new EventTransitionRequest(version,"SUSPENDED","WEATHER_STOPPAGE",null,null));
        version++;
        service.transition(eventId,actorId,new EventTransitionRequest(version,"FINISHED","MATCH_COMPLETE",new java.math.BigDecimal("2"),new java.math.BigDecimal("1")));
        assertThat(jdbc.queryForObject("SELECT status FROM sports_events WHERE id=?",String.class,eventId)).isEqualTo("FINISHED");
        assertThat(jdbc.queryForObject("SELECT home_score FROM sports_event_results WHERE event_id=?",java.math.BigDecimal.class,eventId)).isEqualByComparingTo("2");
        assertThatThrownBy(()->jdbc.update("UPDATE sports_events SET status='SCHEDULED' WHERE id=?",eventId)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(()->jdbc.update("UPDATE sports_event_results SET home_score=0 WHERE event_id=?",eventId)).isInstanceOf(DataAccessException.class);
    }
}
