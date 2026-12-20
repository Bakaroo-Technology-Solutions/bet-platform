-- Server-owned betting controls. Defaults are deliberately conservative for simulated ETB.
CREATE TABLE betting_controls (
  id TINYINT PRIMARY KEY,
  minimum_stake DECIMAL(19,4) NOT NULL,
  maximum_stake DECIMAL(19,4) NOT NULL,
  maximum_selections SMALLINT NOT NULL,
  maximum_potential_return DECIMAL(19,4) NOT NULL,
  restrict_same_event_accumulators BOOLEAN NOT NULL DEFAULT TRUE,
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  version BIGINT NOT NULL DEFAULT 0,
  CONSTRAINT ck_betting_controls_singleton CHECK(id=1),
  CONSTRAINT ck_betting_controls_values CHECK(minimum_stake>0 AND maximum_stake>=minimum_stake AND maximum_selections BETWEEN 1 AND 50 AND maximum_potential_return>0)
) ENGINE=InnoDB;
INSERT INTO betting_controls(id,minimum_stake,maximum_stake,maximum_selections,maximum_potential_return)
VALUES(1,1.00,10000.00,20,1000000.00);

INSERT INTO permissions(permission_key,description) VALUES
 ('BET_SLIP_MANAGE','Manage own player bet slips'),('BET_PLACE','Place eligible player bets'),
 ('BETTING_LIMITS_MANAGE','Configure betting restrictions');
INSERT INTO role_permissions(role_id,permission_id)
 SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key IN ('BET_SLIP_MANAGE','BET_PLACE') WHERE r.role_key='PLAYER';
INSERT INTO role_permissions(role_id,permission_id)
 SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key='BETTING_LIMITS_MANAGE'
 WHERE r.role_key IN ('SUPER_ADMIN','ADMIN','RISK_MANAGER');

CREATE INDEX ix_bet_slips_user_status ON bet_slips(user_id,status,updated_at_utc);
CREATE INDEX ix_placements_user_status ON bet_placements(user_id,status,placed_at_utc);
