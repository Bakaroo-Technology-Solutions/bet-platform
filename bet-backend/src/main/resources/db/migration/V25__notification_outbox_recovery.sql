ALTER TABLE notification_outbox ADD COLUMN processing_started_at_utc DATETIME(6);
UPDATE notification_outbox SET processing_started_at_utc=created_at_utc WHERE status='PROCESSING';
CREATE INDEX ix_notification_stale_processing ON notification_outbox(status,processing_started_at_utc);
