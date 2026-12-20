-- Liability caps and a transactional guard serialize all bet acceptance exposure checks.
ALTER TABLE betting_risk_controls
  ADD COLUMN maximum_market_liability DECIMAL(19,4) NOT NULL DEFAULT 500000.0000,
  ADD COLUMN maximum_operator_liability DECIMAL(19,4) NOT NULL DEFAULT 5000000.0000,
  ADD CONSTRAINT ck_risk_control_market_operator CHECK(maximum_market_liability>0 AND maximum_operator_liability>0);

CREATE TABLE trading_exposure_guard (
  id TINYINT PRIMARY KEY,
  CONSTRAINT ck_trading_exposure_guard_singleton CHECK(id=1)
) ENGINE=InnoDB;
INSERT INTO trading_exposure_guard(id) VALUES(1);

CREATE INDEX ix_bet_placement_status_currency_time ON bet_placements(status,currency_code,placed_at_utc);
CREATE INDEX ix_bet_selection_market_placement ON bet_selections(market_id,placement_id);

INSERT INTO permissions(permission_key,description) VALUES
 ('TRADING_EXPOSURE_READ','View trading liability and provider freshness'),
 ('TRADING_MARKET_SUSPEND','Suspend betting markets for trading safety');
INSERT INTO role_permissions(role_id,permission_id)
 SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key IN ('TRADING_EXPOSURE_READ','TRADING_MARKET_SUSPEND')
 WHERE r.role_key IN ('SUPER_ADMIN','ADMIN','TRADER','RISK_MANAGER');
