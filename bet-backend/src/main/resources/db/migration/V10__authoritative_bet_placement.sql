ALTER TABLE betting_markets ADD COLUMN betting_cutoff_at_utc DATETIME(6);
-- NULL means use the current scheduled start, so rescheduling automatically moves the cutoff.
CREATE INDEX ix_market_betting_cutoff ON betting_markets(status,betting_cutoff_at_utc);

ALTER TABLE bet_placements
  ADD COLUMN receipt_id CHAR(36),
  ADD COLUMN potential_net_winnings DECIMAL(19,4);
UPDATE bet_placements SET receipt_id=UUID(),potential_net_winnings=potential_payout-stake WHERE receipt_id IS NULL;
ALTER TABLE bet_placements
  MODIFY receipt_id CHAR(36) NOT NULL,
  MODIFY potential_net_winnings DECIMAL(19,4) NOT NULL,
  ADD UNIQUE KEY uq_bet_placement_receipt(receipt_id);

CREATE TABLE betting_risk_controls (
  id TINYINT PRIMARY KEY,
  maximum_player_liability DECIMAL(19,4) NOT NULL,
  maximum_event_liability DECIMAL(19,4) NOT NULL,
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  version BIGINT NOT NULL DEFAULT 0,
  updated_by BIGINT,
  updated_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(updated_by) REFERENCES users(id) ON DELETE RESTRICT,
  CONSTRAINT ck_risk_controls_singleton CHECK(id=1),
  CONSTRAINT ck_risk_controls_amounts CHECK(maximum_player_liability>0 AND maximum_event_liability>0)
) ENGINE=InnoDB;
INSERT INTO betting_risk_controls(id,maximum_player_liability,maximum_event_liability,updated_at_utc)
VALUES(1,200000.00,1000000.00,UTC_TIMESTAMP(6));

CREATE TABLE bet_placement_outbox (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  event_id CHAR(36) NOT NULL UNIQUE,
  placement_id BIGINT NOT NULL,
  event_type VARCHAR(60) NOT NULL,
  payload JSON NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  attempts INT NOT NULL DEFAULT 0,
  available_at_utc DATETIME(6) NOT NULL,
  created_at_utc DATETIME(6) NOT NULL,
  published_at_utc DATETIME(6),
  FOREIGN KEY(placement_id) REFERENCES bet_placements(id) ON DELETE RESTRICT,
  CONSTRAINT ck_bet_outbox_status CHECK(status IN ('PENDING','PROCESSING','PUBLISHED','FAILED')),
  INDEX ix_bet_outbox_due(status,available_at_utc,id),
  INDEX ix_bet_outbox_placement(placement_id)
) ENGINE=InnoDB;

INSERT INTO permissions(permission_key,description) VALUES
 ('BET_RISK_LIMITS_MANAGE','Configure player and event liability exposure limits');
INSERT INTO role_permissions(role_id,permission_id)
 SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key='BET_RISK_LIMITS_MANAGE'
 WHERE r.role_key IN ('SUPER_ADMIN','ADMIN','RISK_MANAGER');

-- Keep the database-level guard aligned with the service-level event cutoff.
DROP TRIGGER trg_bet_selection_current_odds;
DELIMITER $$
CREATE TRIGGER trg_bet_selection_current_odds BEFORE INSERT ON bet_selections FOR EACH ROW
BEGIN
  DECLARE current_price DECIMAL(12,5);
  DECLARE current_version BIGINT;
  DECLARE expiry DATETIME(6);
  DECLARE market_state VARCHAR(24);
  DECLARE outcome_state VARCHAR(20);
  DECLARE cutoff_at DATETIME(6);
  DECLARE quoted_price DECIMAL(12,5);
  DECLARE confirmed_change BOOLEAN DEFAULT FALSE;
  SELECT c.decimal_odds,c.source_version,c.expires_at_utc,m.status,o.status,COALESCE(m.betting_cutoff_at_utc,e.scheduled_at_utc)
    INTO current_price,current_version,expiry,market_state,outcome_state,cutoff_at
    FROM market_outcomes o JOIN betting_markets m ON m.id=o.market_id JOIN sports_events e ON e.id=m.event_id
    LEFT JOIN odds_current c ON c.outcome_id=o.id WHERE o.id=NEW.outcome_id;
  IF current_price IS NULL OR current_version<>NEW.odds_version_snapshot OR
     current_price<>NEW.odds_at_placement OR expiry IS NULL OR expiry<=UTC_TIMESTAMP(6) OR
     market_state<>'OPEN' OR outcome_state<>'ACTIVE' OR cutoff_at<=UTC_TIMESTAMP(6)
  THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Bet selection must use current odds before market cutoff'; END IF;
  SELECT i.quoted_odds,p.accepted_changed_odds INTO quoted_price,confirmed_change
    FROM bet_placements p JOIN bet_slips s ON s.id=p.slip_id
    JOIN bet_slip_items i ON i.slip_id=s.id AND i.outcome_id=NEW.outcome_id
    WHERE p.id=NEW.placement_id;
  IF quoted_price IS NULL OR (quoted_price<>current_price AND confirmed_change<>TRUE)
  THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Changed quoted odds require explicit player confirmation'; END IF;
END$$
DELIMITER ;

DELIMITER $$
CREATE TRIGGER trg_bet_outbox_no_update_published BEFORE UPDATE ON bet_placement_outbox FOR EACH ROW
BEGIN
  IF OLD.status='PUBLISHED' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Published placement events are immutable'; END IF;
END$$
CREATE TRIGGER trg_bet_outbox_no_delete BEFORE DELETE ON bet_placement_outbox FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Placement outbox records are retained'; END$$
CREATE TRIGGER trg_bet_placement_no_delete BEFORE DELETE ON bet_placements FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Accepted bet placements are retained'; END$$
CREATE TRIGGER trg_bet_placement_core_immutable BEFORE UPDATE ON bet_placements FOR EACH ROW
BEGIN
  IF NEW.slip_id<>OLD.slip_id OR NEW.user_id<>OLD.user_id OR NEW.currency_code<>OLD.currency_code OR
     NEW.stake<>OLD.stake OR NEW.potential_payout<>OLD.potential_payout OR NEW.potential_net_winnings<>OLD.potential_net_winnings OR
     NEW.receipt_id<>OLD.receipt_id OR NEW.idempotency_key<>OLD.idempotency_key OR NEW.request_hash<>OLD.request_hash OR
     NEW.placed_at_utc<>OLD.placed_at_utc OR NEW.accepted_changed_odds<>OLD.accepted_changed_odds
  THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Accepted bet terms are immutable'; END IF;
  IF NEW.status<>OLD.status AND NOT (
    (OLD.status='ACCEPTED' AND NEW.status IN ('PENDING_SETTLEMENT','SETTLED','VOIDED')) OR
    (OLD.status='PENDING_SETTLEMENT' AND NEW.status IN ('SETTLED','VOIDED'))
  ) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Invalid bet placement lifecycle transition'; END IF;
END$$
CREATE TRIGGER trg_bet_selections_no_update BEFORE UPDATE ON bet_selections FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Accepted bet selections are immutable'; END$$
CREATE TRIGGER trg_bet_selections_no_delete BEFORE DELETE ON bet_selections FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Accepted bet selections are retained'; END$$
DELIMITER ;
