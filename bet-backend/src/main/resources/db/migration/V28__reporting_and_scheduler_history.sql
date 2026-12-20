CREATE TABLE scheduled_job_executions (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  job_key VARCHAR(100) NOT NULL,
  window_started_at_utc DATETIME(6) NOT NULL,
  run_count INT NOT NULL DEFAULT 1,
  success_count INT NOT NULL DEFAULT 0,
  failure_count INT NOT NULL DEFAULT 0,
  status VARCHAR(16) NOT NULL,
  started_at_utc DATETIME(6) NOT NULL,
  completed_at_utc DATETIME(6),
  duration_ms BIGINT,
  error_code VARCHAR(80),
  CONSTRAINT ck_scheduled_job_execution_status CHECK(status IN ('RUNNING','SUCCEEDED','FAILED')),
  UNIQUE KEY uq_scheduled_job_minute(job_key,window_started_at_utc),
  INDEX ix_scheduled_job_history(job_key,started_at_utc),
  INDEX ix_scheduled_job_status(status,started_at_utc)
) ENGINE=InnoDB;

DELIMITER $$
CREATE TRIGGER trg_scheduled_job_executions_no_delete BEFORE DELETE ON scheduled_job_executions FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Scheduled job execution history is retained'; END$$
DELIMITER ;
