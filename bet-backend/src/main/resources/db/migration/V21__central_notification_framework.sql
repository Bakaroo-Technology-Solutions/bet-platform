ALTER TABLE notification_outbox
  ADD COLUMN category VARCHAR(16) NOT NULL DEFAULT 'ESSENTIAL',
  ADD COLUMN deduplication_key VARCHAR(160),
  ADD COLUMN retry_count SMALLINT NOT NULL DEFAULT 0,
  ADD COLUMN last_error_code VARCHAR(80),
  ADD COLUMN locale_code VARCHAR(12) NOT NULL DEFAULT 'en',
  ADD UNIQUE KEY uq_notification_deduplication(deduplication_key),
  ADD CONSTRAINT ck_notification_category CHECK(category IN ('ESSENTIAL','MARKETING'));

CREATE TABLE notification_user_settings (
  user_id BIGINT PRIMARY KEY,
  time_zone VARCHAR(64) NOT NULL DEFAULT 'Africa/Addis_Ababa',
  quiet_start TIME,
  quiet_end TIME,
  version BIGINT NOT NULL DEFAULT 0,
  updated_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE RESTRICT,
  CONSTRAINT ck_notification_quiet_pair CHECK((quiet_start IS NULL AND quiet_end IS NULL) OR (quiet_start IS NOT NULL AND quiet_end IS NOT NULL))
) ENGINE=InnoDB;

CREATE TABLE notification_device_tokens (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id BIGINT NOT NULL,
  platform VARCHAR(16) NOT NULL,
  token_ciphertext VARBINARY(1024) NOT NULL,
  token_hash CHAR(64) NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
  created_at_utc DATETIME(6) NOT NULL,
  updated_at_utc DATETIME(6) NOT NULL,
  last_used_at_utc DATETIME(6),
  version BIGINT NOT NULL DEFAULT 0,
  FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE RESTRICT,
  CONSTRAINT ck_notification_device_platform CHECK(platform IN ('ANDROID','IOS','WEB')),
  CONSTRAINT ck_notification_device_status CHECK(status IN ('ACTIVE','REVOKED','INVALID')),
  UNIQUE KEY uq_notification_device_token(token_hash),
  INDEX ix_notification_device_user(user_id,status)
) ENGINE=InnoDB;

CREATE TABLE player_notifications (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  outbox_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  template_key VARCHAR(80) NOT NULL,
  title VARCHAR(160) NOT NULL,
  body VARCHAR(500) NOT NULL,
  created_at_utc DATETIME(6) NOT NULL,
  read_at_utc DATETIME(6),
  FOREIGN KEY(outbox_id) REFERENCES notification_outbox(id) ON DELETE RESTRICT,
  FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE RESTRICT,
  UNIQUE KEY uq_player_notification_outbox(outbox_id),
  INDEX ix_player_notifications_inbox(user_id,created_at_utc,id)
) ENGINE=InnoDB;

INSERT INTO permissions(permission_key,description) VALUES
 ('NOTIFICATION_HISTORY_READ','Read notification delivery history and operational status');
INSERT INTO role_permissions(role_id,permission_id)
 SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key='NOTIFICATION_HISTORY_READ'
 WHERE r.role_key IN ('SUPER_ADMIN','ADMIN','COMPLIANCE_OFFICER');

DELIMITER $$
CREATE TRIGGER trg_notification_delivery_no_delete BEFORE DELETE ON notification_deliveries FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Notification delivery history is retained'; END$$
CREATE TRIGGER trg_player_notifications_no_delete BEFORE DELETE ON player_notifications FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Player notification history is retained'; END$$
DELIMITER ;
