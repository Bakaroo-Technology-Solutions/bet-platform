CREATE TABLE market_type_definitions (
  market_type VARCHAR(40) PRIMARY KEY,
  sport_id BIGINT NOT NULL,
  display_name VARCHAR(100) NOT NULL,
  description VARCHAR(500) NOT NULL,
  outcome_schema JSON NOT NULL,
  supports_line BOOLEAN NOT NULL DEFAULT FALSE,
  supports_match_period BOOLEAN NOT NULL DEFAULT FALSE,
  active BOOLEAN NOT NULL DEFAULT TRUE,
  version BIGINT NOT NULL DEFAULT 0,
  created_at_utc DATETIME(6) NOT NULL,
  updated_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(sport_id) REFERENCES sports(id) ON DELETE RESTRICT
) ENGINE=InnoDB;

INSERT INTO market_type_definitions(market_type,sport_id,display_name,description,outcome_schema,supports_line,supports_match_period,created_at_utc,updated_at_utc)
SELECT definitions.market_type,s.id,definitions.display_name,definitions.description,definitions.outcome_schema,definitions.supports_line,definitions.supports_match_period,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)
FROM sports s JOIN (
  SELECT 'FULL_TIME_RESULT' market_type,'Full-time result (1X2)' display_name,'Home win, draw, or away win after regulation time including stoppage time; extra time and penalties excluded.' description,JSON_ARRAY('HOME','DRAW','AWAY') outcome_schema,FALSE supports_line,TRUE supports_match_period UNION ALL
  SELECT 'DOUBLE_CHANCE','Double chance','One of the selected two full-time result outcomes.','["1X","12","X2"]',FALSE,FALSE UNION ALL
  SELECT 'BOTH_TEAMS_TO_SCORE','Both teams to score','Whether both teams score at least one regulation-time goal.','["YES","NO"]',FALSE,FALSE UNION ALL
  SELECT 'TOTAL_GOALS','Over/under total goals','Compare total regulation-time goals against the configured line.','["OVER","UNDER"]',TRUE,FALSE UNION ALL
  SELECT 'DRAW_NO_BET','Draw no bet','Home or away win; a regulation-time draw voids the selection.','["HOME","AWAY"]',FALSE,FALSE UNION ALL
  SELECT 'HALF_TIME_RESULT','Half-time result','Home, draw, or away at the end of the first half including first-half stoppage time.','["HOME","DRAW","AWAY"]',FALSE,TRUE UNION ALL
  SELECT 'ASIAN_HANDICAP','Asian handicap','Apply the configured home handicap to regulation-time goals; quarter lines split stake equally.','["HOME","AWAY"]',TRUE,FALSE UNION ALL
  SELECT 'CORRECT_SCORE','Correct score','Exact home-away regulation-time score.','["0-0","1-0","0-1","1-1"]',FALSE,FALSE
) definitions ON definitions.market_type IS NOT NULL
WHERE s.sport_key='football';

UPDATE betting_markets SET status='OPEN' WHERE status='ACTIVE';

ALTER TABLE betting_markets
  MODIFY status VARCHAR(24) NOT NULL DEFAULT 'CLOSED',
  ADD COLUMN line_value DECIMAL(7,3),
  ADD COLUMN match_period VARCHAR(20) NOT NULL DEFAULT 'FULL_TIME',
  ADD COLUMN scoring_scope VARCHAR(30) NOT NULL DEFAULT 'REGULATION_TIME',
  ADD COLUMN current_rule_version INT,
  ADD CONSTRAINT fk_market_definition FOREIGN KEY(market_type) REFERENCES market_type_definitions(market_type) ON DELETE RESTRICT,
  ADD CONSTRAINT ck_market_status CHECK(status IN ('OPEN','SUSPENDED','CLOSED','SETTLED','VOIDED')),
  ADD CONSTRAINT ck_market_period CHECK(match_period IN ('FULL_TIME','FIRST_HALF')),
  ADD CONSTRAINT ck_market_scoring_scope CHECK(scoring_scope IN ('REGULATION_TIME','INCLUDING_EXTRA_TIME')),
  ADD CONSTRAINT ck_market_line_range CHECK(line_value IS NULL OR line_value BETWEEN -30 AND 30),
  ADD CONSTRAINT ck_market_line_type CHECK((market_type IN ('TOTAL_GOALS','ASIAN_HANDICAP') AND line_value IS NOT NULL) OR (market_type NOT IN ('TOTAL_GOALS','ASIAN_HANDICAP') AND line_value IS NULL)),
  ADD CONSTRAINT ck_market_period_type CHECK((market_type='HALF_TIME_RESULT' AND match_period='FIRST_HALF') OR (market_type<>'HALF_TIME_RESULT' AND match_period='FULL_TIME'));

CREATE TABLE market_settlement_rules (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  market_id BIGINT NOT NULL,
  rule_version INT NOT NULL,
  scoring_scope VARCHAR(30) NOT NULL,
  match_period VARCHAR(20) NOT NULL,
  cancellation_rule VARCHAR(50) NOT NULL,
  settlement_conditions JSON NOT NULL,
  created_by BIGINT,
  created_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(market_id) REFERENCES betting_markets(id) ON DELETE RESTRICT,
  FOREIGN KEY(created_by) REFERENCES users(id) ON DELETE RESTRICT,
  CONSTRAINT ck_market_rule_version CHECK(rule_version>0),
  CONSTRAINT ck_market_rule_scope CHECK(scoring_scope IN ('REGULATION_TIME','INCLUDING_EXTRA_TIME')),
  CONSTRAINT ck_market_rule_period CHECK(match_period IN ('FULL_TIME','FIRST_HALF')),
  CONSTRAINT ck_market_cancel_rule CHECK(cancellation_rule IN ('VOID_IF_CANCELLED','VOID_IF_ABANDONED_UNLESS_OFFICIAL','VOID_IF_NOT_STARTED')),
  UNIQUE(market_id,rule_version),
  INDEX ix_market_rules_market_created(market_id,created_at_utc)
) ENGINE=InnoDB;

INSERT INTO market_settlement_rules(market_id,rule_version,scoring_scope,match_period,cancellation_rule,settlement_conditions,created_at_utc)
SELECT id,1,scoring_scope,match_period,'VOID_IF_ABANDONED_UNLESS_OFFICIAL',
  JSON_OBJECT('algorithm',CASE market_type
    WHEN 'FULL_TIME_RESULT' THEN 'FOOTBALL_1X2'
    WHEN 'DOUBLE_CHANCE' THEN 'FOOTBALL_DOUBLE_CHANCE'
    WHEN 'BOTH_TEAMS_TO_SCORE' THEN 'FOOTBALL_BTTS'
    WHEN 'TOTAL_GOALS' THEN 'FOOTBALL_TOTAL_GOALS'
    WHEN 'DRAW_NO_BET' THEN 'FOOTBALL_DRAW_NO_BET'
    WHEN 'HALF_TIME_RESULT' THEN 'FOOTBALL_HALF_TIME_1X2'
    WHEN 'ASIAN_HANDICAP' THEN 'FOOTBALL_ASIAN_HANDICAP'
    WHEN 'CORRECT_SCORE' THEN 'FOOTBALL_CORRECT_SCORE'
  END,'line',line_value,'officialResultRequired',TRUE),UTC_TIMESTAMP(6)
FROM betting_markets;

UPDATE betting_markets SET current_rule_version=1;

ALTER TABLE betting_markets
  ADD UNIQUE KEY uq_market_current_rule(id,current_rule_version),
  ADD CONSTRAINT fk_market_current_rule FOREIGN KEY(id,current_rule_version) REFERENCES market_settlement_rules(market_id,rule_version) ON DELETE RESTRICT;

ALTER TABLE bet_selections
  ADD COLUMN market_id BIGINT,
  ADD COLUMN settlement_rule_version_snapshot INT,
  ADD COLUMN settlement_rule_snapshot JSON;
UPDATE bet_selections bs
JOIN market_outcomes mo ON mo.id=bs.outcome_id
JOIN betting_markets bm ON bm.id=mo.market_id
JOIN market_settlement_rules sr ON sr.market_id=bm.id AND sr.rule_version=bm.current_rule_version
SET bs.market_id=bm.id,bs.settlement_rule_version_snapshot=sr.rule_version,
    bs.settlement_rule_snapshot=JSON_OBJECT('ruleVersion',sr.rule_version,'scoringScope',sr.scoring_scope,'matchPeriod',sr.match_period,'cancellationRule',sr.cancellation_rule,'conditions',sr.settlement_conditions);
ALTER TABLE bet_selections
  MODIFY market_id BIGINT NOT NULL,
  MODIFY settlement_rule_version_snapshot INT NOT NULL,
  MODIFY settlement_rule_snapshot JSON NOT NULL,
  ADD CONSTRAINT fk_selection_market FOREIGN KEY(market_id) REFERENCES betting_markets(id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_selection_rule_snapshot FOREIGN KEY(market_id,settlement_rule_version_snapshot) REFERENCES market_settlement_rules(market_id,rule_version) ON DELETE RESTRICT,
  ADD INDEX ix_selection_market_rule(market_id,settlement_rule_version_snapshot);

DELIMITER $$
CREATE TRIGGER trg_market_rule_append_only_update BEFORE UPDATE ON market_settlement_rules FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Settlement rules are immutable; append a new version'; END$$
CREATE TRIGGER trg_market_rule_append_only_delete BEFORE DELETE ON market_settlement_rules FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Settlement rules are retained'; END$$
CREATE TRIGGER trg_market_rule_sequence BEFORE INSERT ON market_settlement_rules FOR EACH ROW
BEGIN
  DECLARE latest_version INT DEFAULT 0;
  SELECT COALESCE(MAX(rule_version),0) INTO latest_version FROM market_settlement_rules WHERE market_id=NEW.market_id;
  IF NEW.rule_version<>latest_version+1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Settlement rule versions must be sequential'; END IF;
END$$
CREATE TRIGGER trg_market_lifecycle BEFORE UPDATE ON betting_markets FOR EACH ROW
BEGIN
  DECLARE rule_scope VARCHAR(30);
  DECLARE rule_period VARCHAR(20);
  IF NEW.market_type<>OLD.market_type OR NOT (NEW.line_value <=> OLD.line_value)
  THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Market type and line are immutable; create a new market instance'; END IF;
  IF NEW.status<>OLD.status AND NOT (
    (OLD.status='OPEN' AND NEW.status IN ('SUSPENDED','CLOSED','SETTLED','VOIDED')) OR
    (OLD.status='SUSPENDED' AND NEW.status IN ('OPEN','CLOSED','SETTLED','VOIDED')) OR
    (OLD.status='CLOSED' AND NEW.status IN ('OPEN','SUSPENDED','SETTLED','VOIDED'))
  ) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Invalid market lifecycle transition'; END IF;
  IF NEW.current_rule_version<OLD.current_rule_version THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Market rule version cannot decrease'; END IF;
  IF NEW.current_rule_version IS NOT NULL AND NEW.current_rule_version<>OLD.current_rule_version THEN
    SELECT scoring_scope,match_period INTO rule_scope,rule_period FROM market_settlement_rules WHERE market_id=NEW.id AND rule_version=NEW.current_rule_version;
    IF rule_scope IS NULL OR rule_scope<>NEW.scoring_scope OR rule_period<>NEW.match_period
    THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Market configuration must match its current settlement rule'; END IF;
  END IF;
END$$
CREATE TRIGGER trg_market_outcome_insert BEFORE INSERT ON market_outcomes FOR EACH ROW
BEGIN
  DECLARE market_state VARCHAR(24);
  DECLARE market_kind VARCHAR(40);
  SELECT status,market_type INTO market_state,market_kind FROM betting_markets WHERE id=NEW.market_id;
  IF market_state<>'CLOSED' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Outcomes can only be added to a closed market'; END IF;
  IF market_state IN ('SETTLED','VOIDED') THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Cannot add outcomes to a terminal market'; END IF;
  IF (market_kind IN ('FULL_TIME_RESULT','HALF_TIME_RESULT') AND NEW.outcome_key NOT IN ('HOME','DRAW','AWAY')) OR
     (market_kind='DOUBLE_CHANCE' AND NEW.outcome_key NOT IN ('1X','12','X2')) OR
     (market_kind='BOTH_TEAMS_TO_SCORE' AND NEW.outcome_key NOT IN ('YES','NO')) OR
     (market_kind='TOTAL_GOALS' AND NEW.outcome_key NOT IN ('OVER','UNDER')) OR
     (market_kind IN ('DRAW_NO_BET','ASIAN_HANDICAP') AND NEW.outcome_key NOT IN ('HOME','AWAY')) OR
     (market_kind='CORRECT_SCORE' AND NEW.outcome_key NOT REGEXP '^(0|[1-9][0-9]?)-(0|[1-9][0-9]?)$')
  THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Outcome key is invalid for this market type'; END IF;
END$$
CREATE TRIGGER trg_bet_selection_rule_snapshot BEFORE INSERT ON bet_selections FOR EACH ROW
BEGIN
  DECLARE actual_market_id BIGINT;
  DECLARE actual_version INT;
  DECLARE actual_scope VARCHAR(30);
  DECLARE actual_period VARCHAR(20);
  DECLARE actual_cancel VARCHAR(50);
  DECLARE actual_conditions JSON;
  SELECT mo.market_id INTO actual_market_id FROM market_outcomes mo WHERE mo.id=NEW.outcome_id;
  SELECT bm.current_rule_version INTO actual_version FROM betting_markets bm WHERE bm.id=NEW.market_id;
  SELECT scoring_scope,match_period,cancellation_rule,settlement_conditions INTO actual_scope,actual_period,actual_cancel,actual_conditions
    FROM market_settlement_rules WHERE market_id=NEW.market_id AND rule_version=actual_version;
  IF NEW.market_id<>actual_market_id OR NEW.settlement_rule_version_snapshot<>actual_version OR
     NEW.settlement_rule_snapshot<>JSON_OBJECT('ruleVersion',actual_version,'scoringScope',actual_scope,'matchPeriod',actual_period,'cancellationRule',actual_cancel,'conditions',actual_conditions)
  THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Bet selection must snapshot the current settlement rule'; END IF;
END$$
CREATE TRIGGER trg_bet_selection_rule_snapshot_immutable BEFORE UPDATE ON bet_selections FOR EACH ROW
BEGIN
  IF NEW.market_id<>OLD.market_id OR NEW.settlement_rule_version_snapshot<>OLD.settlement_rule_version_snapshot OR NEW.settlement_rule_snapshot<>OLD.settlement_rule_snapshot
  THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Accepted bet settlement snapshots are immutable'; END IF;
END$$
DELIMITER ;

INSERT INTO permissions(permission_key,description) VALUES
 ('MARKET_RULES_MANAGE','Create markets and version settlement rules');
INSERT INTO role_permissions(role_id,permission_id)
  SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key='MARKET_RULES_MANAGE'
  WHERE r.role_key IN ('SUPER_ADMIN','ADMIN','TRADER');
