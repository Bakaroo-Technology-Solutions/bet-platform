-- Runtime controls are database backed so every instance observes emergency changes.
CREATE TABLE runtime_betting_controls (
  id TINYINT PRIMARY KEY,
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  maintenance_mode BOOLEAN NOT NULL DEFAULT FALSE,
  version BIGINT NOT NULL DEFAULT 0,
  updated_by_user_id BIGINT,
  updated_at_utc DATETIME(6) NOT NULL,
  CONSTRAINT ck_runtime_betting_singleton CHECK(id=1),
  FOREIGN KEY(updated_by_user_id) REFERENCES users(id) ON DELETE RESTRICT
) ENGINE=InnoDB;
INSERT INTO runtime_betting_controls(id,enabled,maintenance_mode,updated_at_utc) VALUES(1,TRUE,FALSE,UTC_TIMESTAMP(6));

CREATE TABLE sport_betting_controls (
  sport_id BIGINT PRIMARY KEY,
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  reason VARCHAR(500),
  version BIGINT NOT NULL DEFAULT 0,
  updated_by_user_id BIGINT,
  updated_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(sport_id) REFERENCES sports(id) ON DELETE RESTRICT,
  FOREIGN KEY(updated_by_user_id) REFERENCES users(id) ON DELETE RESTRICT
) ENGINE=InnoDB;

CREATE TABLE runtime_settings_history (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  setting_key VARCHAR(100) NOT NULL,
  old_value VARCHAR(1000) NOT NULL,
  new_value VARCHAR(1000) NOT NULL,
  version BIGINT NOT NULL,
  actor_user_id BIGINT NOT NULL,
  changed_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(actor_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  INDEX ix_runtime_settings_history_key(setting_key,changed_at_utc),
  INDEX ix_runtime_settings_history_actor(actor_user_id,changed_at_utc)
) ENGINE=InnoDB;

DELIMITER $$
CREATE TRIGGER trg_runtime_settings_history_no_update BEFORE UPDATE ON runtime_settings_history FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Runtime configuration history is immutable'; END$$
CREATE TRIGGER trg_runtime_settings_history_no_delete BEFORE DELETE ON runtime_settings_history FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Runtime configuration history is retained'; END$$
DELIMITER ;

CREATE TABLE scheduler_job_configs (
  job_key VARCHAR(100) PRIMARY KEY,
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  interval_seconds INT NOT NULL,
  minimum_interval_seconds INT NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  updated_by_user_id BIGINT,
  updated_at_utc DATETIME(6) NOT NULL,
  CONSTRAINT ck_job_interval CHECK(interval_seconds>=minimum_interval_seconds AND minimum_interval_seconds>=1),
  FOREIGN KEY(updated_by_user_id) REFERENCES users(id) ON DELETE RESTRICT
) ENGINE=InnoDB;

CREATE TABLE scheduler_job_locks (
  job_key VARCHAR(100) PRIMARY KEY,
  owner_token CHAR(36),
  lease_until_utc DATETIME(6),
  FOREIGN KEY(job_key) REFERENCES scheduler_job_configs(job_key) ON DELETE RESTRICT,
  INDEX ix_scheduler_lock_expiry(lease_until_utc)
) ENGINE=InnoDB;

CREATE TABLE scheduler_job_config_history (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  job_key VARCHAR(100) NOT NULL,
  previous_enabled BOOLEAN NOT NULL,
  new_enabled BOOLEAN NOT NULL,
  previous_interval_seconds INT NOT NULL,
  new_interval_seconds INT NOT NULL,
  version BIGINT NOT NULL,
  actor_user_id BIGINT NOT NULL,
  changed_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(job_key) REFERENCES scheduler_job_configs(job_key) ON DELETE RESTRICT,
  FOREIGN KEY(actor_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  INDEX ix_scheduler_job_config_history(job_key,changed_at_utc)
) ENGINE=InnoDB;

DELIMITER $$
CREATE TRIGGER trg_scheduler_job_config_history_no_update BEFORE UPDATE ON scheduler_job_config_history FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Scheduler configuration history is immutable'; END$$
CREATE TRIGGER trg_scheduler_job_config_history_no_delete BEFORE DELETE ON scheduler_job_config_history FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Scheduler configuration history is retained'; END$$
DELIMITER ;

INSERT INTO scheduler_job_configs(job_key,enabled,interval_seconds,minimum_interval_seconds,updated_at_utc) VALUES
 ('sports-data-synchronization',TRUE,15,15,UTC_TIMESTAMP(6)),
 ('odds-synchronization',TRUE,5,5,UTC_TIMESTAMP(6)),
 ('event-status-updates',TRUE,15,15,UTC_TIMESTAMP(6)),
 ('odds-expiration',TRUE,5,5,UTC_TIMESTAMP(6)),
 ('settlement-processing',TRUE,2,2,UTC_TIMESTAMP(6)),
 ('daily-financial-reconciliation',TRUE,86400,3600,UTC_TIMESTAMP(6)),
 ('notification-delivery',TRUE,2,2,UTC_TIMESTAMP(6)),
 ('fraud-detection-scan',TRUE,60,60,UTC_TIMESTAMP(6)),
 ('auth-rate-limit-cleanup',TRUE,86400,3600,UTC_TIMESTAMP(6)),
 ('responsible-gambling-limit-changes',TRUE,30,30,UTC_TIMESTAMP(6)),
 ('bet-placement-outbox',TRUE,1,1,UTC_TIMESTAMP(6)),
 ('market-closure',TRUE,30,30,UTC_TIMESTAMP(6)),
 ('operational-health-checks',TRUE,60,60,UTC_TIMESTAMP(6));
INSERT INTO scheduler_job_locks(job_key) SELECT job_key FROM scheduler_job_configs;

INSERT INTO system_settings(setting_key,setting_value,value_type,updated_at_utc) VALUES
 ('runtime.sports-feed-freshness-seconds','120','INTEGER',UTC_TIMESTAMP(6)),
 ('runtime.settlement-processing-enabled','true','BOOLEAN',UTC_TIMESTAMP(6)),
 ('runtime.notifications-enabled','true','BOOLEAN',UTC_TIMESTAMP(6)),
 ('runtime.payment-provider-mock-enabled','true','BOOLEAN',UTC_TIMESTAMP(6))
ON DUPLICATE KEY UPDATE setting_key=VALUES(setting_key);
