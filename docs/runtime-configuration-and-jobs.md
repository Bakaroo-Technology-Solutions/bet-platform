# Runtime configuration and scheduled operations

## Runtime controls

`runtime_betting_controls` is the global betting gate. New bet-slip changes and bet submission use this gate; maintenance mode is deliberately betting-only. It does not disable authentication, support, compliance workflows, deposits, withdrawal requests or withdrawal processing. A withdrawal can still be delayed by its own payment provider or approval policy.

`sport_betting_controls` provides a per-sport emergency gate. A missing row means that sport remains enabled. Both global and sport gates are checked again on the authoritative bet placement transaction. Their Admin updates serialize on the same database exposure guard used by bet acceptance, so a suspension cannot be raced by a concurrent accepted bet. Changing these gates never edits an accepted bet or its odds.

Stake, maximum payout and selection limits remain in the versioned `betting_controls` record. Deposit and withdrawal limits remain in their independently versioned policy records. `/api/v1/admin/runtime/policies` presents these policies in one Admin workflow while reusing their existing transaction-time enforcement. Provider and notification runtime switches are persisted in the existing typed `system_settings` table. Live payment and live notification integrations remain disabled in application configuration; a runtime switch cannot enable a production provider.

Editable runtime setting keys are allow-listed and validated. Every update checks an expected version and records immutable before/after history in `runtime_settings_history`, as well as an `audit_events` record. Administrative actors need `SYSTEM_SETTINGS_MANAGE`; backend permission checks remain authoritative if an action is attempted outside the Admin UI.

## Scheduled jobs

Jobs remain ordinary Spring Scheduler tasks in the modular monolith. `scheduler_job_configs` controls enablement and an execution interval, while the existing scheduled invocation acts as a polling ceiling. Intervals cannot be set below a per-job safe minimum. An interval increase takes effect at the next Spring Scheduler invocation; decreasing an interval cannot make a job run more frequently than its configured Spring polling ceiling. Job configuration updates use optimistic versions and are stored in immutable `scheduler_job_config_history` and `audit_events` records.

Before running, `ScheduledJobExecutionRecorder` checks the persisted enable flag and interval, then atomically claims a per-job lease in `scheduler_job_locks`. This coordinates backend instances using the shared MySQL database. A worker releases its lease in `finally`; an abandoned lease expires after one hour. Execution history is durable and retained in `scheduled_job_executions`. Manual execution uses the same lock, recorder and job implementation, bypasses only the normal interval throttle, and records the requesting administrator.

The registered jobs are:

| Job | Responsibility |
| --- | --- |
| `sports-data-synchronization` | Licensed adapter polling for catalog, competition, fixture and statistics feeds |
| `odds-synchronization` | Provider odds feed polling and ingestion |
| `event-status-updates` | Provider live score, final result and correction feed polling; provider messages remain authoritative |
| `odds-expiration` | Expire stale odds and maintain market safety |
| `market-closure` | Idempotently close open markets for terminal events |
| `settlement-processing` | Restart-safe settlement queue processing; can be independently disabled |
| `daily-financial-reconciliation` | Idempotent daily financial reconciliation; discrepancies remain for review |
| `notification-delivery` | Transactional outbox delivery and retry; can be independently disabled |
| `fraud-detection-scan` | Create review signals; does not automatically decide fraud |
| `responsible-gambling-limit-changes` | Apply due, approved limit changes |
| `bet-placement-outbox` | Publish durable placement events for deduplicating consumers |
| `auth-rate-limit-cleanup` | Retain rate-limit audit information while removing expired buckets |
| `operational-health-checks` | Read-only provider and scheduler health evaluation |

Market closure only acts on authoritative terminal event states (`FINISHED`, `CANCELLED`, `ABANDONED`) and only changes `OPEN` markets. Provider feeds remain responsible for event status transitions; the job does not infer a result from a scheduled kickoff time. Financial jobs use durable state, unique/idempotency keys and ledger transaction boundaries from their domain services. Re-running a job does not delete, overwrite or silently repair financial records.

## Admin APIs

- `GET /api/v1/admin/runtime/settings` and `PUT /api/v1/admin/runtime/settings/{key}`
- `GET /api/v1/admin/runtime/betting`, `PUT /api/v1/admin/runtime/betting`, `PUT /api/v1/admin/runtime/sports/{sportId}`
- `GET /api/v1/admin/runtime/policies` and `PUT /api/v1/admin/runtime/policies/{betting|deposits|withdrawals}`
- `GET /api/v1/admin/runtime/jobs`, `PUT /api/v1/admin/runtime/jobs/{jobKey}`, `POST /api/v1/admin/runtime/jobs/{jobKey}/run`
- `GET /api/v1/admin/runtime/jobs/history?size=50` (bounded to 200 rows)

All timestamps in the API and database are UTC. The Admin labels execution history accordingly. No credentials or secret values are exposed through these endpoints; provider credentials remain in deployment secret configuration.

## Operational safety

Use `enabled=false` for a temporary global pause and retain the reason on sport-specific suspensions. Re-enable only after an authorized review of feed, market and operational health. Disabling bets is not a financial control and must not be used to suppress withdrawals or customer support. Deposit/withdrawal policies are independent; funds must remain withdrawable under the ordinary eligibility and risk controls.

Development uses simulated funds, synthetic sporting events and mock payment providers. Production real-money activity stays disabled until jurisdictional, regulatory, provider, security and operational approvals are recorded outside this technical control plane.
