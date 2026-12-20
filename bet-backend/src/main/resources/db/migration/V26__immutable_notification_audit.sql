DELIMITER $$
CREATE TRIGGER trg_notification_deliveries_no_update BEFORE UPDATE ON notification_deliveries FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Notification delivery attempts are immutable'; END$$
CREATE TRIGGER trg_notification_preference_history_no_update BEFORE UPDATE ON notification_preference_history FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Notification preference history is immutable'; END$$
CREATE TRIGGER trg_player_notifications_content_immutable BEFORE UPDATE ON player_notifications FOR EACH ROW
BEGIN
  IF NEW.outbox_id<>OLD.outbox_id OR NEW.user_id<>OLD.user_id OR NEW.template_key<>OLD.template_key OR NEW.title<>OLD.title OR NEW.body<>OLD.body OR NEW.created_at_utc<>OLD.created_at_utc THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Notification content is immutable';
  END IF;
END$$
DELIMITER ;
