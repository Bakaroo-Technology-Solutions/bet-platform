ALTER TABLE deposit_requests DROP CHECK ck_deposit_status;
ALTER TABLE deposit_requests ADD CONSTRAINT ck_deposit_status CHECK(status IN ('REQUESTED','PENDING','VERIFIED','REVIEWED','APPROVED','COMPLETED','REJECTED','FAILED','CANCELLED'));
ALTER TABLE deposit_requests
  ADD COLUMN provider_key VARCHAR(80) NOT NULL DEFAULT 'MANUAL',
  ADD COLUMN payment_method_key VARCHAR(80),
  ADD COLUMN payment_instructions JSON,
  ADD COLUMN external_payment_reference VARCHAR(140),
  ADD COLUMN provider_expires_at_utc DATETIME(6),
  ADD COLUMN player_payment_reference VARCHAR(140),
  ADD COLUMN created_by_user_id BIGINT,
  ADD COLUMN verified_by_user_id BIGINT,
  ADD COLUMN verification_type VARCHAR(32),
  ADD COLUMN reviewed_by_user_id BIGINT,
  ADD COLUMN review_reason VARCHAR(255),
  ADD COLUMN approved_by_user_id BIGINT,
  ADD COLUMN rejected_by_user_id BIGINT,
  ADD COLUMN rejection_reason VARCHAR(255),
  ADD CONSTRAINT fk_deposit_creator FOREIGN KEY(created_by_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_deposit_verifier FOREIGN KEY(verified_by_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_deposit_reviewer FOREIGN KEY(reviewed_by_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_deposit_approver FOREIGN KEY(approved_by_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_deposit_rejector FOREIGN KEY(rejected_by_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  ADD CONSTRAINT ck_deposit_verification_type CHECK(verification_type IS NULL OR verification_type IN ('PROVIDER_CALLBACK','MANUAL_REVIEW')),
  ADD UNIQUE KEY uq_deposit_provider_external(provider_key,external_payment_reference),
  ADD UNIQUE KEY uq_deposit_player_reference(provider_key,player_payment_reference),
  ADD INDEX ix_deposit_provider_status(provider_key,status,created_at_utc),
  ADD INDEX ix_deposit_player_reference(player_payment_reference);

CREATE TABLE payment_providers (
 provider_key VARCHAR(80) PRIMARY KEY,
 display_name VARCHAR(120) NOT NULL,
 country_code CHAR(2) NOT NULL,
 provider_mode VARCHAR(12) NOT NULL,
 enabled BOOLEAN NOT NULL DEFAULT FALSE,
 live_enabled BOOLEAN NOT NULL DEFAULT FALSE,
 requires_manual_review BOOLEAN NOT NULL DEFAULT TRUE,
 created_at_utc DATETIME(6) NOT NULL,
 updated_at_utc DATETIME(6) NOT NULL,
 CONSTRAINT ck_payment_provider_mode CHECK(provider_mode IN ('MOCK','LIVE')),
 CONSTRAINT ck_live_provider_disabled CHECK(provider_mode<>'LIVE' OR live_enabled=FALSE),
 INDEX ix_payment_provider_country(country_code,enabled)
) ENGINE=InnoDB;
INSERT INTO payment_providers(provider_key,display_name,country_code,provider_mode,enabled,live_enabled,requires_manual_review,created_at_utc,updated_at_utc) VALUES
 ('MOCK_ETHIOPIA','Sunset Bet Ethiopia Mock Payments','ET','MOCK',TRUE,FALSE,TRUE,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
 ('MANUAL_ETHIOPIA','Ethiopia Manual Bank Deposit','ET','MOCK',TRUE,FALSE,TRUE,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6));

CREATE TABLE deposit_payment_documents (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 deposit_request_id BIGINT NOT NULL,
 submitted_by_user_id BIGINT NOT NULL,
 document_reference VARCHAR(255) NOT NULL,
 content_sha256 CHAR(64) NOT NULL,
 media_type VARCHAR(100) NOT NULL,
 created_at_utc DATETIME(6) NOT NULL,
 FOREIGN KEY(deposit_request_id) REFERENCES deposit_requests(id) ON DELETE RESTRICT,
 FOREIGN KEY(submitted_by_user_id) REFERENCES users(id) ON DELETE RESTRICT,
 UNIQUE(deposit_request_id,content_sha256),
 INDEX ix_deposit_documents_request(deposit_request_id,created_at_utc)
) ENGINE=InnoDB;

CREATE TABLE payment_provider_callbacks (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 provider_key VARCHAR(80) NOT NULL,
 provider_event_id VARCHAR(140) NOT NULL,
 deposit_request_id BIGINT,
 payload_sha256 CHAR(64) NOT NULL,
 signature_valid BOOLEAN NOT NULL,
 provider_timestamp_utc DATETIME(6) NOT NULL,
 received_at_utc DATETIME(6) NOT NULL,
 processed_at_utc DATETIME(6),
 FOREIGN KEY(provider_key) REFERENCES payment_providers(provider_key) ON DELETE RESTRICT,
 FOREIGN KEY(deposit_request_id) REFERENCES deposit_requests(id) ON DELETE RESTRICT,
 UNIQUE(provider_key,provider_event_id),
 INDEX ix_provider_callbacks_deposit(deposit_request_id,received_at_utc)
) ENGINE=InnoDB;

CREATE TABLE deposit_policies (
 id TINYINT PRIMARY KEY,
 enabled BOOLEAN NOT NULL,
 minimum_amount DECIMAL(19,4) NOT NULL,
 maximum_amount DECIMAL(19,4) NOT NULL,
 daily_player_limit DECIMAL(19,4) NOT NULL,
 currency_code CHAR(3) NOT NULL,
 version BIGINT NOT NULL DEFAULT 0,
 updated_by_user_id BIGINT,
 updated_at_utc DATETIME(6) NOT NULL,
 FOREIGN KEY(currency_code) REFERENCES currencies(code) ON DELETE RESTRICT,
 FOREIGN KEY(updated_by_user_id) REFERENCES users(id) ON DELETE RESTRICT,
 CONSTRAINT ck_deposit_policy_amounts CHECK(minimum_amount>0 AND maximum_amount>=minimum_amount AND daily_player_limit>=maximum_amount)
) ENGINE=InnoDB;
INSERT INTO deposit_policies(id,enabled,minimum_amount,maximum_amount,daily_player_limit,currency_code,updated_at_utc) VALUES(1,TRUE,10.00,50000.00,100000.00,'ETB',UTC_TIMESTAMP(6));

INSERT INTO permissions(permission_key,description) VALUES('FINANCE_DEPOSIT_REVIEW','Review provider and manual deposit evidence');
INSERT INTO role_permissions(role_id,permission_id) SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key='FINANCE_DEPOSIT_REVIEW' WHERE r.role_key='FINANCE_CHECKER';

DELIMITER $$
CREATE TRIGGER trg_deposit_payment_documents_no_update BEFORE UPDATE ON deposit_payment_documents FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Deposit document evidence is immutable'; END$$
CREATE TRIGGER trg_deposit_payment_documents_no_delete BEFORE DELETE ON deposit_payment_documents FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Deposit document evidence is retained'; END$$
CREATE TRIGGER trg_payment_callbacks_no_update BEFORE UPDATE ON payment_provider_callbacks FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Payment callback evidence is immutable'; END$$
CREATE TRIGGER trg_payment_callbacks_no_delete BEFORE DELETE ON payment_provider_callbacks FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Payment callback evidence is retained'; END$$
DELIMITER ;
