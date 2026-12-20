package com.sunsetbet.modules.sportsdata;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sunsetbet.modules.sportsdata.SportsDataContracts.FeedMessage;
import com.sunsetbet.modules.sportsdata.SportsDataContracts.FeedType;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SportsDataIngestionService {
    private static final int FAILURE_THRESHOLD = 5;
    private static final Duration CIRCUIT_COOLDOWN = Duration.ofMinutes(1);
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final MarketSafetyPort marketSafety;
    private final Map<FeedType, FeedMessageHandler> handlers;

    public SportsDataIngestionService(JdbcTemplate jdbc, ObjectMapper mapper, MarketSafetyPort marketSafety,
                                      List<FeedMessageHandler> handlers) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.marketSafety = marketSafety;
        this.handlers = handlers.stream().collect(java.util.stream.Collectors.toUnmodifiableMap(FeedMessageHandler::feedType, h -> h));
    }

    @Transactional
    public IngestResult ingest(FeedMessage message, Instant receivedAt) {
        validate(message, receivedAt);
        Long eventId = resolveEvent(message.providerKey(), message.externalEntityId());
        String hash = sha256(message.rawPayload());
        try {
            jdbc.update("INSERT INTO sports_data_inbox(provider_key,feed_type,message_id,external_entity_id,event_id,provider_timestamp_utc,received_at_utc,source_sequence,payload_sha256,raw_payload,processing_status) VALUES(?,?,?,?,?,?,?,?,?,CAST(? AS JSON),'RECEIVED')",
                    message.providerKey(), message.feedType().name(), message.messageId(), message.externalEntityId(), eventId,
                    Timestamp.from(message.providerTimestamp()), Timestamp.from(receivedAt), message.sourceSequence(), hash, message.rawPayload());
        } catch (DuplicateKeyException duplicate) {
            return new IngestResult("DUPLICATE", eventId);
        }

        if (isOutOfOrder(message)) {
            mark(message, "OUT_OF_ORDER", "OLDER_PROVIDER_UPDATE", receivedAt);
            unreliable(message, eventId, "OUT_OF_ORDER");
            return new IngestResult("OUT_OF_ORDER", eventId);
        }

        try {
            FeedMessageHandler handler = handlers.get(message.feedType());
            if (handler != null) handler.handle(message, eventId);
            jdbc.update("UPDATE sports_data_inbox SET processing_status='PROCESSED',processed_at_utc=? WHERE provider_key=? AND message_id=?",
                    Timestamp.from(receivedAt), message.providerKey(), message.messageId());
            updateFreshness(message, receivedAt);
            jdbc.update("INSERT INTO sports_data_provider_health(provider_key,circuit_state,consecutive_failures,last_success_at_utc,updated_at_utc) VALUES(?,'CLOSED',0,?,?) ON DUPLICATE KEY UPDATE circuit_state='CLOSED',consecutive_failures=0,opened_until_utc=NULL,next_poll_at_utc=NULL,last_success_at_utc=VALUES(last_success_at_utc),updated_at_utc=VALUES(updated_at_utc)",
                    message.providerKey(), Timestamp.from(receivedAt), Timestamp.from(receivedAt));
            return new IngestResult("PROCESSED", eventId);
        } catch (RuntimeException failure) {
            retryOrOpenCircuit(message, eventId, receivedAt, failure);
            return new IngestResult("RETRY_PENDING", eventId);
        }
    }

    @Transactional
    public int refreshStaleFeeds(Instant now) {
        List<FeedRow> stale = jdbc.query("SELECT provider_key,feed_type,stale_after_seconds,last_received_at_utc,freshness_status FROM sports_data_feed_health WHERE last_received_at_utc IS NOT NULL AND last_received_at_utc < DATE_SUB(?,INTERVAL stale_after_seconds SECOND) AND freshness_status IN ('FRESH','UNRELIABLE')",
                (rs,n)->new FeedRow(rs.getString(1),rs.getString(2),rs.getInt(3),rs.getTimestamp(4).toInstant(),rs.getString(5)), Timestamp.from(now));
        for (FeedRow feed : stale) {
            if (!"STALE".equals(feed.status())) {
                jdbc.update("UPDATE sports_data_feed_health SET freshness_status='STALE',updated_at_utc=? WHERE provider_key=? AND feed_type=?",
                        Timestamp.from(now), feed.provider(), feed.type());
                if (requiresMarketSafety(feed.type())) suspendAffectedEvents(feed, "FEED_STALE");
            }
        }
        return stale.size();
    }

    @Transactional
    public int retryDue(Instant now) {
        List<RetryRow> due = jdbc.query("SELECT provider_key,feed_type,message_id,external_entity_id,provider_timestamp_utc,source_sequence,raw_payload,retry_count FROM sports_data_inbox WHERE processing_status='RETRY_PENDING' AND retry_at_utc<=? ORDER BY retry_at_utc LIMIT 100",
                (rs,n)->new RetryRow(rs.getString(1),FeedType.valueOf(rs.getString(2)),rs.getString(3),rs.getString(4),rs.getTimestamp(5).toInstant(),(Long)rs.getObject(6),rs.getString(7),rs.getInt(8)), Timestamp.from(now));
        for (RetryRow row : due) {
            Long eventId = resolveEvent(row.provider(), row.externalId());
            FeedMessage msg = new FeedMessage(row.provider(),row.type(),row.messageId(),row.externalId(),row.providerAt(),row.sequence(),row.payload());
            if(isOutOfOrder(msg)) {
                mark(msg,"OUT_OF_ORDER","OLDER_PROVIDER_UPDATE",now);
                unreliable(msg,eventId,"OUT_OF_ORDER");
                continue;
            }
            try {
                FeedMessageHandler handler=handlers.get(row.type());
                if (handler!=null) handler.handle(msg,eventId);
                jdbc.update("UPDATE sports_data_inbox SET processing_status='PROCESSED',processed_at_utc=?,failure_code=NULL,retry_at_utc=NULL WHERE provider_key=? AND message_id=?",Timestamp.from(now),row.provider(),row.messageId());
                updateFreshness(msg,now);
            } catch (RuntimeException ex) {
                retryOrOpenCircuit(msg,eventId,now,ex);
            }
        }
        return due.size();
    }

    public void recordPollSuccess(String providerKey,Instant at) {
        jdbc.update("INSERT INTO sports_data_provider_health(provider_key,circuit_state,consecutive_failures,last_success_at_utc,updated_at_utc) VALUES(?,'CLOSED',0,?,?) ON DUPLICATE KEY UPDATE circuit_state='CLOSED',consecutive_failures=0,opened_until_utc=NULL,next_poll_at_utc=NULL,last_success_at_utc=VALUES(last_success_at_utc),updated_at_utc=VALUES(updated_at_utc)",providerKey,Timestamp.from(at),Timestamp.from(at));
    }

    public boolean mayPoll(String providerKey, Instant now) {
        List<HealthPollState> state=jdbc.query("SELECT circuit_state,opened_until_utc,next_poll_at_utc FROM sports_data_provider_health WHERE provider_key=?",(rs,n)->new HealthPollState(rs.getString(1),rs.getTimestamp(2)==null?null:rs.getTimestamp(2).toInstant(),rs.getTimestamp(3)==null?null:rs.getTimestamp(3).toInstant()),providerKey);
        if (state.isEmpty()) return true;
        HealthPollState current=state.getFirst();
        if(current.nextPoll()!=null&&now.isBefore(current.nextPoll()))return false;
        if ("OPEN".equals(current.circuit()) && current.openedUntil()!=null && !now.isBefore(current.openedUntil())) {
            jdbc.update("UPDATE sports_data_provider_health SET circuit_state='HALF_OPEN',updated_at_utc=? WHERE provider_key=? AND circuit_state='OPEN'",Timestamp.from(now),providerKey);
            return true;
        }
        return !"OPEN".equals(current.circuit());
    }

    private void retryOrOpenCircuit(FeedMessage message, Long eventId, Instant now, RuntimeException error) {
        int count=jdbc.queryForObject("SELECT retry_count FROM sports_data_inbox WHERE provider_key=? AND message_id=?",Integer.class,message.providerKey(),message.messageId());
        int next=count+1;
        long delaySeconds=Math.min(3600L, (long)Math.pow(2,Math.min(next,10)));
        jdbc.update("UPDATE sports_data_inbox SET processing_status=?,failure_code=?,retry_count=?,retry_at_utc=? WHERE provider_key=? AND message_id=?",
                next>=8?"FAILED":"RETRY_PENDING", safeCode(error),next,next>=8?null:Timestamp.from(now.plusSeconds(delaySeconds)),message.providerKey(),message.messageId());
        jdbc.update("INSERT INTO sports_data_provider_health(provider_key,circuit_state,consecutive_failures,last_failure_at_utc,last_failure_code,updated_at_utc) VALUES(?,'CLOSED',1,?,?,?) ON DUPLICATE KEY UPDATE consecutive_failures=consecutive_failures+1,last_failure_at_utc=VALUES(last_failure_at_utc),last_failure_code=VALUES(last_failure_code),circuit_state=IF(consecutive_failures+1>=?,'OPEN',circuit_state),opened_until_utc=IF(consecutive_failures+1>=?,VALUES(updated_at_utc)+INTERVAL 60 SECOND,opened_until_utc),updated_at_utc=VALUES(updated_at_utc)",
                message.providerKey(),Timestamp.from(now),safeCode(error),Timestamp.from(now),FAILURE_THRESHOLD,FAILURE_THRESHOLD);
        jdbc.update("INSERT INTO sports_data_feed_health(provider_key,feed_type,freshness_status,stale_after_seconds,updated_at_utc) VALUES(?,?,'UNRELIABLE',120,?) ON DUPLICATE KEY UPDATE freshness_status='UNRELIABLE',updated_at_utc=VALUES(updated_at_utc)",message.providerKey(),message.feedType().name(),Timestamp.from(now));
        if (eventId!=null && requiresMarketSafety(message.feedType().name())) marketSafety.suspendOpenMarkets(eventId,message.providerKey(),message.feedType().name(),"FEED_UNRELIABLE");
    }

    private boolean isOutOfOrder(FeedMessage m) {
        List<PreviousUpdate> prior=jdbc.query("SELECT MAX(provider_timestamp_utc),MAX(source_sequence) FROM sports_data_inbox WHERE provider_key=? AND feed_type=? AND external_entity_id=? AND processing_status='PROCESSED'",(rs,n)->new PreviousUpdate(rs.getTimestamp(1)==null?null:rs.getTimestamp(1).toInstant(),(Long)rs.getObject(2)),m.providerKey(),m.feedType().name(),m.externalEntityId());
        PreviousUpdate previous=prior.getFirst();
        return previous.timestamp()!=null && (m.providerTimestamp().isBefore(previous.timestamp()) || (m.sourceSequence()!=null&&previous.sequence()!=null&&m.sourceSequence()<previous.sequence()));
    }
    private Long resolveEvent(String provider,String external) {
        return jdbc.query("SELECT event_id FROM event_external_identifiers WHERE provider_key=? AND external_id=?",(rs,n)->rs.getLong(1),provider,external).stream().findFirst().orElse(null);
    }
    private void updateFreshness(FeedMessage m,Instant received) {
        Integer threshold=jdbc.query("SELECT stale_after_seconds FROM sports_data_provider_configs WHERE provider_key=? AND feed_type=?",(rs,n)->rs.getInt(1),m.providerKey(),m.feedType().name()).stream().findFirst().orElse(120);
        Integer global=jdbc.query("SELECT CAST(setting_value AS UNSIGNED) FROM system_settings WHERE setting_key='runtime.sports-feed-freshness-seconds'",(rs,n)->rs.getInt(1)).stream().findFirst().orElse(threshold);
        threshold=Math.min(threshold,global);
        jdbc.update("INSERT INTO sports_data_feed_health(provider_key,feed_type,last_provider_timestamp_utc,last_received_at_utc,freshness_status,stale_after_seconds,updated_at_utc) VALUES(?,?,?,?, 'FRESH',?,?) ON DUPLICATE KEY UPDATE last_provider_timestamp_utc=VALUES(last_provider_timestamp_utc),last_received_at_utc=VALUES(last_received_at_utc),freshness_status='FRESH',stale_after_seconds=VALUES(stale_after_seconds),updated_at_utc=VALUES(updated_at_utc)",m.providerKey(),m.feedType().name(),Timestamp.from(m.providerTimestamp()),Timestamp.from(received),threshold,Timestamp.from(received));
    }
    private void unreliable(FeedMessage m,Long eventId,String reason) { jdbc.update("UPDATE sports_data_feed_health SET freshness_status='UNRELIABLE',updated_at_utc=UTC_TIMESTAMP(6) WHERE provider_key=? AND feed_type=?",m.providerKey(),m.feedType().name()); if(eventId!=null&&requiresMarketSafety(m.feedType().name())) marketSafety.suspendOpenMarkets(eventId,m.providerKey(),m.feedType().name(),reason); }
    private void suspendAffectedEvents(FeedRow row,String reason) { jdbc.query("SELECT DISTINCT event_id FROM sports_data_inbox WHERE provider_key=? AND feed_type=? AND event_id IS NOT NULL AND processing_status='PROCESSED'",(rs,n)->rs.getLong(1),row.provider(),row.type()).forEach(id->marketSafety.suspendOpenMarkets(id,row.provider(),row.type(),reason)); }
    private static boolean requiresMarketSafety(String feed){return FeedType.ODDS.name().equals(feed)||FeedType.LIVE_SCORES.name().equals(feed)||FeedType.UPCOMING_FIXTURES.name().equals(feed)||FeedType.FINAL_RESULTS.name().equals(feed)||FeedType.RESULT_CORRECTIONS.name().equals(feed);}
    private void mark(FeedMessage m,String status,String code,Instant at){jdbc.update("UPDATE sports_data_inbox SET processing_status=?,failure_code=?,processed_at_utc=? WHERE provider_key=? AND message_id=?",status,code,Timestamp.from(at),m.providerKey(),m.messageId());}
    private void validate(FeedMessage m,Instant now) {
        if(m==null||m.providerKey()==null||!m.providerKey().matches("[A-Za-z0-9._-]{1,80}")||m.feedType()==null||m.messageId()==null||m.messageId().isBlank()||m.messageId().length()>180||m.externalEntityId()==null||m.externalEntityId().isBlank()||m.externalEntityId().length()>180||m.providerTimestamp()==null||m.sourceSequence()!=null&&m.sourceSequence()<0||m.rawPayload()==null||m.rawPayload().length()>1_000_000) throw new IllegalArgumentException("Invalid sports feed message");
        long maxSkew=jdbc.query("SELECT max_future_skew_seconds FROM sports_data_provider_configs WHERE provider_key=? AND feed_type=?",(rs,n)->rs.getLong(1),m.providerKey(),m.feedType().name()).stream().findFirst().orElse(30L);
        if(m.providerTimestamp().isAfter(now.plusSeconds(maxSkew))) throw new IllegalArgumentException("Provider timestamp exceeds allowed future skew");
        try { mapper.readTree(m.rawPayload()); } catch(JsonProcessingException e){throw new IllegalArgumentException("Sports feed payload must be valid JSON",e);}
    }
    private static String sha256(String value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
    private static String safeCode(Throwable e){String s=e.getClass().getSimpleName().toUpperCase().replaceAll("[^A-Z0-9_]","");return s.length()>80?s.substring(0,80):s;}

    public record IngestResult(String status,Long eventId){}
    private record FeedRow(String provider,String type,int staleAfter,Instant received,String status){}
    private record PreviousUpdate(Instant timestamp,Long sequence){}
    private record HealthPollState(String circuit,Instant openedUntil,Instant nextPoll){}
    private record RetryRow(String provider,FeedType type,String messageId,String externalId,Instant providerAt,Long sequence,String payload,int attempts){}
}
