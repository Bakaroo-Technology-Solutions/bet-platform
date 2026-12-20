CREATE TABLE chart_of_accounts (
  account_code VARCHAR(40) PRIMARY KEY,
  account_class VARCHAR(16) NOT NULL,
  normal_balance VARCHAR(6) NOT NULL,
  account_scope VARCHAR(12) NOT NULL,
  description VARCHAR(255) NOT NULL,
  active BOOLEAN NOT NULL DEFAULT TRUE,
  CONSTRAINT ck_chart_class CHECK(account_class IN ('ASSET','LIABILITY','EQUITY','REVENUE','EXPENSE')),
  CONSTRAINT ck_chart_normal CHECK(normal_balance IN ('DEBIT','CREDIT')),
  CONSTRAINT ck_chart_scope CHECK(account_scope IN ('GLOBAL','PLAYER'))
) ENGINE=InnoDB;

INSERT INTO chart_of_accounts(account_code,account_class,normal_balance,account_scope,description) VALUES
 ('PLAYER_AVAILABLE','LIABILITY','CREDIT','PLAYER','Spendable player wallet funds'),
 ('PLAYER_RESERVED','LIABILITY','CREDIT','PLAYER','Player funds reserved for withdrawals or internal holds'),
 ('BETTING_LIABILITY','LIABILITY','CREDIT','PLAYER','Accepted stakes awaiting settlement'),
 ('DEPOSITS_IN_TRANSIT','ASSET','DEBIT','GLOBAL','Provider-confirmed deposits awaiting clearing'),
 ('WITHDRAWALS_PAYABLE','LIABILITY','CREDIT','GLOBAL','Approved withdrawals awaiting completion'),
 ('PAYMENT_CLEARING','ASSET','DEBIT','GLOBAL','Simulated or approved external payment clearing'),
 ('OPERATOR_REVENUE','REVENUE','CREDIT','GLOBAL','Retained losing stakes and approved operator revenue'),
 ('PAYOUT_EXPENSE','EXPENSE','DEBIT','GLOBAL','Winning payout above the accepted stake'),
 ('REFUNDS_EXPENSE','EXPENSE','DEBIT','GLOBAL','Approved non-wager and goodwill refunds'),
 ('ADJUSTMENTS_EXPENSE','EXPENSE','DEBIT','GLOBAL','Independently approved accounting adjustments'),
 ('TAX_LIABILITY','LIABILITY','CREDIT','GLOBAL','Accrued jurisdictional tax payable'),
 ('TAX_EXPENSE','EXPENSE','DEBIT','GLOBAL','Accrued jurisdictional tax expense'),
 ('LEGACY_SETTLEMENT_CLEARING','EQUITY','CREDIT','GLOBAL','Historical settlement counter-account, excluded from new postings');

ALTER TABLE ledger_accounts ADD COLUMN chart_account_code VARCHAR(40);
UPDATE ledger_accounts SET chart_account_code=CASE
 WHEN account_code LIKE 'PLAYER_%_AVAILABLE' THEN 'PLAYER_AVAILABLE'
 WHEN account_code LIKE 'PLAYER_%_RESERVED' THEN 'PLAYER_RESERVED'
 WHEN account_code='HOUSE_BET_SETTLEMENT' THEN 'LEGACY_SETTLEMENT_CLEARING'
 ELSE NULL END;
ALTER TABLE ledger_accounts
 ADD CONSTRAINT fk_ledger_account_chart FOREIGN KEY(chart_account_code) REFERENCES chart_of_accounts(account_code) ON DELETE RESTRICT,
 ADD INDEX ix_ledger_account_chart(chart_account_code,currency_code);

CREATE TABLE financial_posting_controls (
  journal_id BIGINT PRIMARY KEY,
  debit_total DECIMAL(19,4) NOT NULL,
  credit_total DECIMAL(19,4) NOT NULL,
  payload_hash CHAR(64) NOT NULL,
  posted_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(journal_id) REFERENCES ledger_journals(id) ON DELETE RESTRICT,
  CONSTRAINT ck_posting_totals CHECK(debit_total>0 AND debit_total=credit_total)
) ENGINE=InnoDB;

CREATE TABLE financial_request_history (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  request_type VARCHAR(16) NOT NULL,
  request_id BIGINT NOT NULL,
  from_status VARCHAR(20),
  to_status VARCHAR(20) NOT NULL,
  actor_user_id BIGINT,
  reason_code VARCHAR(120),
  journal_id BIGINT,
  occurred_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(actor_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  FOREIGN KEY(journal_id) REFERENCES ledger_journals(id) ON DELETE RESTRICT,
  CONSTRAINT ck_financial_request_type CHECK(request_type IN ('DEPOSIT','WITHDRAWAL')),
  INDEX ix_financial_history_request(request_type,request_id,occurred_at_utc)
) ENGINE=InnoDB;

CREATE TABLE financial_reconciliation_runs (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  status VARCHAR(12) NOT NULL,
  started_at_utc DATETIME(6) NOT NULL,
  completed_at_utc DATETIME(6),
  wallet_exception_count INT NOT NULL DEFAULT 0,
  journal_exception_count INT NOT NULL DEFAULT 0,
  source_exception_count INT NOT NULL DEFAULT 0,
  CONSTRAINT ck_reconciliation_status CHECK(status IN ('RUNNING','COMPLETED','FAILED')),
  INDEX ix_reconciliation_run(started_at_utc)
) ENGINE=InnoDB;
CREATE TABLE financial_reconciliation_exceptions (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  run_id BIGINT NOT NULL,
  exception_type VARCHAR(40) NOT NULL,
  currency_code CHAR(3) NOT NULL,
  reference_type VARCHAR(40) NOT NULL,
  reference_id VARCHAR(100) NOT NULL,
  expected_amount DECIMAL(19,4),
  actual_amount DECIMAL(19,4),
  detected_at_utc DATETIME(6) NOT NULL,
  FOREIGN KEY(run_id) REFERENCES financial_reconciliation_runs(id) ON DELETE RESTRICT,
  FOREIGN KEY(currency_code) REFERENCES currencies(code) ON DELETE RESTRICT,
  INDEX ix_reconciliation_exceptions(run_id,exception_type)
) ENGINE=InnoDB;

DELIMITER $$
CREATE TRIGGER trg_financial_posting_controls_no_update BEFORE UPDATE ON financial_posting_controls FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Posting controls are immutable'; END$$
CREATE TRIGGER trg_financial_posting_controls_no_delete BEFORE DELETE ON financial_posting_controls FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Posting controls are retained'; END$$
CREATE TRIGGER trg_financial_request_history_no_update BEFORE UPDATE ON financial_request_history FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Financial request history is immutable'; END$$
CREATE TRIGGER trg_financial_request_history_no_delete BEFORE DELETE ON financial_request_history FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Financial request history is retained'; END$$
CREATE TRIGGER trg_financial_reconciliation_exceptions_no_update BEFORE UPDATE ON financial_reconciliation_exceptions FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Reconciliation evidence is immutable'; END$$
CREATE TRIGGER trg_financial_reconciliation_exceptions_no_delete BEFORE DELETE ON financial_reconciliation_exceptions FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Reconciliation evidence is retained'; END$$
DELIMITER ;
