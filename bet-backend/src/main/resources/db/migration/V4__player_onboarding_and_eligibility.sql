ALTER TABLE customer_profiles
  MODIFY birth_date DATE NULL,
  ADD COLUMN first_name_ciphertext VARBINARY(512),
  ADD COLUMN last_name_ciphertext VARBINARY(512),
  ADD COLUMN birth_date_ciphertext VARBINARY(128),
  ADD COLUMN address_ciphertext VARBINARY(4096),
  ADD COLUMN email_ciphertext VARBINARY(2048),
  ADD COLUMN phone_ciphertext VARBINARY(256),
  ADD COLUMN email_lookup_hash CHAR(64),
  ADD COLUMN phone_lookup_hash CHAR(64),
  ADD COLUMN phone_verified_at_utc DATETIME(6),
  ADD COLUMN player_status VARCHAR(24) NOT NULL DEFAULT 'PENDING_VERIFICATION',
  ADD CONSTRAINT uq_customer_email_lookup UNIQUE(email_lookup_hash),
  ADD CONSTRAINT uq_customer_phone_lookup UNIQUE(phone_lookup_hash),
  ADD CONSTRAINT ck_customer_player_status CHECK(player_status IN ('PENDING_VERIFICATION','ACTIVE','SUSPENDED','BLOCKED','SELF_EXCLUDED','CLOSED')),
  ADD INDEX ix_customer_status_country(player_status,country_code);

CREATE TABLE jurisdiction_eligibility_policies (
  country_code CHAR(2) PRIMARY KEY,
  policy_version VARCHAR(40) NOT NULL,
  minimum_age TINYINT UNSIGNED NOT NULL,
  identity_workflow VARCHAR(64) NOT NULL,
  currency_code CHAR(3) NOT NULL,
  time_zone VARCHAR(64) NOT NULL,
  require_phone_verification BOOLEAN NOT NULL DEFAULT FALSE,
  enabled BOOLEAN NOT NULL DEFAULT FALSE,
  real_money_approved BOOLEAN NOT NULL DEFAULT FALSE,
  approved_by BIGINT,
  approved_at_utc DATETIME(6),
  updated_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(approved_by) REFERENCES users(id) ON DELETE RESTRICT,
  FOREIGN KEY(currency_code) REFERENCES currencies(code) ON DELETE RESTRICT,
  CONSTRAINT ck_jurisdiction_minimum_age CHECK(minimum_age BETWEEN 18 AND 99),
  CONSTRAINT ck_real_money_approval CHECK(real_money_approved=FALSE OR (enabled=TRUE AND approved_by IS NOT NULL AND approved_at_utc IS NOT NULL))
) ENGINE=InnoDB;
INSERT INTO jurisdiction_eligibility_policies(country_code,policy_version,minimum_age,identity_workflow,currency_code,time_zone,require_phone_verification,enabled,real_money_approved,updated_at_utc)
VALUES ('ET','ET-INITIAL-1',18,'MANUAL_COMPLIANCE_REVIEW','ETB','Africa/Addis_Ababa',FALSE,TRUE,FALSE,UTC_TIMESTAMP(6));

CREATE TABLE identity_verification_cases (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id BIGINT NOT NULL,
  workflow_key VARCHAR(64) NOT NULL,
  status VARCHAR(24) NOT NULL,
  provider_reference_hash CHAR(64),
  created_at_utc DATETIME(6) NOT NULL,
  updated_at_utc DATETIME(6) NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE RESTRICT,
  CONSTRAINT ck_identity_case_status CHECK(status IN ('PENDING','IN_REVIEW','VERIFIED','REJECTED','EXPIRED')),
  UNIQUE(user_id), INDEX ix_identity_case_queue(status,created_at_utc)
) ENGINE=InnoDB;
CREATE TABLE identity_verification_decisions (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  case_id BIGINT NOT NULL,
  reviewer_user_id BIGINT NOT NULL,
  decision VARCHAR(16) NOT NULL,
  reason_code VARCHAR(64) NOT NULL,
  safe_note VARCHAR(500),
  decided_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(case_id) REFERENCES identity_verification_cases(id) ON DELETE RESTRICT,
  FOREIGN KEY(reviewer_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  CONSTRAINT ck_identity_decision CHECK(decision IN ('VERIFIED','REJECTED')),
  INDEX ix_identity_decision_case(case_id,decided_at_utc)
) ENGINE=InnoDB;
CREATE TABLE customer_eligibility_assessments (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id BIGINT NOT NULL,
  policy_version VARCHAR(40) NOT NULL,
  eligible BOOLEAN NOT NULL,
  real_money_eligible BOOLEAN NOT NULL DEFAULT FALSE,
  reason_codes JSON NOT NULL,
  assessed_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE RESTRICT,
  INDEX ix_eligibility_user_time(user_id,assessed_at_utc)
) ENGINE=InnoDB;

INSERT INTO permissions(permission_key,description) VALUES
 ('PLAYER_REGISTRATION_READ','Review player registration and verification cases'),
 ('PLAYER_STATUS_MANAGE','Change player account status');
INSERT INTO role_permissions(role_id,permission_id)
 SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key='PLAYER_REGISTRATION_READ'
 WHERE r.role_key IN ('SUPER_ADMIN','COMPLIANCE_OFFICER');
INSERT INTO role_permissions(role_id,permission_id)
 SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key='PLAYER_STATUS_MANAGE'
 WHERE r.role_key IN ('SUPER_ADMIN','COMPLIANCE_OFFICER');

DELIMITER $$
CREATE TRIGGER trg_identity_decisions_no_update BEFORE UPDATE ON identity_verification_decisions FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Identity decisions are immutable'; END$$
CREATE TRIGGER trg_identity_decisions_no_delete BEFORE DELETE ON identity_verification_decisions FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Identity decisions are retained'; END$$
DELIMITER ;
