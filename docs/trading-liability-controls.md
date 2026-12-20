# Trading exposure and liability controls

## Measures

The Admin exposure API (`GET /api/v1/admin/trading/exposure`) reports ETB-only accepted bets in `ACCEPTED` or `PENDING_SETTLEMENT` state. Accepted stakes are stake amounts already reserved by the wallet ledger. Outstanding potential payouts are the accepted gross payout estimates and are not booked liabilities. Accumulator liability is the subset of those payout estimates belonging to placements with more than one accepted selection. Event, market, and outcome rows each attribute the full accumulator payout to each component for conservative local risk monitoring; concentration percentages are normalized within the selected dimension.

Provider rows report the feed freshness state, last receive time, configured staleness interval, circuit state, and most recent safe failure code. No player behavior or vulnerability attributes are collected or used by the trading exposure view.

## Limits and acceptance

`GET/PUT /api/v1/admin/betting-risk-controls` is the versioned control API. A maximum player liability is applied independently to each player's unsettled gross payouts. Event, market, and operator limits cap the corresponding unsettled gross payout aggregates. All values are ETB fixed-point decimals. The update requires `BET_RISK_LIMITS_MANAGE`, an expected version, and creates an immutable audit event. Concurrent control changes fail with a conflict.

During bet acceptance, the service locks the singleton `trading_exposure_guard` row before it reads exposure or takes odds acceptance locks. It then checks the user, affected events, affected markets, and operator in the same transaction as odds snapshots, stake reservation, bet selection insertion, ledger posting, and durable outbox creation. This serializes acceptance globally at the current platform scale; any future throughput optimization must preserve equivalent serializable exposure accounting.

When an event, market, or operator cap would be exceeded, the new bet is rejected and affected open markets are suspended in that transaction. The auto-suspension and reason code are written to `audit_events`. Player-only cap rejection does not suspend a market. Existing odds-feed safety monitoring independently suspends markets when its configured freshness/reliability policy marks odds unsafe.

## Integrity boundaries

Current odds adjustments remain governed by the odds management permission and are audit logged. Accepted selection odds and settlement rule snapshots remain immutable database records. This feature does not expose APIs to change accepted odds, official results, or player-specific settlement rules. Official results continue through the separately authorized correction and settlement workflow.

Exposure limits are neutral financial controls. They must not be configured or applied using inferred personal vulnerability, behavioral targeting, or other player profiling. Development figures and sports events remain simulated; this module does not enable real-money operation.
