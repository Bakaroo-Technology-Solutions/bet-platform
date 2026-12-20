ALTER TABLE deposit_requests ADD COLUMN request_hash CHAR(64);
ALTER TABLE withdrawal_requests ADD COLUMN request_hash CHAR(64);

DELIMITER $$
CREATE TRIGGER trg_wallet_balance_guard BEFORE UPDATE ON wallets FOR EACH ROW BEGIN
  IF (NEW.available_balance <> OLD.available_balance OR NEW.reserved_balance <> OLD.reserved_balance)
     AND COALESCE(@sunsetbet_wallet_posting,0) <> 1 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Wallet balances may only change through an authorized ledger posting';
  END IF;
END$$
DELIMITER ;
