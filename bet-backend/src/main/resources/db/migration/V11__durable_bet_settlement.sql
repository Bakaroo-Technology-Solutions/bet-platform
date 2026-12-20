ALTER TABLE sports_event_results
  ADD COLUMN half_time_home_score DECIMAL(9,2),
  ADD COLUMN half_time_away_score DECIMAL(9,2),
  ADD COLUMN provider_key VARCHAR(80),
  ADD COLUMN provider_result_id VARCHAR(180),
  ADD COLUMN verified_at_utc DATETIME(6),
  ADD COLUMN result_revision INT NOT NULL DEFAULT 1;
DROP TRIGGER trg_sports_event_results_no_update;
UPDATE sports_event_results SET verified_at_utc=recorded_at_utc WHERE result_status='OFFICIAL' AND recorded_by IS NOT NULL;
DELIMITER $$
CREATE TRIGGER trg_sports_event_results_no_update BEFORE UPDATE ON sports_event_results FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Recorded event results are immutable'; END$$
DELIMITER ;
ALTER TABLE bet_selection_results DROP CHECK ck_selection_result,
  ADD CONSTRAINT ck_selection_result CHECK(result IN ('WON','LOST','VOID','PUSH','HALF_WIN','HALF_LOSS'));
ALTER TABLE bet_settlements DROP CHECK ck_settlement_result,
  ADD CONSTRAINT ck_settlement_result CHECK(result IN ('WON','LOST','VOID','PUSH','HALF_WIN','HALF_LOSS'));

CREATE TABLE sports_event_result_corrections (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  event_id BIGINT NOT NULL,
  result_revision INT NOT NULL,
  home_score DECIMAL(9,2) NOT NULL,
  away_score DECIMAL(9,2) NOT NULL,
  half_time_home_score DECIMAL(9,2),
  half_time_away_score DECIMAL(9,2),
  provider_key VARCHAR(80),
  provider_result_id VARCHAR(180),
  reason_code VARCHAR(120) NOT NULL,
  verified_by BIGINT NOT NULL,
  verified_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(event_id) REFERENCES sports_events(id) ON DELETE RESTRICT,
  FOREIGN KEY(verified_by) REFERENCES users(id) ON DELETE RESTRICT,
  UNIQUE(event_id,result_revision),
  CONSTRAINT ck_corrected_scores CHECK(home_score>=0 AND away_score>=0 AND (half_time_home_score IS NULL OR half_time_home_score>=0) AND (half_time_away_score IS NULL OR half_time_away_score>=0)),
  INDEX ix_result_correction_event(event_id,verified_at_utc)
) ENGINE=InnoDB;

CREATE TABLE settlement_jobs (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  event_id BIGINT NOT NULL,
  result_revision INT NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  attempts INT NOT NULL DEFAULT 0,
  available_at_utc DATETIME(6) NOT NULL,
  claimed_at_utc DATETIME(6),
  completed_at_utc DATETIME(6),
  last_error_code VARCHAR(80),
  created_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(event_id) REFERENCES sports_events(id) ON DELETE RESTRICT,
  UNIQUE(event_id,result_revision),
  CONSTRAINT ck_settlement_job_status CHECK(status IN ('PENDING','PROCESSING','COMPLETED','REVIEW','FAILED')),
  INDEX ix_settlement_jobs_due(status,available_at_utc,id)
) ENGINE=InnoDB;

CREATE TABLE bet_settlement_revisions (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  placement_id BIGINT NOT NULL,
  revision INT NOT NULL,
  event_id BIGINT NOT NULL,
  result_revision INT NOT NULL,
  settlement_result VARCHAR(16) NOT NULL,
  payout_amount DECIMAL(19,4) NOT NULL,
  currency_code CHAR(3) NOT NULL,
  idempotency_key VARCHAR(120) NOT NULL UNIQUE,
  source_type VARCHAR(20) NOT NULL,
  actor_user_id BIGINT,
  reason_code VARCHAR(120),
  supersedes_revision INT,
  created_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(placement_id) REFERENCES bet_placements(id) ON DELETE RESTRICT,
  FOREIGN KEY(event_id) REFERENCES sports_events(id) ON DELETE RESTRICT,
  FOREIGN KEY(currency_code) REFERENCES currencies(code) ON DELETE RESTRICT,
  FOREIGN KEY(actor_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  UNIQUE(placement_id,revision),
  CONSTRAINT ck_bet_settlement_result CHECK(settlement_result IN ('WON','LOST','VOID','PUSH','HALF_WIN','HALF_LOSS')),
  CONSTRAINT ck_bet_settlement_payout CHECK(payout_amount>=0),
  CONSTRAINT ck_bet_settlement_source CHECK(source_type IN ('AUTOMATIC','MANUAL','CORRECTION','REVERSAL')),
  INDEX ix_settlement_revision_event(event_id,result_revision),
  INDEX ix_settlement_revision_player(placement_id,created_at_utc)
) ENGINE=InnoDB;

CREATE TABLE settlement_review_requests (
  id CHAR(36) PRIMARY KEY,
  placement_id BIGINT NOT NULL,
  maker_user_id BIGINT NOT NULL,
  reviewer_user_id BIGINT,
  requested_result VARCHAR(16) NOT NULL,
  requested_payout DECIMAL(19,4) NOT NULL,
  reason_code VARCHAR(120) NOT NULL,
  idempotency_key VARCHAR(100) NOT NULL,
  request_hash CHAR(64) NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  created_at_utc DATETIME(6) NOT NULL,
  reviewed_at_utc DATETIME(6),
  FOREIGN KEY(placement_id) REFERENCES bet_placements(id) ON DELETE RESTRICT,
  FOREIGN KEY(maker_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  FOREIGN KEY(reviewer_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  UNIQUE(maker_user_id,idempotency_key),
  CONSTRAINT ck_settlement_review_result CHECK(requested_result IN ('WON','LOST','VOID','PUSH','HALF_WIN','HALF_LOSS')),
  CONSTRAINT ck_settlement_review_status CHECK(status IN ('PENDING','APPROVED','REJECTED')),
  INDEX ix_settlement_review_pending(status,created_at_utc)
) ENGINE=InnoDB;

DELIMITER $$
CREATE TRIGGER trg_settlement_revisions_no_update BEFORE UPDATE ON bet_settlement_revisions FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Settlement history is immutable'; END$$
CREATE TRIGGER trg_settlement_revisions_no_delete BEFORE DELETE ON bet_settlement_revisions FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Settlement history is retained'; END$$
CREATE TRIGGER trg_settlement_review_no_delete BEFORE DELETE ON settlement_review_requests FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Settlement review evidence is retained'; END$$
CREATE TRIGGER trg_result_corrections_no_update BEFORE UPDATE ON sports_event_result_corrections FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Verified result corrections are immutable'; END$$
CREATE TRIGGER trg_result_corrections_no_delete BEFORE DELETE ON sports_event_result_corrections FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Verified result corrections are retained'; END$$
DELIMITER ;

INSERT INTO permissions(permission_key,description) VALUES
 ('BET_SETTLEMENT_REVIEW','Request manual bet settlement'),
 ('BET_SETTLEMENT_APPROVE','Approve manual bet settlement or correction');
INSERT INTO permissions(permission_key,description) VALUES ('SPORT_RESULT_CORRECT','Record verified official result corrections');
INSERT INTO role_permissions(role_id,permission_id)
 SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key='BET_SETTLEMENT_REVIEW'
 WHERE r.role_key IN ('SUPER_ADMIN','ADMIN','TRADER','RISK_MANAGER','FINANCE_MAKER');
INSERT INTO role_permissions(role_id,permission_id)
 SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key='BET_SETTLEMENT_APPROVE'
 WHERE r.role_key IN ('SUPER_ADMIN','ADMIN','RISK_MANAGER','FINANCE_CHECKER');
INSERT INTO role_permissions(role_id,permission_id)
 SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key='SPORT_RESULT_CORRECT'
 WHERE r.role_key IN ('SUPER_ADMIN','ADMIN','SPORTS_MANAGER','COMPLIANCE_OFFICER');

