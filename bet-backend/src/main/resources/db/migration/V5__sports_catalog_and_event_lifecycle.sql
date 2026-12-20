CREATE TABLE countries (
  country_code CHAR(2) PRIMARY KEY,
  name VARCHAR(120) NOT NULL,
  active BOOLEAN NOT NULL DEFAULT TRUE,
  version BIGINT NOT NULL DEFAULT 0,
  created_at_utc DATETIME(6) NOT NULL
) ENGINE=InnoDB;
INSERT INTO countries(country_code,name,active,created_at_utc)
  SELECT DISTINCT country_code,country_code,TRUE,UTC_TIMESTAMP(6) FROM competitions WHERE country_code IS NOT NULL;
INSERT INTO countries(country_code,name,active,created_at_utc)
  VALUES ('ET','Ethiopia',TRUE,UTC_TIMESTAMP(6)) ON DUPLICATE KEY UPDATE name='Ethiopia',active=TRUE;

CREATE TABLE leagues (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  sport_id BIGINT NOT NULL,
  country_code CHAR(2) NOT NULL,
  league_key VARCHAR(100) NOT NULL UNIQUE,
  name VARCHAR(180) NOT NULL,
  active BOOLEAN NOT NULL DEFAULT TRUE,
  version BIGINT NOT NULL DEFAULT 0,
  created_at_utc DATETIME(6) NOT NULL,
  updated_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(sport_id) REFERENCES sports(id) ON DELETE RESTRICT,
  FOREIGN KEY(country_code) REFERENCES countries(country_code) ON DELETE RESTRICT,
  UNIQUE(sport_id,country_code,name),
  INDEX ix_leagues_sport_country(sport_id,country_code,active)
) ENGINE=InnoDB;

CREATE TABLE seasons (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  league_id BIGINT NOT NULL,
  season_key VARCHAR(100) NOT NULL,
  name VARCHAR(120) NOT NULL,
  starts_on DATE NOT NULL,
  ends_on DATE NOT NULL,
  status VARCHAR(20) NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  created_at_utc DATETIME(6) NOT NULL,
  updated_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(league_id) REFERENCES leagues(id) ON DELETE RESTRICT,
  CONSTRAINT ck_season_dates CHECK(ends_on>=starts_on),
  CONSTRAINT ck_season_status CHECK(status IN ('PLANNED','ACTIVE','COMPLETED','CANCELLED')),
  UNIQUE(league_id,season_key), INDEX ix_seasons_status_dates(status,starts_on,ends_on)
) ENGINE=InnoDB;

ALTER TABLE competitions
  ADD COLUMN league_id BIGINT,
  ADD COLUMN season_id BIGINT,
  ADD COLUMN external_key_hint VARCHAR(140),
  ADD CONSTRAINT fk_competitions_country FOREIGN KEY(country_code) REFERENCES countries(country_code) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_competitions_league FOREIGN KEY(league_id) REFERENCES leagues(id) ON DELETE RESTRICT,
  ADD CONSTRAINT fk_competitions_season FOREIGN KEY(season_id) REFERENCES seasons(id) ON DELETE RESTRICT,
  ADD INDEX ix_competitions_league_season(league_id,season_id,status);

CREATE TABLE teams (
  participant_id BIGINT PRIMARY KEY,
  country_code CHAR(2) NOT NULL,
  short_name VARCHAR(40),
  founded_year SMALLINT UNSIGNED,
  version BIGINT NOT NULL DEFAULT 0,
  created_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(participant_id) REFERENCES participants(id) ON DELETE RESTRICT,
  FOREIGN KEY(country_code) REFERENCES countries(country_code) ON DELETE RESTRICT,
  CONSTRAINT ck_team_founded_year CHECK(founded_year IS NULL OR founded_year BETWEEN 1800 AND 2200),
  INDEX ix_teams_country(country_code)
) ENGINE=InnoDB;
ALTER TABLE participants ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

ALTER TABLE sports_events DROP CHECK ck_event_status;
UPDATE sports_events SET status='FINISHED' WHERE status='COMPLETED';
ALTER TABLE sports_events
  ADD CONSTRAINT ck_event_status CHECK(status IN ('SCHEDULED','LIVE','SUSPENDED','POSTPONED','CANCELLED','ABANDONED','FINISHED')),
  ADD UNIQUE KEY uq_event_fixture_dedup(competition_id,home_participant_id,away_participant_id,scheduled_at_utc);

CREATE TABLE event_external_identifiers (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  event_id BIGINT NOT NULL,
  provider_key VARCHAR(80) NOT NULL,
  external_id VARCHAR(180) NOT NULL,
  created_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(event_id) REFERENCES sports_events(id) ON DELETE RESTRICT,
  UNIQUE(provider_key,external_id), UNIQUE(event_id,provider_key),
  INDEX ix_event_external_event(event_id)
) ENGINE=InnoDB;
CREATE TABLE competition_external_identifiers (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  competition_id BIGINT NOT NULL,
  provider_key VARCHAR(80) NOT NULL,
  external_id VARCHAR(180) NOT NULL,
  created_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(competition_id) REFERENCES competitions(id) ON DELETE RESTRICT,
  UNIQUE(provider_key,external_id), UNIQUE(competition_id,provider_key)
) ENGINE=InnoDB;
CREATE TABLE participant_external_identifiers (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  participant_id BIGINT NOT NULL,
  provider_key VARCHAR(80) NOT NULL,
  external_id VARCHAR(180) NOT NULL,
  created_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(participant_id) REFERENCES participants(id) ON DELETE RESTRICT,
  UNIQUE(provider_key,external_id), UNIQUE(participant_id,provider_key)
) ENGINE=InnoDB;

CREATE TABLE sports_event_results (
  event_id BIGINT PRIMARY KEY,
  home_score DECIMAL(9,2) NOT NULL,
  away_score DECIMAL(9,2) NOT NULL,
  result_status VARCHAR(16) NOT NULL,
  recorded_by BIGINT,
  recorded_at_utc DATETIME(6) NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  FOREIGN KEY(event_id) REFERENCES sports_events(id) ON DELETE RESTRICT,
  FOREIGN KEY(recorded_by) REFERENCES users(id) ON DELETE RESTRICT,
  CONSTRAINT ck_event_scores_nonnegative CHECK(home_score>=0 AND away_score>=0),
  CONSTRAINT ck_event_result_status CHECK(result_status IN ('PROVISIONAL','OFFICIAL'))
) ENGINE=InnoDB;
CREATE TABLE sports_event_status_history (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  event_id BIGINT NOT NULL,
  from_status VARCHAR(24) NOT NULL,
  to_status VARCHAR(24) NOT NULL,
  reason_code VARCHAR(64) NOT NULL,
  actor_user_id BIGINT,
  occurred_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(event_id) REFERENCES sports_events(id) ON DELETE RESTRICT,
  FOREIGN KEY(actor_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  INDEX ix_event_status_history(event_id,occurred_at_utc)
) ENGINE=InnoDB;
CREATE TABLE sports_event_schedule_history (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  event_id BIGINT NOT NULL,
  previous_scheduled_at_utc DATETIME(6) NOT NULL,
  new_scheduled_at_utc DATETIME(6) NOT NULL,
  reason_code VARCHAR(64) NOT NULL,
  actor_user_id BIGINT,
  changed_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(event_id) REFERENCES sports_events(id) ON DELETE RESTRICT,
  FOREIGN KEY(actor_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  INDEX ix_event_schedule_history(event_id,changed_at_utc)
) ENGINE=InnoDB;

INSERT INTO permissions(permission_key,description) VALUES
 ('SPORT_CATALOG_MANAGE','Manage sports, countries, leagues, seasons and teams');
INSERT INTO role_permissions(role_id,permission_id)
 SELECT r.id,p.id FROM roles r CROSS JOIN permissions p
 WHERE r.role_key='SUPER_ADMIN' AND p.permission_key='SPORT_CATALOG_MANAGE';
INSERT INTO role_permissions(role_id,permission_id)
 SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key IN ('SPORT_CATALOG_MANAGE','SPORTS_MANAGE','EVENTS_MANAGE')
 WHERE r.role_key='SPORTS_MANAGER';

-- Synthetic development catalog. These records contain no production data or external provider identifiers.
INSERT INTO sports(sport_key,display_name,active) VALUES('football','Football',TRUE)
  ON DUPLICATE KEY UPDATE display_name=VALUES(display_name),active=TRUE;
INSERT INTO leagues(sport_id,country_code,league_key,name,active,created_at_utc,updated_at_utc)
 SELECT id,'ET','et-premier-league','Ethiopian Premier League',TRUE,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6) FROM sports WHERE sport_key='football'
 ON DUPLICATE KEY UPDATE name=VALUES(name),active=TRUE;
INSERT INTO seasons(league_id,season_key,name,starts_on,ends_on,status,created_at_utc,updated_at_utc)
 SELECT id,'2026-27','2026/27',DATE_ADD(UTC_DATE(),INTERVAL 7 DAY),DATE_ADD(UTC_DATE(),INTERVAL 200 DAY),'PLANNED',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)
 FROM leagues WHERE league_key='et-premier-league'
 ON DUPLICATE KEY UPDATE name=VALUES(name),starts_on=VALUES(starts_on),ends_on=VALUES(ends_on);
INSERT INTO competitions(sport_id,competition_key,name,country_code,status,league_id,season_id)
 SELECT sp.id,'et-premier-league-2026-27','Ethiopian Premier League 2026/27','ET','ACTIVE',l.id,se.id
 FROM sports sp JOIN leagues l ON l.sport_id=sp.id JOIN seasons se ON se.league_id=l.id
 WHERE sp.sport_key='football' AND l.league_key='et-premier-league' AND se.season_key='2026-27'
 ON DUPLICATE KEY UPDATE name=VALUES(name),status='ACTIVE',league_id=VALUES(league_id),season_id=VALUES(season_id);
INSERT INTO participants(sport_id,participant_key,name,active)
 SELECT id,'et-addis-fc','Addis FC',TRUE FROM sports WHERE sport_key='football'
 ON DUPLICATE KEY UPDATE name=VALUES(name),active=TRUE;
INSERT INTO participants(sport_id,participant_key,name,active)
 SELECT id,'et-awash-united','Awash United',TRUE FROM sports WHERE sport_key='football'
 ON DUPLICATE KEY UPDATE name=VALUES(name),active=TRUE;
INSERT INTO teams(participant_id,country_code,short_name,created_at_utc)
 SELECT p.id,'ET','ADD',UTC_TIMESTAMP(6) FROM participants p WHERE p.participant_key='et-addis-fc'
 ON DUPLICATE KEY UPDATE country_code='ET',short_name='ADD';
INSERT INTO teams(participant_id,country_code,short_name,created_at_utc)
 SELECT p.id,'ET','AWU',UTC_TIMESTAMP(6) FROM participants p WHERE p.participant_key='et-awash-united'
 ON DUPLICATE KEY UPDATE country_code='ET',short_name='AWU';
INSERT INTO sports_events(competition_id,home_participant_id,away_participant_id,event_key,scheduled_at_utc,status,created_at_utc,updated_at_utc)
 SELECT c.id,home.id,away.id,'synthetic:football:et-premier:fixture-1',UTC_TIMESTAMP(6)+INTERVAL 14 DAY,'SCHEDULED',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)
 FROM competitions c JOIN participants home ON home.participant_key='et-addis-fc' JOIN participants away ON away.participant_key='et-awash-united'
 WHERE c.competition_key='et-premier-league-2026-27'
 ON DUPLICATE KEY UPDATE event_key=VALUES(event_key);

DELIMITER $$
CREATE TRIGGER trg_event_status_history_no_update BEFORE UPDATE ON sports_event_status_history FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Event status history is immutable'; END$$
CREATE TRIGGER trg_event_status_history_no_delete BEFORE DELETE ON sports_event_status_history FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Event status history is retained'; END$$
CREATE TRIGGER trg_event_schedule_history_no_update BEFORE UPDATE ON sports_event_schedule_history FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Event schedule history is immutable'; END$$
CREATE TRIGGER trg_event_schedule_history_no_delete BEFORE DELETE ON sports_event_schedule_history FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Event schedule history is retained'; END$$
CREATE TRIGGER trg_sports_event_lifecycle BEFORE UPDATE ON sports_events FOR EACH ROW
BEGIN
  IF NEW.status<>OLD.status AND NOT (
    (OLD.status='SCHEDULED' AND NEW.status IN ('LIVE','POSTPONED','CANCELLED','ABANDONED')) OR
    (OLD.status='LIVE' AND NEW.status IN ('SUSPENDED','FINISHED','ABANDONED')) OR
    (OLD.status='SUSPENDED' AND NEW.status IN ('LIVE','POSTPONED','CANCELLED','ABANDONED','FINISHED')) OR
    (OLD.status='POSTPONED' AND NEW.status IN ('SCHEDULED','CANCELLED','ABANDONED'))
  ) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Invalid sports event lifecycle transition'; END IF;
  IF NEW.scheduled_at_utc<>OLD.scheduled_at_utc AND OLD.status<>'SCHEDULED' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Only scheduled events may be rescheduled';
  END IF;
END$$
CREATE TRIGGER trg_sports_event_results_no_update BEFORE UPDATE ON sports_event_results FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Recorded event results are immutable'; END$$
CREATE TRIGGER trg_sports_event_results_no_delete BEFORE DELETE ON sports_event_results FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Recorded event results are retained'; END$$
DELIMITER ;
