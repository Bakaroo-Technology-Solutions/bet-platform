# Responsible gambling controls

Responsible gambling is a backend domain boundary. Clients display status and gather choices; the backend checks controls at bet acceptance and deposit initiation. Bet acceptance holds the shared trading exposure guard while evaluating stake and loss caps, and deposits are serialized against the player account row. A restricted account cannot bypass a limit by changing clients or retrying with another idempotency key.

## Player controls

Jurisdiction configuration supplies the minimum age and required identity-verification workflow. The existing eligibility assessment is required before betting; phone verification is not identity verification. Player limits support ETB deposit, stake, and net-loss amounts over rolling 24-hour, 7-day, or 30-day periods, plus a whole-minute authenticated-session duration. The API and limits table retain previous changes.

Limit reductions and first-time limits become effective immediately. An increase requires a verified identity and is scheduled at least 24 hours ahead. The previous lower limit remains effective until the scheduled time. Spring Scheduler applies due changes under row locks with `SKIP LOCKED`; repeated or concurrent scheduler runs are idempotent. Cooling-off periods start immediately; self-exclusion supports 30, 90, 180, 365 days, or indefinite exclusion. A player may close their account. These states prohibit deposits and betting, and cancel pending promotional notices. An outbox trigger also cancels promotional notices enqueued after a restriction.

Self-excluded identities are matched using a keyed, non-reversible identity fingerprint to prevent duplicate registration. It is a bypass safeguard, not proof of fraud. The account remains restricted until the applicable exclusion ends and any required support or compliance reactivation workflow is completed; exclusions are never shortened through the player API.

## Withdrawals, activity, and support

Self-exclusion does not disable an eligible withdrawal. Withdrawals still require identity verification, a verified beneficiary, available funds and the usual payment and risk controls. Account support and responsible-gambling resources remain available. Activity statements are read-only and paginated, with a maximum 366-day requested range.

## Operations and privacy

The Admin dashboard exposes aggregate counts only and requires `RESPONSIBLE_GAMBLING_READ`. Temporary restrictions require `RESPONSIBLE_GAMBLING_MANAGE`; each change is audited. Player-level identity, statements and support records remain behind their own permissioned APIs. Dashboard totals must not be used as a behavioral targeting feed. Promotional suppression is enforced in the notification service and database outbox path. No loss-chasing, pressure reminders, or vulnerability-targeted incentives are implemented.

All timestamps are stored in UTC. Financial limits use ETB and decimal arithmetic. Session limits are durations rather than money and have no currency. Daily, weekly, and monthly player limits are rolling windows; Ethiopia-specific reporting boundaries use `Africa/Addis_Ababa` separately.

## Verification

Unit and MySQL Testcontainers tests cover limit arithmetic, restriction bypass, duplicate registration safeguards, scheduler idempotency, and concurrent bet acceptance. Integration tests require Docker; they skip when Docker is not available.
