CREATE TABLE administrative_change_requests (
  id CHAR(36) PRIMARY KEY,
  maker_user_id BIGINT NOT NULL,
  target_user_id BIGINT NOT NULL,
  action_key VARCHAR(24) NOT NULL,
  role_key VARCHAR(80),
  idempotency_key VARCHAR(100) NOT NULL,
  request_hash CHAR(64) NOT NULL,
  status VARCHAR(16) NOT NULL,
  created_at_utc DATETIME(6) NOT NULL,
  reviewer_user_id BIGINT,
  reviewed_at_utc DATETIME(6),
  version BIGINT NOT NULL DEFAULT 0,
  FOREIGN KEY(maker_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  FOREIGN KEY(target_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  FOREIGN KEY(reviewer_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  UNIQUE(maker_user_id,idempotency_key),
  CONSTRAINT ck_admin_change_action CHECK(action_key IN ('SUSPEND','REINSTATE','GRANT_ROLE')),
  CONSTRAINT ck_admin_change_status CHECK(status IN ('PENDING','APPROVED','REJECTED')),
  CONSTRAINT ck_admin_change_role CHECK((action_key='GRANT_ROLE' AND role_key IS NOT NULL) OR (action_key<>'GRANT_ROLE' AND role_key IS NULL)),
  INDEX ix_admin_change_pending(status,created_at_utc),
  INDEX ix_admin_change_target(target_user_id,created_at_utc),
  INDEX ix_admin_change_maker(maker_user_id,created_at_utc)
) ENGINE=InnoDB;

DELIMITER $$
CREATE TRIGGER trg_admin_change_no_delete BEFORE DELETE ON administrative_change_requests FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Administrative change evidence is retained'; END$$
DELIMITER ;
