ALTER TABLE notification_preferences
  ADD COLUMN consent_updated_at_utc DATETIME(6),
  ADD COLUMN consent_source VARCHAR(24);
UPDATE notification_preferences SET enabled=FALSE,consent_updated_at_utc=UTC_TIMESTAMP(6),consent_source='MIGRATED_NO_CONSENT' WHERE category='MARKETING';
UPDATE notification_preferences SET consent_updated_at_utc=UTC_TIMESTAMP(6),consent_source='LEGACY_SETTING' WHERE category<>'MARKETING';
ALTER TABLE notification_preferences
  MODIFY consent_updated_at_utc DATETIME(6) NOT NULL,
  MODIFY consent_source VARCHAR(24) NOT NULL;
