ALTER TABLE responsible_gambling_limits
  MODIFY currency_code CHAR(3) NULL;

CREATE TABLE responsible_gambling_restrictions (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id BIGINT NOT NULL,
  restriction_type VARCHAR(24) NOT NULL,
  reason_code VARCHAR(64) NOT NULL,
  starts_at_utc DATETIME(6) NOT NULL,
  ends_at_utc DATETIME(6),
  created_by_user_id BIGINT NOT NULL,
  created_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE RESTRICT,
  FOREIGN KEY(created_by_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  CONSTRAINT ck_rg_restriction_type CHECK(restriction_type IN ('COOLING_OFF','TEMPORARY')),
  CONSTRAINT ck_rg_restriction_period CHECK(ends_at_utc IS NULL OR ends_at_utc>starts_at_utc),
  INDEX ix_rg_restrictions_active(user_id,restriction_type,starts_at_utc,ends_at_utc)
) ENGINE=InnoDB;

CREATE TABLE responsible_gambling_limit_change_requests (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id BIGINT NOT NULL,
  limit_type VARCHAR(24) NOT NULL,
  period_type VARCHAR(16) NOT NULL,
  current_amount DECIMAL(19,4),
  requested_amount DECIMAL(19,4) NOT NULL,
  currency_code CHAR(3),
  status VARCHAR(16) NOT NULL,
  requested_at_utc DATETIME(6) NOT NULL,
  effective_at_utc DATETIME(6) NOT NULL,
  applied_at_utc DATETIME(6),
  FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE RESTRICT,
  FOREIGN KEY(currency_code) REFERENCES currencies(code) ON DELETE RESTRICT,
  CONSTRAINT ck_rg_limit_change_status CHECK(status IN ('SCHEDULED','APPLIED','CANCELLED')),
  CONSTRAINT ck_rg_limit_change_amount CHECK(requested_amount>0 AND (current_amount IS NULL OR current_amount>0)),
  INDEX ix_rg_limit_changes_pending(user_id,status,effective_at_utc)
) ENGINE=InnoDB;

CREATE TABLE responsible_gambling_support_resources (
  resource_key VARCHAR(64) PRIMARY KEY,
  country_code CHAR(2) NOT NULL,
  language_code VARCHAR(12) NOT NULL,
  title VARCHAR(160) NOT NULL,
  description VARCHAR(255) NOT NULL,
  internal_path VARCHAR(160) NOT NULL,
  active BOOLEAN NOT NULL DEFAULT TRUE,
  FOREIGN KEY(country_code) REFERENCES countries(country_code) ON DELETE RESTRICT
) ENGINE=InnoDB;

INSERT INTO responsible_gambling_support_resources(resource_key,country_code,language_code,title,description,internal_path,active) VALUES
 ('ET_HELP_CENTER_EN','ET','en','Sunset Bet Help Center','Contact player support for account and safer-gambling assistance.','/help',TRUE),
 ('ET_SAFER_PLAY_EN','ET','en','Safer gambling settings','Review limits, cooling-off, self-exclusion and account options.','/profile/responsible-gambling',TRUE),
 ('ET_HELP_CENTER_AM','ET','am','የSunset Bet የእገዛ ማዕከል','ለመለያ እና ለኃላፊነት ያለው ጨዋታ ድጋፍ ያግኙ።','/help',TRUE),
 ('ET_SAFER_PLAY_AM','ET','am','ደህንነቱ የተጠበቀ ጨዋታ','ገደቦችን፣ የማቀዝቀዣ ጊዜን፣ ራስን ከጨዋታ ማግለልን ይገምግሙ።','/profile/responsible-gambling',TRUE);

INSERT INTO permissions(permission_key,description) VALUES
 ('RESPONSIBLE_GAMBLING_READ','View privacy-limited responsible gambling operations'),
 ('RESPONSIBLE_GAMBLING_MANAGE','Apply auditable temporary responsible gambling restrictions');
INSERT INTO role_permissions(role_id,permission_id)
 SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key IN ('RESPONSIBLE_GAMBLING_READ','RESPONSIBLE_GAMBLING_MANAGE')
 WHERE r.role_key IN ('SUPER_ADMIN','COMPLIANCE_OFFICER','RISK_MANAGER');

DELIMITER $$
CREATE TRIGGER trg_rg_limit_changes_no_delete BEFORE DELETE ON responsible_gambling_limit_change_requests FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Responsible gambling limit history is retained'; END$$
CREATE TRIGGER trg_rg_restricted_promo_cancel BEFORE INSERT ON notification_outbox FOR EACH ROW
BEGIN
  IF NEW.user_id IS NOT NULL
     AND (NEW.channel='MARKETING' OR NEW.template_key LIKE 'PROMO%' OR NEW.template_key LIKE 'MARKETING%')
     AND (
       EXISTS(SELECT 1 FROM customer_profiles p WHERE p.user_id=NEW.user_id AND p.player_status IN ('SELF_EXCLUDED','SUSPENDED','BLOCKED','CLOSED'))
       OR EXISTS(SELECT 1 FROM self_exclusions x WHERE x.user_id=NEW.user_id AND x.status='ACTIVE' AND x.starts_at_utc<=UTC_TIMESTAMP(6) AND (x.ends_at_utc IS NULL OR x.ends_at_utc>UTC_TIMESTAMP(6)))
       OR EXISTS(SELECT 1 FROM responsible_gambling_restrictions r WHERE r.user_id=NEW.user_id AND r.starts_at_utc<=UTC_TIMESTAMP(6) AND (r.ends_at_utc IS NULL OR r.ends_at_utc>UTC_TIMESTAMP(6)))
     ) THEN SET NEW.status='CANCELLED';
  END IF;
END$$
DELIMITER ;
