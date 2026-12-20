ALTER TABLE users
  ADD COLUMN failed_login_count INT NOT NULL DEFAULT 0,
  ADD COLUMN locked_until_utc DATETIME(6),
  ADD COLUMN suspended_at_utc DATETIME(6),
  ADD COLUMN password_changed_at_utc DATETIME(6),
  ADD COLUMN mfa_secret_ciphertext VARBINARY(512),
  ADD COLUMN mfa_enabled BOOLEAN NOT NULL DEFAULT FALSE,
  ADD COLUMN mfa_enrolled_at_utc DATETIME(6),
  ADD INDEX ix_users_lock_status(locked_until_utc,status);

CREATE TABLE auth_sessions (
  id CHAR(36) PRIMARY KEY,
  user_id BIGINT NOT NULL,
  device_name VARCHAR(120),
  user_agent VARCHAR(512),
  remote_address VARCHAR(64),
  mfa_verified BOOLEAN NOT NULL DEFAULT FALSE,
  created_at_utc DATETIME(6) NOT NULL,
  last_seen_at_utc DATETIME(6) NOT NULL,
  expires_at_utc DATETIME(6) NOT NULL,
  revoked_at_utc DATETIME(6),
  revoke_reason VARCHAR(40),
  version BIGINT NOT NULL DEFAULT 0,
  FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE RESTRICT,
  INDEX ix_auth_sessions_user_active(user_id,revoked_at_utc,expires_at_utc),
  INDEX ix_auth_sessions_expiry(expires_at_utc)
) ENGINE=InnoDB;

CREATE TABLE auth_refresh_tokens (
  id CHAR(36) PRIMARY KEY,
  session_id CHAR(36) NOT NULL,
  token_hash CHAR(64) NOT NULL UNIQUE,
  family_id CHAR(36) NOT NULL,
  issued_at_utc DATETIME(6) NOT NULL,
  expires_at_utc DATETIME(6) NOT NULL,
  consumed_at_utc DATETIME(6),
  revoked_at_utc DATETIME(6),
  replaced_by_id CHAR(36),
  FOREIGN KEY(session_id) REFERENCES auth_sessions(id) ON DELETE RESTRICT,
  FOREIGN KEY(replaced_by_id) REFERENCES auth_refresh_tokens(id) ON DELETE RESTRICT,
  INDEX ix_refresh_family(family_id),
  INDEX ix_refresh_session(session_id,expires_at_utc)
) ENGINE=InnoDB;

CREATE TABLE password_reset_tokens (
  id CHAR(36) PRIMARY KEY,
  user_id BIGINT NOT NULL,
  token_hash CHAR(64) NOT NULL UNIQUE,
  created_at_utc DATETIME(6) NOT NULL,
  expires_at_utc DATETIME(6) NOT NULL,
  consumed_at_utc DATETIME(6),
  FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE RESTRICT,
  INDEX ix_password_reset_user(user_id,expires_at_utc)
) ENGINE=InnoDB;

CREATE TABLE auth_rate_limits (
  bucket_key CHAR(64) PRIMARY KEY,
  attempt_count INT NOT NULL,
  window_started_at_utc DATETIME(6) NOT NULL,
  blocked_until_utc DATETIME(6),
  updated_at_utc DATETIME(6) NOT NULL,
  INDEX ix_auth_rate_blocked(blocked_until_utc)
) ENGINE=InnoDB;

CREATE TABLE security_audit_events (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id BIGINT,
  subject_key_hash CHAR(64),
  action_key VARCHAR(60) NOT NULL,
  outcome VARCHAR(20) NOT NULL,
  session_id CHAR(36),
  correlation_id VARCHAR(80),
  remote_address VARCHAR(64),
  safe_metadata JSON,
  occurred_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE RESTRICT,
  FOREIGN KEY(session_id) REFERENCES auth_sessions(id) ON DELETE RESTRICT,
  INDEX ix_security_audit_user_time(user_id,occurred_at_utc),
  INDEX ix_security_audit_subject_time(subject_key_hash,occurred_at_utc),
  INDEX ix_security_audit_action_time(action_key,occurred_at_utc)
) ENGINE=InnoDB;

-- Granular permissions are the authorization source. Roles only bundle these permissions.
INSERT INTO permissions(permission_key,description) VALUES
 ('AUTH_USERS_READ','View user accounts'),('AUTH_USERS_MANAGE','Suspend or unlock accounts'),('AUTH_ROLES_ASSIGN','Assign approved roles'),
 ('SPORTS_MANAGE','Manage sports and competitions'),('EVENTS_MANAGE','Manage sports events'),('MARKETS_MANAGE','Manage markets'),('ODDS_MANAGE','Manage odds'),
 ('BETTING_READ','Review bets'),('BETTING_SETTLE','Settle bets'),('RISK_MANAGE','Manage risk policy and decisions'),
 ('FINANCE_DEPOSIT_CREATE','Create deposit requests'),('FINANCE_WITHDRAWAL_CREATE','Create withdrawal requests'),('FINANCE_DEPOSIT_APPROVE','Approve deposits'),('FINANCE_WITHDRAWAL_APPROVE','Approve withdrawals'),('FINANCE_LEDGER_READ','Read financial ledger'),
 ('CUSTOMER_SUPPORT_READ','Read customer support information'),('CUSTOMER_SUPPORT_MANAGE','Manage support cases'),('COMPLIANCE_REVIEW','Review compliance records'),('AUDIT_READ','Read audit history'),('REPORTS_READ','Read reports'),('SYSTEM_SETTINGS_MANAGE','Manage non-secret system settings'),('NOTIFICATIONS_MANAGE','Manage notification configuration'),('PLAYER_SELF_SERVICE','Use player self-service'),('ADMIN_MFA_MANAGE','Manage administrator MFA');

INSERT INTO roles(role_key,description,created_at_utc) VALUES
 ('SUPER_ADMIN','Platform security administrator',UTC_TIMESTAMP(6)),('ADMIN','Administrative operator',UTC_TIMESTAMP(6)),
 ('SPORTS_MANAGER','Sports and competition manager',UTC_TIMESTAMP(6)),('TRADER','Market and odds trader',UTC_TIMESTAMP(6)),
 ('RISK_MANAGER','Risk operations manager',UTC_TIMESTAMP(6)),('FINANCE_MAKER','Finance request maker',UTC_TIMESTAMP(6)),
 ('FINANCE_CHECKER','Independent finance approver',UTC_TIMESTAMP(6)),('COMPLIANCE_OFFICER','Compliance reviewer',UTC_TIMESTAMP(6)),
 ('CUSTOMER_SUPPORT','Customer support operator',UTC_TIMESTAMP(6)),('AUDITOR','Read-only audit operator',UTC_TIMESTAMP(6)),('PLAYER','Player self-service user',UTC_TIMESTAMP(6));

INSERT INTO role_permissions(role_id,permission_id)
SELECT r.id,p.id FROM roles r CROSS JOIN permissions p
WHERE r.role_key='SUPER_ADMIN' AND p.permission_key NOT IN ('FINANCE_DEPOSIT_APPROVE','FINANCE_WITHDRAWAL_APPROVE');
INSERT INTO role_permissions(role_id,permission_id)
SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key IN ('AUTH_USERS_READ','AUTH_USERS_MANAGE','AUTH_ROLES_ASSIGN','SYSTEM_SETTINGS_MANAGE','REPORTS_READ','AUDIT_READ','NOTIFICATIONS_MANAGE')
WHERE r.role_key='ADMIN';
INSERT INTO role_permissions(role_id,permission_id) SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key IN ('SPORTS_MANAGE','EVENTS_MANAGE') WHERE r.role_key='SPORTS_MANAGER';
INSERT INTO role_permissions(role_id,permission_id) SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key IN ('MARKETS_MANAGE','ODDS_MANAGE','BETTING_READ') WHERE r.role_key='TRADER';
INSERT INTO role_permissions(role_id,permission_id) SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key IN ('RISK_MANAGE','BETTING_READ') WHERE r.role_key='RISK_MANAGER';
INSERT INTO role_permissions(role_id,permission_id) SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key IN ('FINANCE_DEPOSIT_CREATE','FINANCE_WITHDRAWAL_CREATE','FINANCE_LEDGER_READ') WHERE r.role_key='FINANCE_MAKER';
INSERT INTO role_permissions(role_id,permission_id) SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key IN ('FINANCE_DEPOSIT_APPROVE','FINANCE_WITHDRAWAL_APPROVE','FINANCE_LEDGER_READ') WHERE r.role_key='FINANCE_CHECKER';
INSERT INTO role_permissions(role_id,permission_id) SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key IN ('COMPLIANCE_REVIEW','AUDIT_READ','REPORTS_READ') WHERE r.role_key='COMPLIANCE_OFFICER';
INSERT INTO role_permissions(role_id,permission_id) SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key IN ('CUSTOMER_SUPPORT_READ','CUSTOMER_SUPPORT_MANAGE') WHERE r.role_key='CUSTOMER_SUPPORT';
INSERT INTO role_permissions(role_id,permission_id) SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key IN ('AUDIT_READ','REPORTS_READ','FINANCE_LEDGER_READ') WHERE r.role_key='AUDITOR';
INSERT INTO role_permissions(role_id,permission_id) SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key='PLAYER_SELF_SERVICE' WHERE r.role_key='PLAYER';

DELIMITER $$
CREATE TRIGGER trg_security_audit_no_update BEFORE UPDATE ON security_audit_events FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Security audit events are immutable'; END$$
CREATE TRIGGER trg_security_audit_no_delete BEFORE DELETE ON security_audit_events FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Security audit events are retained'; END$$
DELIMITER ;
