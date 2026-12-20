CREATE TABLE sports_data_provider_configs (
  provider_key VARCHAR(80) NOT NULL,
  feed_type VARCHAR(32) NOT NULL,
  enabled BOOLEAN NOT NULL DEFAULT FALSE,
  poll_interval_seconds INT NOT NULL DEFAULT 30,
  stale_after_seconds INT NOT NULL DEFAULT 120,
  max_future_skew_seconds INT NOT NULL DEFAULT 30,
  credential_reference VARCHAR(180),
  version BIGINT NOT NULL DEFAULT 0,
  updated_at_utc DATETIME(6) NOT NULL,
  PRIMARY KEY(provider_key,feed_type),
  CONSTRAINT ck_sports_feed_type CHECK(feed_type IN ('SPORTS_CATALOG','COMPETITIONS','UPCOMING_FIXTURES','LIVE_SCORES','ODDS','MATCH_STATISTICS','FINAL_RESULTS','RESULT_CORRECTIONS')),
  CONSTRAINT ck_sports_feed_thresholds CHECK(poll_interval_seconds>0 AND stale_after_seconds>0 AND max_future_skew_seconds>=0)
) ENGINE=InnoDB;

CREATE TABLE sports_data_inbox (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  provider_key VARCHAR(80) NOT NULL,
  feed_type VARCHAR(32) NOT NULL,
  message_id VARCHAR(180) NOT NULL,
  external_entity_id VARCHAR(180) NOT NULL,
  event_id BIGINT,
  provider_timestamp_utc DATETIME(6) NOT NULL,
  received_at_utc DATETIME(6) NOT NULL,
  source_sequence BIGINT,
  payload_sha256 CHAR(64) NOT NULL,
  raw_payload JSON NOT NULL,
  processing_status VARCHAR(20) NOT NULL,
  failure_code VARCHAR(80),
  retry_count SMALLINT NOT NULL DEFAULT 0,
  retry_at_utc DATETIME(6),
  processed_at_utc DATETIME(6),
  FOREIGN KEY(event_id) REFERENCES sports_events(id) ON DELETE RESTRICT,
  CONSTRAINT ck_sports_inbox_status CHECK(processing_status IN ('RECEIVED','PROCESSED','DUPLICATE','OUT_OF_ORDER','REJECTED','RETRY_PENDING','FAILED')),
  UNIQUE(provider_key,message_id),
  INDEX ix_sports_inbox_retry(processing_status,retry_at_utc),
  INDEX ix_sports_inbox_event_feed(event_id,feed_type,provider_timestamp_utc),
  INDEX ix_sports_inbox_received(received_at_utc)
) ENGINE=InnoDB;

CREATE TABLE sports_data_provider_health (
  provider_key VARCHAR(80) PRIMARY KEY,
  circuit_state VARCHAR(12) NOT NULL DEFAULT 'CLOSED',
  consecutive_failures INT NOT NULL DEFAULT 0,
  opened_until_utc DATETIME(6),
  next_poll_at_utc DATETIME(6),
  last_success_at_utc DATETIME(6),
  last_failure_at_utc DATETIME(6),
  last_failure_code VARCHAR(80),
  updated_at_utc DATETIME(6) NOT NULL,
  CONSTRAINT ck_sports_provider_circuit CHECK(circuit_state IN ('CLOSED','OPEN','HALF_OPEN'))
) ENGINE=InnoDB;

CREATE TABLE sports_data_feed_health (
  provider_key VARCHAR(80) NOT NULL,
  feed_type VARCHAR(32) NOT NULL,
  last_provider_timestamp_utc DATETIME(6),
  last_received_at_utc DATETIME(6),
  freshness_status VARCHAR(12) NOT NULL DEFAULT 'UNKNOWN',
  stale_after_seconds INT NOT NULL,
  updated_at_utc DATETIME(6) NOT NULL,
  PRIMARY KEY(provider_key,feed_type),
  CONSTRAINT ck_sports_feed_freshness CHECK(freshness_status IN ('UNKNOWN','FRESH','STALE','UNRELIABLE')),
  CONSTRAINT ck_sports_feed_health_threshold CHECK(stale_after_seconds>0)
) ENGINE=InnoDB;

CREATE TABLE sports_data_market_suspensions (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  market_id BIGINT NOT NULL,
  provider_key VARCHAR(80) NOT NULL,
  feed_type VARCHAR(32) NOT NULL,
  reason_code VARCHAR(64) NOT NULL,
  suspended_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(market_id) REFERENCES betting_markets(id) ON DELETE RESTRICT,
  UNIQUE(market_id,provider_key,feed_type,reason_code),
  INDEX ix_sports_market_suspensions(market_id,suspended_at_utc)
) ENGINE=InnoDB;

INSERT INTO permissions(permission_key,description) VALUES
 ('SPORT_DATA_MANAGE','Review external sports feed health and reliability');
INSERT INTO role_permissions(role_id,permission_id)
  SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key='SPORT_DATA_MANAGE'
  WHERE r.role_key IN ('SUPER_ADMIN','ADMIN','SPORTS_MANAGER','TRADER','AUDITOR');
