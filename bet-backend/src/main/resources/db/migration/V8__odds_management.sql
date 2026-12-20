-- Canonical decimal prices use five fractional digits. Prices/history remain distinct from
-- internal risk/trading data; source and actor fields are restricted to the admin domain.
ALTER TABLE odds_current
  ADD COLUMN source_kind VARCHAR(16) NOT NULL DEFAULT 'LEGACY',
  ADD COLUMN provider_key VARCHAR(80),
  ADD COLUMN provider_message_id VARCHAR(160),
  ADD COLUMN source_timestamp_utc DATETIME(6),
  ADD COLUMN expires_at_utc DATETIME(6),
  ADD COLUMN applied_margin DECIMAL(8,6) NOT NULL DEFAULT 0,
  ADD COLUMN changed_by BIGINT,
  ADD COLUMN change_reason VARCHAR(240),
  ADD CONSTRAINT fk_odds_current_actor FOREIGN KEY(changed_by) REFERENCES users(id) ON DELETE RESTRICT,
  ADD CONSTRAINT ck_odds_current_source CHECK(source_kind IN ('LEGACY','PROVIDER','MANUAL')),
  ADD CONSTRAINT ck_odds_current_margin CHECK(applied_margin BETWEEN 0 AND 0.500000),
  ADD INDEX ix_odds_expiration(expires_at_utc);

UPDATE odds_current SET expires_at_utc=DATE_ADD(updated_at_utc,INTERVAL 30 DAY) WHERE expires_at_utc IS NULL;

ALTER TABLE odds_history
  ADD COLUMN raw_decimal_odds DECIMAL(12,5),
  ADD COLUMN source_kind VARCHAR(16) NOT NULL DEFAULT 'LEGACY',
  ADD COLUMN provider_key VARCHAR(80),
  ADD COLUMN provider_message_id VARCHAR(160),
  ADD COLUMN source_timestamp_utc DATETIME(6),
  ADD COLUMN applied_margin DECIMAL(8,6) NOT NULL DEFAULT 0,
  ADD COLUMN changed_by BIGINT,
  ADD COLUMN change_reason VARCHAR(240),
  ADD COLUMN change_id CHAR(36),
  ADD COLUMN expires_at_utc DATETIME(6),
  ADD CONSTRAINT fk_odds_history_actor FOREIGN KEY(changed_by) REFERENCES users(id) ON DELETE RESTRICT,
  ADD CONSTRAINT ck_odds_history_source CHECK(source_kind IN ('LEGACY','PROVIDER','MANUAL')),
  ADD CONSTRAINT ck_odds_history_margin CHECK(applied_margin BETWEEN 0 AND 0.500000),
  ADD UNIQUE KEY uq_odds_history_provider_message(outcome_id,provider_key,provider_message_id),
  ADD UNIQUE KEY uq_odds_history_change_id(change_id);

CREATE TABLE market_odds_settings (
  market_id BIGINT PRIMARY KEY,
  target_margin DECIMAL(8,6) NOT NULL DEFAULT 0.050000,
  expiry_seconds INT NOT NULL DEFAULT 120,
  version BIGINT NOT NULL DEFAULT 0,
  updated_by BIGINT,
  updated_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(market_id) REFERENCES betting_markets(id) ON DELETE RESTRICT,
  FOREIGN KEY(updated_by) REFERENCES users(id) ON DELETE RESTRICT,
  CONSTRAINT ck_market_margin CHECK(target_margin BETWEEN 0 AND 0.500000),
  CONSTRAINT ck_market_odds_expiry CHECK(expiry_seconds BETWEEN 5 AND 86400)
) ENGINE=InnoDB;

INSERT INTO market_odds_settings(market_id,target_margin,expiry_seconds,updated_at_utc)
SELECT id,0.050000,120,UTC_TIMESTAMP(6) FROM betting_markets;

ALTER TABLE bet_selections
  ADD COLUMN odds_version_snapshot BIGINT NOT NULL DEFAULT 0,
  ADD CONSTRAINT ck_selection_odds_version CHECK(odds_version_snapshot>=0);

ALTER TABLE bet_placements
  ADD COLUMN accepted_changed_odds BOOLEAN NOT NULL DEFAULT FALSE;

DELIMITER $$
CREATE TRIGGER trg_bet_selection_current_odds BEFORE INSERT ON bet_selections FOR EACH ROW
BEGIN
  DECLARE current_price DECIMAL(12,5);
  DECLARE current_version BIGINT;
  DECLARE expiry DATETIME(6);
  DECLARE market_state VARCHAR(24);
  DECLARE outcome_state VARCHAR(20);
  DECLARE quoted_price DECIMAL(12,5);
  DECLARE confirmed_change BOOLEAN DEFAULT FALSE;
  SELECT c.decimal_odds,c.source_version,c.expires_at_utc,m.status,o.status
    INTO current_price,current_version,expiry,market_state,outcome_state
    FROM market_outcomes o
    JOIN betting_markets m ON m.id=o.market_id
    LEFT JOIN odds_current c ON c.outcome_id=o.id
    WHERE o.id=NEW.outcome_id;
  IF current_price IS NULL OR current_version<>NEW.odds_version_snapshot OR
     current_price<>NEW.odds_at_placement OR expiry IS NULL OR expiry<=UTC_TIMESTAMP(6) OR
     market_state<>'OPEN' OR outcome_state<>'ACTIVE'
  THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Bet selection must use current confirmed odds for an open market'; END IF;
  SELECT i.quoted_odds,p.accepted_changed_odds INTO quoted_price,confirmed_change
    FROM bet_placements p JOIN bet_slips s ON s.id=p.slip_id
    JOIN bet_slip_items i ON i.slip_id=s.id AND i.outcome_id=NEW.outcome_id
    WHERE p.id=NEW.placement_id;
  IF quoted_price IS NULL OR (quoted_price<>current_price AND confirmed_change<>TRUE)
  THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Changed quoted odds require explicit player confirmation'; END IF;
END$$
CREATE TRIGGER trg_bet_placement_confirmation_immutable BEFORE UPDATE ON bet_placements FOR EACH ROW
BEGIN
  IF NEW.accepted_changed_odds<>OLD.accepted_changed_odds AND EXISTS(SELECT 1 FROM bet_selections WHERE placement_id=OLD.id)
  THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Odds confirmation cannot change after bet acceptance'; END IF;
END$$
DELIMITER ;

-- Price history has been append-only since V1; this migration gives every new change full lineage.
