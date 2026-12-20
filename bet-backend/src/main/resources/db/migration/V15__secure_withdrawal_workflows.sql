ALTER TABLE withdrawal_requests DROP CHECK ck_withdrawal_status;
ALTER TABLE withdrawal_requests ADD CONSTRAINT ck_withdrawal_status CHECK(status IN ('REQUESTED','REVIEWED','PENDING','APPROVED','PROCESSING','COMPLETED','REJECTED','FAILED','REVERSED','CANCELLED'));
ALTER TABLE withdrawal_requests
  ADD COLUMN beneficiary_id BIGINT,
  ADD COLUMN beneficiary_snapshot VARCHAR(255),
  ADD COLUMN created_by_user_id BIGINT,
  ADD COLUMN approved_by_user_id BIGINT,
  ADD COLUMN risk_reviewed_by_user_id BIGINT,
  ADD COLUMN provider_key VARCHAR(80),
  ADD COLUMN failure_reason VARCHAR(255),
  ADD CONSTRAINT fk_withdrawal_creator FOREIGN KEY(created_by_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_withdrawal_approver FOREIGN KEY(approved_by_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_withdrawal_risk_reviewer FOREIGN KEY(risk_reviewed_by_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  ADD UNIQUE KEY uq_withdrawal_provider_reference(provider_key,provider_reference),
  ADD INDEX ix_withdrawals_player_status(user_id,status,created_at_utc);

CREATE TABLE withdrawal_beneficiaries (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 user_id BIGINT NOT NULL,
 provider_key VARCHAR(80) NOT NULL,
 destination_token VARCHAR(255) NOT NULL,
 destination_fingerprint CHAR(64) NOT NULL,
 display_label VARCHAR(80) NOT NULL,
 status VARCHAR(16) NOT NULL,
 verified_at_utc DATETIME(6),
 created_at_utc DATETIME(6) NOT NULL,
 version BIGINT NOT NULL DEFAULT 0,
 FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE RESTRICT,
 FOREIGN KEY(provider_key) REFERENCES payment_providers(provider_key) ON DELETE RESTRICT,
 UNIQUE(user_id,destination_fingerprint),
 CONSTRAINT ck_withdrawal_beneficiary_status CHECK(status IN ('PENDING','VERIFIED','DISABLED')),
 INDEX ix_withdrawal_beneficiary_owner(user_id,status)
) ENGINE=InnoDB;

CREATE TABLE withdrawal_policies (
 id TINYINT PRIMARY KEY,
 enabled BOOLEAN NOT NULL,
 minimum_amount DECIMAL(19,4) NOT NULL,
 maximum_amount DECIMAL(19,4) NOT NULL,
 daily_player_limit DECIMAL(19,4) NOT NULL,
 require_maker_checker BOOLEAN NOT NULL DEFAULT TRUE,
 version BIGINT NOT NULL DEFAULT 0,
 updated_by_user_id BIGINT,
 updated_at_utc DATETIME(6) NOT NULL,
 FOREIGN KEY(updated_by_user_id) REFERENCES users(id) ON DELETE RESTRICT,
 CONSTRAINT ck_withdrawal_policy_amounts CHECK(minimum_amount>0 AND maximum_amount>=minimum_amount AND daily_player_limit>=maximum_amount)
) ENGINE=InnoDB;
INSERT INTO withdrawal_policies(id,enabled,minimum_amount,maximum_amount,daily_player_limit,require_maker_checker,updated_at_utc)
VALUES(1,TRUE,10.00,50000.00,100000.00,TRUE,UTC_TIMESTAMP(6));

INSERT INTO permissions(permission_key,description) VALUES('FINANCE_WITHDRAWAL_RISK_REVIEW','Perform independent withdrawal risk review');
INSERT INTO role_permissions(role_id,permission_id) SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key='FINANCE_WITHDRAWAL_RISK_REVIEW' WHERE r.role_key='RISK_MANAGER';

CREATE TABLE withdrawal_payment_callbacks (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 provider_key VARCHAR(80) NOT NULL,
 provider_event_id VARCHAR(140) NOT NULL,
 withdrawal_id BIGINT NOT NULL,
 payload_sha256 CHAR(64) NOT NULL,
 provider_timestamp_utc DATETIME(6) NOT NULL,
 received_at_utc DATETIME(6) NOT NULL,
 FOREIGN KEY(provider_key) REFERENCES payment_providers(provider_key) ON DELETE RESTRICT,
 FOREIGN KEY(withdrawal_id) REFERENCES withdrawal_requests(id) ON DELETE RESTRICT,
 UNIQUE(provider_key,provider_event_id), INDEX ix_withdrawal_callback_request(withdrawal_id,received_at_utc)
) ENGINE=InnoDB;

DELIMITER $$
CREATE TRIGGER trg_withdrawal_beneficiary_no_delete BEFORE DELETE ON withdrawal_beneficiaries FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Withdrawal beneficiaries are retained'; END$$
DELIMITER ;
