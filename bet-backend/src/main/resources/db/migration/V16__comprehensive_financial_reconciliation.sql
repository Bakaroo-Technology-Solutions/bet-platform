ALTER TABLE financial_reconciliation_runs
  ADD COLUMN run_key VARCHAR(80),
  ADD COLUMN run_kind VARCHAR(16) NOT NULL DEFAULT 'ON_DEMAND',
  ADD COLUMN requested_by_user_id BIGINT,
  ADD CONSTRAINT fk_reconciliation_requester FOREIGN KEY(requested_by_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  ADD CONSTRAINT ck_reconciliation_run_kind CHECK(run_kind IN ('DAILY','ON_DEMAND')),
  ADD UNIQUE KEY uq_reconciliation_run_key(run_key);

ALTER TABLE financial_reconciliation_exceptions
  ADD COLUMN reconciliation_status VARCHAR(16) NOT NULL DEFAULT 'DISCREPANCY',
  ADD COLUMN details JSON,
  ADD COLUMN resolution_note VARCHAR(500),
  ADD COLUMN resolved_by_user_id BIGINT,
  ADD COLUMN resolved_at_utc DATETIME(6),
  ADD COLUMN version BIGINT NOT NULL DEFAULT 0,
  ADD CONSTRAINT fk_reconciliation_resolver FOREIGN KEY(resolved_by_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  ADD CONSTRAINT ck_reconciliation_exception_status CHECK(reconciliation_status IN ('MATCHED','UNMATCHED','DISCREPANCY','UNDER_REVIEW','RESOLVED')),
  ADD UNIQUE KEY uq_reconciliation_run_finding(run_id,exception_type,reference_type,reference_id),
  ADD INDEX ix_reconciliation_queue(reconciliation_status,detected_at_utc);

DROP TRIGGER trg_financial_reconciliation_exceptions_no_update;

CREATE TABLE reconciliation_exception_history (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 exception_id BIGINT NOT NULL,
 actor_user_id BIGINT NOT NULL,
 from_status VARCHAR(16) NOT NULL,
 to_status VARCHAR(16) NOT NULL,
 reason VARCHAR(500) NOT NULL,
 occurred_at_utc DATETIME(6) NOT NULL,
 FOREIGN KEY(exception_id) REFERENCES financial_reconciliation_exceptions(id) ON DELETE RESTRICT,
 FOREIGN KEY(actor_user_id) REFERENCES users(id) ON DELETE RESTRICT,
 INDEX ix_reconciliation_exception_history(exception_id,occurred_at_utc)
) ENGINE=InnoDB;

CREATE TABLE external_bank_statement_records (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 bank_key VARCHAR(80) NOT NULL,
 statement_reference VARCHAR(140) NOT NULL,
 external_transaction_id VARCHAR(140) NOT NULL,
 payment_reference VARCHAR(140) NOT NULL,
 direction VARCHAR(8) NOT NULL,
 amount DECIMAL(19,4) NOT NULL,
 currency_code CHAR(3) NOT NULL,
 transaction_at_utc DATETIME(6) NOT NULL,
 payload_sha256 CHAR(64) NOT NULL,
 imported_by_user_id BIGINT NOT NULL,
 imported_at_utc DATETIME(6) NOT NULL,
 FOREIGN KEY(currency_code) REFERENCES currencies(code) ON DELETE RESTRICT,
 FOREIGN KEY(imported_by_user_id) REFERENCES users(id) ON DELETE RESTRICT,
 CONSTRAINT ck_bank_statement_direction CHECK(direction IN ('CREDIT','DEBIT')),
 CONSTRAINT ck_bank_statement_amount CHECK(amount>0),
 UNIQUE(bank_key,statement_reference,external_transaction_id),
 INDEX ix_bank_statement_reference(payment_reference,currency_code,amount)
) ENGINE=InnoDB;

ALTER TABLE payment_provider_callbacks
  ADD COLUMN payment_reference VARCHAR(140),
  ADD COLUMN amount DECIMAL(19,4),
  ADD COLUMN currency_code CHAR(3),
  ADD COLUMN callback_status VARCHAR(16);
ALTER TABLE withdrawal_payment_callbacks
  ADD COLUMN payment_reference VARCHAR(140),
  ADD COLUMN amount DECIMAL(19,4),
  ADD COLUMN currency_code CHAR(3),
  ADD COLUMN callback_status VARCHAR(16);

INSERT INTO permissions(permission_key,description) VALUES
 ('FINANCE_RECONCILIATION_MANAGE','Run reconciliation and review or resolve exceptions');
INSERT INTO role_permissions(role_id,permission_id)
 SELECT r.id,p.id FROM roles r JOIN permissions p ON p.permission_key='FINANCE_RECONCILIATION_MANAGE'
 WHERE r.role_key IN ('FINANCE_CHECKER','AUDITOR','SUPER_ADMIN');

DELIMITER $$
CREATE TRIGGER trg_reconciliation_exception_controlled_update BEFORE UPDATE ON financial_reconciliation_exceptions FOR EACH ROW BEGIN
 IF OLD.run_id<>NEW.run_id OR OLD.exception_type<>NEW.exception_type OR OLD.currency_code<>NEW.currency_code OR OLD.reference_type<>NEW.reference_type OR OLD.reference_id<>NEW.reference_id OR NOT (OLD.expected_amount <=> NEW.expected_amount) OR NOT (OLD.actual_amount <=> NEW.actual_amount) OR NOT (OLD.details <=> NEW.details) OR OLD.detected_at_utc<>NEW.detected_at_utc THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Reconciliation finding evidence is immutable'; END IF;
 IF NEW.reconciliation_status<>OLD.reconciliation_status AND NOT ((OLD.reconciliation_status IN ('UNMATCHED','DISCREPANCY') AND NEW.reconciliation_status='UNDER_REVIEW') OR (OLD.reconciliation_status='UNDER_REVIEW' AND NEW.reconciliation_status='RESOLVED')) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Invalid reconciliation status transition'; END IF;
END$$
CREATE TRIGGER trg_reconciliation_exception_history_no_update BEFORE UPDATE ON reconciliation_exception_history FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Reconciliation history is immutable'; END$$
CREATE TRIGGER trg_reconciliation_exception_history_no_delete BEFORE DELETE ON reconciliation_exception_history FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Reconciliation history is retained'; END$$
CREATE TRIGGER trg_bank_statement_records_no_update BEFORE UPDATE ON external_bank_statement_records FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Imported bank records are immutable'; END$$
CREATE TRIGGER trg_bank_statement_records_no_delete BEFORE DELETE ON external_bank_statement_records FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Imported bank records are retained'; END$$
DELIMITER ;
