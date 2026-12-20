# Sunset Bet ER diagram

The diagram shows the persisted relationships for the foundational schema. Reference columns and constraints are defined in `bet-backend/src/main/resources/db/migration/V1__foundational_domain_schema.sql`.

```mermaid
erDiagram
  CURRENCIES ||--o{ CUSTOMER_PROFILES : preferred_currency
  CURRENCIES ||--o{ BET_SLIPS : currency
  CURRENCIES ||--o{ BET_PLACEMENTS : currency
  CURRENCIES ||--o{ BET_SETTLEMENTS : currency
  CURRENCIES ||--o{ WALLETS : currency
  CURRENCIES ||--o{ LEDGER_ACCOUNTS : currency
  CURRENCIES ||--o{ LEDGER_ENTRIES : currency
  CURRENCIES ||--o{ WALLET_TRANSACTIONS : currency
  USERS ||--o{ USER_ROLES : has
  ROLES ||--o{ USER_ROLES : grants
  ROLES ||--o{ ROLE_PERMISSIONS : includes
  PERMISSIONS ||--o{ ROLE_PERMISSIONS : assigned
  USERS ||--o{ USER_SESSIONS : authenticates
  USERS ||--o| CUSTOMER_PROFILES : profile
  USERS ||--o{ CUSTOMER_CONSENTS : consents
  SPORTS ||--o{ COMPETITIONS : classifies
  SPORTS ||--o{ PARTICIPANTS : includes
  COMPETITIONS ||--o{ SPORTS_EVENTS : schedules
  PARTICIPANTS ||--o{ SPORTS_EVENTS : home_or_away
  SPORTS_EVENTS ||--o{ BETTING_MARKETS : offers
  BETTING_MARKETS ||--o{ MARKET_OUTCOMES : defines
  MARKET_OUTCOMES ||--o| ODDS_CURRENT : priced
  MARKET_OUTCOMES ||--o{ ODDS_HISTORY : price_history
  USERS ||--o{ BET_SLIPS : creates
  BET_SLIPS ||--o{ BET_SLIP_ITEMS : drafts
  MARKET_OUTCOMES ||--o{ BET_SLIP_ITEMS : selected
  BET_SLIPS ||--o| BET_PLACEMENTS : placed_as
  USERS ||--o{ BET_PLACEMENTS : places
  BET_PLACEMENTS ||--|{ BET_SELECTIONS : snapshots
  MARKET_OUTCOMES ||--o{ BET_SELECTIONS : references
  BET_PLACEMENTS ||--o| BET_SETTLEMENTS : settles
  BET_SELECTIONS ||--o{ BET_SELECTION_RESULTS : records_result
  USERS ||--o{ WALLETS : owns
  LEDGER_JOURNALS ||--|{ LEDGER_ENTRIES : posts
  LEDGER_ACCOUNTS ||--o{ LEDGER_ENTRIES : records
  LEDGER_JOURNALS ||--o{ WALLET_TRANSACTIONS : explains
  WALLETS ||--o{ WALLET_TRANSACTIONS : records
  USERS ||--o{ DEPOSIT_REQUESTS : requests
  WALLETS ||--o{ DEPOSIT_REQUESTS : credits
  USERS ||--o{ WITHDRAWAL_REQUESTS : requests
  WALLETS ||--o{ WITHDRAWAL_REQUESTS : debits
  USERS ||--o{ RISK_ASSESSMENTS : assessed
  RISK_POLICIES ||--o{ RISK_ASSESSMENTS : evaluates
  USERS ||--o{ RESPONSIBLE_GAMBLING_LIMITS : sets
  USERS ||--o{ SELF_EXCLUSIONS : requests
  USERS ||--o{ NOTIFICATION_PREFERENCES : configures
  USERS ||--o{ NOTIFICATION_OUTBOX : receives
  NOTIFICATION_OUTBOX ||--o{ NOTIFICATION_DELIVERIES : attempts
  USERS ||--o{ REPORT_DEFINITIONS : owns
  REPORT_DEFINITIONS ||--o{ REPORT_RUNS : executes
  USERS ||--o{ REPORT_RUNS : requests
  USERS ||--o{ SYSTEM_SETTINGS : updates
  USERS ||--o{ AUDIT_EVENTS : acts
```

`IDEMPOTENCY_RECORDS` is a generic module-scoped request registry and intentionally has no polymorphic foreign key. `LEDGER_JOURNALS.source_type/source_id` and `RISK_ASSESSMENTS.source_type/source_id` likewise preserve module independence without pretending to have a cross-module FK. These references are validated by their owning application interfaces. `CURRENCIES` is the shared reference table.
