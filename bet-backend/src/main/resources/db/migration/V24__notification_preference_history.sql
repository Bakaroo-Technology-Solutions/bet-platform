CREATE TABLE notification_preference_history (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id BIGINT NOT NULL,
  channel VARCHAR(16) NOT NULL,
  category VARCHAR(16) NOT NULL,
  enabled BOOLEAN NOT NULL,
  consent_source VARCHAR(24) NOT NULL,
  changed_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE RESTRICT,
  INDEX ix_notification_preference_history_user(user_id,changed_at_utc)
) ENGINE=InnoDB;
DELIMITER $$
CREATE TRIGGER trg_notification_preference_history_no_delete BEFORE DELETE ON notification_preference_history FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Notification preference history is retained'; END$$
DELIMITER ;
