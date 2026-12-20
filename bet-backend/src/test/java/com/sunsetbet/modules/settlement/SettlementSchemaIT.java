package com.sunsetbet.modules.settlement;

import static org.assertj.core.api.Assertions.assertThat;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers(disabledWithoutDocker=true)
class SettlementSchemaIT {
    @Container static final MySQLContainer<?> MYSQL=new MySQLContainer<>("mysql:8.4").withDatabaseName("settlement_test").withUsername("settlement_test").withPassword("test-only-password");
    static JdbcTemplate jdbc;
    @BeforeAll static void migrate(){
        String url=MYSQL.getJdbcUrl(); DataSource ds=new DriverManagerDataSource(url+(url.contains("?")?"&":"?")+"connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true",MYSQL.getUsername(),MYSQL.getPassword());
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate(); jdbc=new JdbcTemplate(ds);
    }
    @Test void migrationsCreateDurableAppendOnlySettlementAndCorrectionStructures(){
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name IN ('settlement_jobs','bet_settlement_revisions','settlement_review_requests','sports_event_result_corrections')",Integer.class)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.triggers WHERE trigger_schema=DATABASE() AND trigger_name IN ('trg_settlement_revisions_no_update','trg_settlement_revisions_no_delete','trg_result_corrections_no_update','trg_result_corrections_no_delete')",Integer.class)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE() AND ((table_name='settlement_jobs' AND index_name='event_id' AND non_unique=0) OR (table_name='bet_settlement_revisions' AND index_name='placement_id' AND non_unique=0))",Integer.class)).isEqualTo(2);
    }
}
