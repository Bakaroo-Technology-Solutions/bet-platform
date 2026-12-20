UPDATE notification_outbox SET category='MARKETING' WHERE channel='MARKETING' OR template_key LIKE 'PROMO%' OR template_key LIKE 'MARKETING%';
UPDATE notification_outbox o SET o.status='CANCELLED',o.version=o.version+1
 WHERE o.category='MARKETING' AND o.status IN ('PENDING','PROCESSING')
   AND (NOT EXISTS(SELECT 1 FROM notification_preferences p WHERE p.user_id=o.user_id AND p.channel=o.channel AND p.category='MARKETING' AND p.enabled=TRUE AND p.consent_source='PLAYER_SETTINGS')
     OR EXISTS(SELECT 1 FROM customer_profiles c WHERE c.user_id=o.user_id AND c.player_status IN ('SELF_EXCLUDED','SUSPENDED','BLOCKED','CLOSED'))
     OR EXISTS(SELECT 1 FROM self_exclusions x WHERE x.user_id=o.user_id AND x.status='ACTIVE' AND x.starts_at_utc<=UTC_TIMESTAMP(6) AND (x.ends_at_utc IS NULL OR x.ends_at_utc>UTC_TIMESTAMP(6)))
     OR EXISTS(SELECT 1 FROM responsible_gambling_restrictions r WHERE r.user_id=o.user_id AND r.starts_at_utc<=UTC_TIMESTAMP(6) AND (r.ends_at_utc IS NULL OR r.ends_at_utc>UTC_TIMESTAMP(6))));

DELIMITER $$
DROP TRIGGER IF EXISTS trg_rg_restricted_promo_cancel$$
CREATE TRIGGER trg_rg_restricted_promo_cancel BEFORE INSERT ON notification_outbox FOR EACH ROW
BEGIN
  IF (NEW.category='MARKETING' OR NEW.channel='MARKETING' OR NEW.template_key LIKE 'PROMO%' OR NEW.template_key LIKE 'MARKETING%') AND NEW.user_id IS NOT NULL
     AND (
       NOT EXISTS(SELECT 1 FROM notification_preferences p WHERE p.user_id=NEW.user_id AND p.channel=NEW.channel AND p.category='MARKETING' AND p.enabled=TRUE AND p.consent_source='PLAYER_SETTINGS')
       OR EXISTS(SELECT 1 FROM customer_profiles p WHERE p.user_id=NEW.user_id AND p.player_status IN ('SELF_EXCLUDED','SUSPENDED','BLOCKED','CLOSED'))
       OR EXISTS(SELECT 1 FROM self_exclusions x WHERE x.user_id=NEW.user_id AND x.status='ACTIVE' AND x.starts_at_utc<=UTC_TIMESTAMP(6) AND (x.ends_at_utc IS NULL OR x.ends_at_utc>UTC_TIMESTAMP(6)))
       OR EXISTS(SELECT 1 FROM responsible_gambling_restrictions r WHERE r.user_id=NEW.user_id AND r.starts_at_utc<=UTC_TIMESTAMP(6) AND (r.ends_at_utc IS NULL OR r.ends_at_utc>UTC_TIMESTAMP(6)))
     ) THEN SET NEW.status='CANCELLED';
  END IF;
END$$
DELIMITER ;
