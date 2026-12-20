package com.sunsetbet.modules.notifications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sunsetbet.platform.security.PiiProtection;
import java.util.*;
import java.util.concurrent.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers(disabledWithoutDocker=true)
class NotificationFrameworkTest {
    @Container static final MySQLContainer<?> MYSQL=new MySQLContainer<>("mysql:8.4").withDatabaseName("notifications_test").withUsername("notifications_test").withPassword("test-only-password");
    static JdbcTemplate jdbc;static TransactionTemplate tx;static NotificationService service;static NotificationDeliveryStore delivery;
    @BeforeAll static void start(){String url=MYSQL.getJdbcUrl();var ds=new DriverManagerDataSource(url+(url.contains("?")?"&":"?")+"connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true",MYSQL.getUsername(),MYSQL.getPassword());Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();jdbc=new JdbcTemplate(ds);tx=new TransactionTemplate(new DataSourceTransactionManager(ds));String key=Base64.getEncoder().encodeToString(new byte[32]);service=new NotificationService(jdbc,new PiiProtection(key,key));delivery=new NotificationDeliveryStore(jdbc,5);}

    @Test void essentialOutboxIsIdempotentAndMarketingRequiresExplicitConsent(){long user=user();var first=service.essential(user,NotificationEvent.BET_ACCEPTED,"BET_PLACEMENT","bet-1","bet-accepted:1");var retry=service.essential(user,NotificationEvent.BET_ACCEPTED,"BET_PLACEMENT","bet-1","bet-accepted:1");assertThat(first).hasSize(1);assertThat(retry).containsExactlyElementsOf(first);assertThat(service.marketing(user,"promo.weekend","PROMOTION","campaign-1","marketing-1")).isEmpty();service.updatePreferences(user,List.of(new NotificationService.PreferenceInput("EMAIL","MARKETING",true)));assertThat(service.marketing(user,"promo.weekend","PROMOTION","campaign-1","marketing-1")).hasSize(1);jdbc.update("INSERT INTO self_exclusions(user_id,status,starts_at_utc,requested_at_utc) VALUES(?,'ACTIVE',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",user);assertThat(service.marketing(user,"promo.weekend","PROMOTION","campaign-2","marketing-2")).isEmpty();assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification_outbox WHERE deduplication_key='marketing-1:EMAIL' AND category='MARKETING'",Integer.class)).isEqualTo(1);}

    @Test void outboxCommitsWithBusinessTransactionAndInboxDeliveryIsRestartSafe(){long user=user();assertThatThrownBy(()->tx.execute(s->{service.essential(user,NotificationEvent.PASSWORD_CHANGED,"SECURITY","password","rollback-test");throw new IllegalStateException("rollback test");})).isInstanceOf(IllegalStateException.class);assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification_outbox WHERE deduplication_key='rollback-test:IN_APP'",Integer.class)).isZero();var ids=service.essential(user,NotificationEvent.PASSWORD_CHANGED,"SECURITY","password","commit-test");var claimed=tx.execute(s->delivery.claimDue());var row=claimed.stream().filter(r->((Number)r.get("id")).longValue()==ids.getFirst()).findFirst().orElseThrow();var source=new ResourceBundleMessageSource();source.setBasename("messages");source.setDefaultEncoding("UTF-8");var template=new LocalizedNotificationTemplates(source,jdbc).resolve(NotificationEvent.PASSWORD_CHANGED.templateKey(),Locale.ENGLISH);tx.executeWithoutResult(s->delivery.inbox(ids.getFirst(),user,NotificationEvent.PASSWORD_CHANGED.templateKey(),template));assertThat(jdbc.queryForObject("SELECT status FROM notification_outbox WHERE id=?",String.class,ids.getFirst())).isEqualTo("SENT");assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM player_notifications WHERE outbox_id=?",Integer.class,ids.getFirst())).isEqualTo(1);}

    @Test void concurrentRetriesCreateOneChannelRow() throws Exception {long user=user();String key="concurrent:"+UUID.randomUUID();var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);try{Future<List<Long>> a=pool.submit(()->{start.await();return tx.execute(s->service.essential(user,NotificationEvent.BET_SETTLED,"BET_PLACEMENT","bet-2",key));});Future<List<Long>> b=pool.submit(()->{start.await();return tx.execute(s->service.essential(user,NotificationEvent.BET_SETTLED,"BET_PLACEMENT","bet-2",key));});start.countDown();assertThat(a.get()).containsExactlyElementsOf(b.get());assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification_outbox WHERE deduplication_key=?",Integer.class,key+":IN_APP")).isEqualTo(1);}finally{pool.shutdownNow();}}

    private static long user(){String username="notification-test-"+UUID.randomUUID();jdbc.update("INSERT INTO users(username,password_hash,status,created_at_utc,updated_at_utc) VALUES(?, 'test-hash','ACTIVE',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",username);return jdbc.queryForObject("SELECT id FROM users WHERE username=?",Long.class,username);}
}
