-- Language, calendar and timezone preferences are independent. Timestamps remain UTC.
ALTER TABLE customer_profiles
  MODIFY preferred_language VARCHAR(12) NOT NULL DEFAULT 'en',
  ADD COLUMN calendar_preference VARCHAR(16) NOT NULL DEFAULT 'GREGORIAN',
  ADD CONSTRAINT ck_customer_calendar CHECK (calendar_preference IN ('GREGORIAN','ETHIOPIAN'));

CREATE TABLE admin_user_preferences (
  user_id BIGINT PRIMARY KEY,
  preferred_language VARCHAR(12) NOT NULL DEFAULT 'en',
  calendar_preference VARCHAR(16) NOT NULL DEFAULT 'GREGORIAN',
  time_zone VARCHAR(64) NOT NULL DEFAULT 'Africa/Addis_Ababa',
  updated_at_utc DATETIME(6) NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE RESTRICT,
  CONSTRAINT ck_admin_language CHECK (preferred_language IN ('en','am')),
  CONSTRAINT ck_admin_calendar CHECK (calendar_preference IN ('GREGORIAN','ETHIOPIAN'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE customer_profiles
  ADD CONSTRAINT ck_customer_language CHECK (preferred_language IN ('en','am'));
