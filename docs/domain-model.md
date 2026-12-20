# Sunset Bet domain model

This is the persistence and module-boundary foundation. It contains no player betting, settlement, payment, or risk workflows. `app.real-money-enabled` remains false; payment request tables describe future integration records only. Seeded currency is ETB (ISO 4217, two minor units). The schema is MySQL/InnoDB and migrations are immutable Flyway files.

## Modules and dependencies

Modules are packages under `com.sunsetbet.modules`; each owns its tables and public application interfaces. Dependencies point inward to stable identifiers or published interfaces. Modules must not query another module's tables directly; integration should use application interfaces or domain events. The platform package owns shared technical concerns only.

| Module | Tables owned | Permitted dependencies |
|---|---|---|
| identity | users, roles, permissions, user_roles, role_permissions, user_sessions | platform |
| customer | customer_profiles, customer_consents | identity |
| sports | sports, competitions, participants | platform |
| events | sports_events | sports |
| markets | betting_markets, market_outcomes | events |
| odds | odds_current, odds_history | markets |
| betslip | bet_slips, bet_slip_items | identity, customer, markets, odds |
| betting (selections and placement) | bet_placements, bet_selections | betslip, identity, customer, wallet, risk, responsibleplay |
| settlement | bet_settlements | betting, ledger, wallet |
| wallet | wallets, wallet_transactions | identity, ledger |
| ledger | ledger_accounts, ledger_journals, ledger_entries | platform |
| payments | deposit_requests, withdrawal_requests | identity, wallet, ledger, risk |
| risk | risk_policies, risk_assessments | identity, customer |
| responsibleplay | responsible_gambling_limits, self_exclusions | identity, customer |
| notifications | notification_preferences, notification_outbox, notification_deliveries | identity |
| reporting | report_definitions, report_runs | identity; consume published reporting data |
| administration | system_settings | identity, audit |
| audit | audit_events | identity (actor reference only) |
| platform | currencies, idempotency_records | none |

`users` is the identity root. Customer profile, wallet, slip, and RG records belong to that identity through restrictive foreign keys. Sports events use two participants and one competition; markets belong to an event and outcomes belong to a market. Current odds are replaceable; odds history is append-only. A draft slip has editable items; an accepted placement snapshots selections and odds into immutable selection records. A placement may have one settlement. Wallet balances are a concurrency-friendly projection; journals and entries are the accounting record. Deposit and withdrawal request states are separate from ledger postings, so pending requests do not themselves create cash movements.

## Entity relationship diagram

See [ER diagram](er-diagram.md) for the complete entity relationship view.

## Lifecycle states

| Entity | States / lifecycle |
|---|---|
| User | PENDING → ACTIVE; may become LOCKED or DISABLED. Preserve identity references; anonymize eligible personal fields under an approved retention policy. |
| Sports event | SCHEDULED → LIVE / SUSPENDED → COMPLETED, CANCELLED, or ABANDONED. |
| Betting market | Lifecycle is held in `status`; suspended/closed market transitions must prevent new quotes/placements in future services. |
| Bet slip | DRAFT → SUBMITTED, EXPIRED, or CANCELLED. Draft items can change; placement captures a separate immutable snapshot. |
| Bet placement | ACCEPTED → PENDING_SETTLEMENT → SETTLED or VOIDED. Version is for concurrent lifecycle updates; retain all accepted records. |
| Bet selection | The accepted selection and odds are immutable. `bet_selection_results` appends PENDING-result transitions as WON, LOST, VOID, or PUSH; corrections append a new evidence row and never rewrite the prior result. |
| Settlement | One append-only settlement per placement. Corrections require explicit compensating settlement/accounting records in a future extension, not overwrite or delete. |
| Deposit | REQUESTED → PENDING → COMPLETED, FAILED, or CANCELLED. |
| Withdrawal | REQUESTED → PENDING → APPROVED → COMPLETED; may be REJECTED or CANCELLED. |
| Risk assessment | Immutable decision for a policy and source reference; a new policy evaluation creates a new assessment. |
| Self-exclusion | ACTIVE → EXPIRED or REVOKED; history is retained. |
| Notification | Outbox PENDING → PROCESSING → SENT / FAILED / CANCELLED; delivery rows record each attempt. |
| Report run | QUEUED → RUNNING → COMPLETED / FAILED / CANCELLED. |

## Invariants and persistence rules

- All instants are stored in `DATETIME(6)` columns named `*_utc`, interpreted as UTC. The datasource initializes each MySQL session to UTC. APIs use ISO-8601 UTC; clients convert to the customer's IANA `time_zone` for display. Local wall-clock timestamps must never be persisted as instants.
- Amounts use `DECIMAL(19,4)` (odds use `DECIMAL(12,5)`), never binary floating point. The schema records each currency's minor units; domain services must reject amounts with excess minor-unit precision and must not silently round. ETB uses two minor units. Currency is carried on every wallet/ledger/payment/bet amount.
- Ledger entries are positive debit or credit amounts. Each posted journal must balance debits and credits in a single currency. Cross-currency conversion requires distinct currency-balanced journals and explicit FX records; there is no implicit conversion. The DB schema cannot enforce a cross-row balance with a row CHECK, so the future ledger posting service must validate balance atomically before posting and tests must cover it.
- Wallet snapshots must equal ledger-derived balances; update wallet rows with optimistic locking and write the corresponding journal and wallet transaction in the same DB transaction. A version column exists on mutable aggregates (`users`, profiles, events, markets, slips, placements, wallets, payment requests, preferences, outbox, limits, settings).
- Idempotency keys are unique in their owning scope: user plus key for placements and payment requests, module plus subject plus key for generic requests, and globally for journal posting/settlement. Store a request hash and reject reuse with different input.
- Accepted placements, selections, settlements, ledger journals, entries, wallet transactions, odds history, and audit events cannot be deleted. Triggers make DELETE fail. Financial/settled records are corrected by compensating entries or append-only corrections. Foreign keys use `ON DELETE RESTRICT`; do not add cascade deletion.
- Add all schema changes as a new forward-only `V<number>__description.sql` migration. Never edit a migration already applied outside local development. Review index names and migration cost for production-sized tables. Do not put production/sample personal data or secrets in migrations.
- Retention durations are intentionally not invented. Before launch, define jurisdiction-specific retention and privacy schedules for customer data, audit, odds, notification and report artifacts. Where erasure is legally required, pseudonymize eligible identity attributes while retaining referential integrity and legally required accounting evidence. Partitioning, archival and purge policies must preserve append-only evidence and be approved before implementation.
- `system_settings` is for non-secret operational values only. Credentials, signing keys, payment secrets and tokens belong in the deployment secret manager, never in this table or migrations.

## Database test conventions

`DomainSchemaMigrationTest` runs the production MySQL migration against MySQL 8.4 with Testcontainers, then checks table creation, ETB precision metadata, foreign keys, uniqueness/idempotency, and append-only deletion rules. It is automatically skipped where Docker is unavailable; CI must run it with Docker enabled. Future domain tests should add transaction-level invariants (especially balanced journals, optimistic locking and idempotent retries) alongside module tests. Do not treat H2 compatibility as proof of MySQL correctness.
