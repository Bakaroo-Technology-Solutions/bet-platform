ALTER TABLE customer_profiles
  ADD COLUMN identity_match_hash CHAR(64),
  ADD COLUMN registration_ip_hash CHAR(64),
  ADD INDEX ix_customer_identity_match(identity_match_hash),
  ADD INDEX ix_customer_registration_ip(registration_ip_hash,created_at_utc);

CREATE TABLE fraud_detection_rules (
  rule_key VARCHAR(64) PRIMARY KEY,
  description VARCHAR(255) NOT NULL,
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  threshold_count INT NOT NULL,
  window_minutes INT NOT NULL,
  priority VARCHAR(12) NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  updated_by_user_id BIGINT,
  updated_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(updated_by_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  CONSTRAINT ck_fraud_rule_threshold CHECK(threshold_count BETWEEN 1 AND 10000),
  CONSTRAINT ck_fraud_rule_window CHECK(window_minutes BETWEEN 1 AND 525600),
  CONSTRAINT ck_fraud_rule_priority CHECK(priority IN ('LOW','MEDIUM','HIGH','URGENT'))
) ENGINE=InnoDB;

INSERT INTO fraud_detection_rules(rule_key,description,threshold_count,window_minutes,priority,updated_at_utc) VALUES
 ('ACCOUNT_CREATION_NETWORK_CLUSTER','Multiple registrations from a shared network may need review',5,60,'LOW',UTC_TIMESTAMP(6)),
 ('DUPLICATE_IDENTITY_CANDIDATE','Repeated keyed name and date-of-birth fingerprint; not conclusive',2,525600,'LOW',UTC_TIMESTAMP(6)),
 ('SHARED_DEVICE_ACCOUNTS','Multiple accounts used the same declared device name',4,1440,'LOW',UTC_TIMESTAMP(6)),
 ('SHARED_NETWORK_ACCOUNTS','Multiple accounts used the same network address',6,60,'LOW',UTC_TIMESTAMP(6)),
 ('UNUSUAL_LOGIN_ACTIVITY','Several distinct network addresses used for one account',5,1440,'MEDIUM',UTC_TIMESTAMP(6)),
 ('ACCOUNT_TAKEOVER_INDICATOR','Failed login followed by success from a different network',1,60,'HIGH',UTC_TIMESTAMP(6)),
 ('DUPLICATE_DEPOSIT_REFERENCE','Payment callback reference appears on multiple records',2,1440,'MEDIUM',UTC_TIMESTAMP(6)),
 ('SUSPICIOUS_PAYMENT_PATTERN','Repeated high-value deposits may need review',5,1440,'MEDIUM',UTC_TIMESTAMP(6)),
 ('UNUSUAL_WITHDRAWAL_ACTIVITY','High count of withdrawal requests in the review window',5,1440,'MEDIUM',UTC_TIMESTAMP(6)),
 ('INCONSISTENT_IDENTITY_INFORMATION','Repeated identity verification rejections may need review',3,43200,'MEDIUM',UTC_TIMESTAMP(6)),
 ('RESTRICTION_BYPASS_ATTEMPT','Repeated betting after a non-eligible decision',3,60,'HIGH',UTC_TIMESTAMP(6)),
 ('COORDINATED_BETTING_PATTERN','Many accounts selected the same outcome in a short interval',6,10,'LOW',UTC_TIMESTAMP(6));

CREATE TABLE fraud_alerts (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  subject_user_id BIGINT,
  rule_key VARCHAR(64) NOT NULL,
  reason_code VARCHAR(80) NOT NULL,
  priority VARCHAR(12) NOT NULL,
  confidence VARCHAR(16) NOT NULL,
  summary VARCHAR(255) NOT NULL,
  safe_evidence JSON NOT NULL,
  dedupe_key CHAR(64) NOT NULL UNIQUE,
  detected_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(subject_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  FOREIGN KEY(rule_key) REFERENCES fraud_detection_rules(rule_key) ON DELETE RESTRICT,
  CONSTRAINT ck_fraud_alert_priority CHECK(priority IN ('LOW','MEDIUM','HIGH','URGENT')),
  CONSTRAINT ck_fraud_alert_confidence CHECK(confidence IN ('LOW','MEDIUM','HIGH')),
  INDEX ix_fraud_alert_queue(priority,detected_at_utc),
  INDEX ix_fraud_alert_subject(subject_user_id,detected_at_utc)
) ENGINE=InnoDB;

CREATE TABLE fraud_signal_events (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  rule_key VARCHAR(64) NOT NULL,
  subject_user_id BIGINT,
  dedupe_key CHAR(64) NOT NULL UNIQUE,
  safe_metadata JSON NOT NULL,
  observed_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(rule_key) REFERENCES fraud_detection_rules(rule_key) ON DELETE RESTRICT,
  FOREIGN KEY(subject_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  INDEX ix_fraud_signal_rule_time(rule_key,observed_at_utc),
  INDEX ix_fraud_signal_subject(subject_user_id,rule_key,observed_at_utc)
) ENGINE=InnoDB;

CREATE TABLE fraud_cases (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  case_number CHAR(36) NOT NULL UNIQUE,
  alert_id BIGINT NOT NULL UNIQUE,
  subject_user_id BIGINT,
  case_type VARCHAR(64) NOT NULL,
  priority VARCHAR(12) NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'OPEN',
  assigned_to_user_id BIGINT,
  resolution_code VARCHAR(64),
  resolution_note_ciphertext VARBINARY(2048),
  opened_at_utc DATETIME(6) NOT NULL,
  updated_at_utc DATETIME(6) NOT NULL,
  resolved_at_utc DATETIME(6),
  version BIGINT NOT NULL DEFAULT 0,
  FOREIGN KEY(alert_id) REFERENCES fraud_alerts(id) ON DELETE RESTRICT,
  FOREIGN KEY(subject_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  FOREIGN KEY(assigned_to_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  CONSTRAINT ck_fraud_case_priority CHECK(priority IN ('LOW','MEDIUM','HIGH','URGENT')),
  CONSTRAINT ck_fraud_case_status CHECK(status IN ('OPEN','ASSIGNED','INVESTIGATING','ESCALATED','RESOLVED','DISMISSED')),
  INDEX ix_fraud_case_queue(status,priority,opened_at_utc),
  INDEX ix_fraud_case_assignee(assigned_to_user_id,status,updated_at_utc),
  INDEX ix_fraud_case_subject(subject_user_id,opened_at_utc)
) ENGINE=InnoDB;

CREATE TABLE fraud_case_evidence (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  case_id BIGINT NOT NULL,
  added_by_user_id BIGINT NOT NULL,
  evidence_type VARCHAR(40) NOT NULL,
  evidence_reference VARCHAR(140),
  description_ciphertext VARBINARY(2048) NOT NULL,
  safe_metadata JSON NOT NULL,
  created_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(case_id) REFERENCES fraud_cases(id) ON DELETE RESTRICT,
  FOREIGN KEY(added_by_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  INDEX ix_fraud_evidence_case(case_id,created_at_utc)
) ENGINE=InnoDB;

CREATE TABLE fraud_case_history (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  case_id BIGINT NOT NULL,
  actor_user_id BIGINT,
  action_key VARCHAR(40) NOT NULL,
  from_status VARCHAR(20),
  to_status VARCHAR(20),
  reason_code VARCHAR(64),
  safe_metadata JSON NOT NULL,
  occurred_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(case_id) REFERENCES fraud_cases(id) ON DELETE RESTRICT,
  FOREIGN KEY(actor_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  INDEX ix_fraud_history_case(case_id,occurred_at_utc)
) ENGINE=InnoDB;

INSERT INTO permissions(permission_key,description) VALUES
 ('FRAUD_ALERT_READ','View fraud alerts and investigation cases'),
 ('FRAUD_CASE_MANAGE','Assign, investigate, escalate and resolve fraud cases'),
 ('FRAUD_RULES_MANAGE','Configure fraud detection rules');
INSERT INTO role_permissions(role_id,permission_id)
 SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key IN ('FRAUD_ALERT_READ','FRAUD_CASE_MANAGE')
 WHERE r.role_key IN ('SUPER_ADMIN','RISK_MANAGER','COMPLIANCE_OFFICER');
INSERT INTO role_permissions(role_id,permission_id)
 SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key='FRAUD_RULES_MANAGE'
 WHERE r.role_key IN ('SUPER_ADMIN','RISK_MANAGER');
INSERT INTO role_permissions(role_id,permission_id)
 SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key='FRAUD_ALERT_READ'
 WHERE r.role_key='AUDITOR';

DELIMITER $$
CREATE TRIGGER trg_fraud_alert_no_update BEFORE UPDATE ON fraud_alerts FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Fraud detection alerts are immutable'; END$$
CREATE TRIGGER trg_fraud_alert_no_delete BEFORE DELETE ON fraud_alerts FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Fraud detection alerts are retained'; END$$
CREATE TRIGGER trg_fraud_case_evidence_no_update BEFORE UPDATE ON fraud_case_evidence FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Fraud case evidence is immutable'; END$$
CREATE TRIGGER trg_fraud_case_evidence_no_delete BEFORE DELETE ON fraud_case_evidence FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Fraud case evidence is retained'; END$$
CREATE TRIGGER trg_fraud_case_history_no_update BEFORE UPDATE ON fraud_case_history FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Fraud case history is immutable'; END$$
CREATE TRIGGER trg_fraud_case_history_no_delete BEFORE DELETE ON fraud_case_history FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Fraud case history is retained'; END$$
CREATE TRIGGER trg_fraud_signal_no_update BEFORE UPDATE ON fraud_signal_events FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Fraud signal evidence is immutable'; END$$
CREATE TRIGGER trg_fraud_signal_no_delete BEFORE DELETE ON fraud_signal_events FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Fraud signal evidence is retained'; END$$
DELIMITER ;
