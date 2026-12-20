# Sunset Bet performance and scalability assessment

Assessment date: 2026-12-19  
Scope: repository and local development environment review, plus a repeatable synthetic HTTP load harness. No production data, provider credentials, or real-money paths were used.

## Executive result

No end-to-end capacity limit is verified. The local MySQL 8 service is running, but the configured `sunsetbet` application account was denied and root authentication was unavailable. Docker is installed but its daemon is unavailable, and k6 is not installed. The backend therefore could not be started against an isolated schema, and no HTTP, database, WebSocket, settlement-volume, CPU, or memory benchmark result is claimed.

The highest-confidence scalability concern from code inspection is bet placement: every accepted bet first locks the single `trading_exposure_guard` row, then sums accepted bet liabilities for player, event, market, and operator exposure. That serializes unrelated players and events and makes critical-section work grow with retained bet history. It is a correctness-preserving design but a likely major throughput ceiling during event-start bursts. Exact capacity requires MySQL-backed contention tests.

## What was verified

| Area | Evidence | Result |
|---|---|---|
| Runtime versions | Java 25.0.2, Spring Boot 3.5.9, MySQL Server Windows service present | Available locally |
| Database access | Tried the repository's documented local app account against `127.0.0.1:3306` | Denied; no schema inspection or query plans possible |
| Container runtime | `docker info` | Daemon unavailable |
| Load tools | Checked `k6`, `wrk`, `hey`, and Node availability | k6/wrk/hey absent; Node available |
| Backend tests | Attempted `mvn test` from `bet-backend` | Not executed: default Maven cache archive access was denied; workspace cache lacked `spring-boot-starter-websocket:3.5.9`, and Maven Central access was denied |
| Harness syntax | `node --check scripts/perf/sunset-bet-load.js` | Passed; this is syntax validation only, not a k6 run |
| Current load suite | Searched repository for load/benchmark tooling | None found before this assessment |
| Financial acceptance path | Reviewed `BetSlipService.submit` | Global guard lock, wallet/user/event locks, exposure aggregation, ledger posting and outbox insert all occur in the transaction |
| Settlement | Reviewed `SettlementScheduler` and `SettlementEngine` | Scheduler fetches at most 25 jobs per poll; each event job selects all matching placements and settles them in one transaction |
| Feed retries | Reviewed `SportsDataIngestionService.retryDue` | Up to 100 rows per call; retry selection has a matching `(processing_status,retry_at_utc)` index |
| Durable outbox | Reviewed bet and notification dispatch | Bounded batches and due-state indexes exist; provider call is outside the notification claim transaction |
| WebSockets | Reviewed configuration | Spring simple in-memory broker; state and fan-out are per process, without a shared broker |
| Cache | Reviewed Maven dependencies/config | Redis is not a backend dependency. No measured basis to add it yet |

These are source and environment checks, not performance measurements.

## Repeatable workload harness

Added [`scripts/perf/sunset-bet-load.js`](../scripts/perf/sunset-bet-load.js), a k6 harness for sports browsing, odds reads, and optional simulated bet submissions. It requires `PERF_ALLOW_NONPROD=true`, a token for a seeded eligible simulated player, and rejects production-looking URLs. Bet writes are disabled unless an operator explicitly supplies a payload. Thresholds in the script are initial test guardrails, not measured Sunset Bet SLOs. The harness does not yet generate sports-provider updates or STOMP/WebSocket traffic; those scenarios need provider/admin test adapters and a WebSocket-aware client before they can be claimed as covered.

Example from an isolated seeded environment:

```powershell
$env:PERF_ALLOW_NONPROD = 'true'
$env:BASE_URL = 'http://127.0.0.1:8080'
$env:PLAYER_TOKEN = '<short-lived test token>'
$env:EVENT_IDS = '101,102,103'
k6 run --summary-export=perf-summary.json scripts/perf/sunset-bet-load.js
```

For bet-write testing, set `PERF_BET_PAYLOAD` to a JSON request for a seeded eligible simulated player and use `BET_RATE` to control arrivals. A fresh isolated bet slip and enough simulated funds are required per test identity; capture business rejection counts separately from transport failures. Never aim this harness at a live environment.

## Findings and optimization plan

### P1: global exposure serialization and repeated historical aggregation

`BetSlipService.submit` acquires the singleton `trading_exposure_guard` lock. Under it, player, event, market, and operator exposure are recalculated with `SUM` queries over accepted/pending placements and selections. Because the lock spans odds checks, writes, ledger posting, and outbox creation, unrelated submissions queue behind one transaction. The operator exposure query also scans all currently open liabilities on each bet.

**Recommended change:** maintain transactionally updated exposure totals by player, event, market, and operator in normalized counter rows. Lock only the affected rows in deterministic key order, validate limits, and update counters in the same transaction as the bet and ledger. Settlement, void, correction/reversal, and cancellation must adjust counters through idempotent compensating updates. Keep a slower scheduled reconciliation of counters against immutable bet/settlement records and fail closed on detected drift. Keep an operator-level row only if an exact hard operator limit is enabled; that row remains a serialization point by definition. Benchmark and concurrency-test before rollout.

### P1: settlement work scales with all bets for an event

The settlement engine loads every placement selected on an event and settles all of them inside the transaction for one settlement job. A major event with a large bet count can hold the job row and many wallet/ledger locks for a long time, increasing restart and lock-wait exposure. The scheduler processes 25 jobs per poll but that does not bound the number of bets in each job.

**Recommended change:** introduce durable per-event settlement cursors/chunks (for example, a stable placement-id range and bounded batch size), with idempotency per placement and result revision. Commit each chunk. Keep the event/revision job incomplete until every chunk is confirmed. Add an index aligned to the verified plan for event-to-selection-to-placement lookup; current `bet_selections(market_id,placement_id)` helps only after the market join. Do not change batching until MySQL-backed restart/replay tests prove no skipped or duplicate payouts.

### P2: browse search and pagination

The player event endpoint uses several `LIKE '%query%'` predicates joined by `OR` across event, competition, and participant names, and uses increasing `OFFSET`. Leading wildcards do not use ordinary B-tree name indexes efficiently; deep pages require increasing row discard. Default unfiltered chronological browsing is better served by the existing `(status,scheduled_at_utc)` and `(competition_id,scheduled_at_utc)` indexes, subject to actual plans.

**Recommended change:** inspect `EXPLAIN ANALYZE` with representative synthetic cardinalities. Consider prefix search or a dedicated search index/materialized searchable key, and keyset pagination by `(scheduled_at_utc,id)` for public event feeds. Retain server-side filters and stable ordering.

### P2: WebSocket scaling is process-local

Spring's simple broker keeps subscriptions and publications in each backend process. A multi-instance deployment cannot guarantee that a connection on one instance receives an update published by another. Large fan-out also competes for backend heap and network threads.

**Recommended change:** benchmark connection count, messages/second, fan-out size, heap per connection, and p95 delivery lag. If multi-instance delivery or measured fan-out warrants it, use a shared broker/relay (for example, a managed STOMP broker) or a separately justified Redis pub/sub adapter. Do not use pub/sub as the durable source of odds; clients must recover through an authoritative HTTP snapshot and versions after reconnect.

### P2: scheduler lease duration and single-instance work

The database scheduler lock uses a one-hour lease. A process crash can prevent another instance from taking that job until lease expiry, while a legitimate operation lasting longer than an hour can overlap with a new owner unless there is renewal/fencing. Settlement and retry loops are bounded by row counts in some places but not by elapsed time or settlement placement count.

**Recommended change:** record measured job durations and lock-wait times, add lease renewal plus an owner/fencing token where long work is possible, and select due work using `FOR UPDATE SKIP LOCKED` with bounded claims where multiple workers are safe. A changed lease requires multi-instance crash/restart tests.

### Caching and Redis decision

Do not add Redis on current evidence. Current sport/odds reads are candidates only if load tests show database read saturation. If justified, cache public catalog/read models with a short, explicit TTL and versioned invalidation; stale or missing data must never authorize a bet. Bet acceptance must continue to re-read/lock authoritative market, odds, and eligibility state in MySQL. Never cache wallet balances, financial ledgers, eligibility, limits, or exposure decisions as authoritative values. Redis may be considered for non-authoritative fan-out or coordination only after measuring a specific bottleneck and defining outage behavior.

## Measurement protocol still required

Run each workload against a separate seeded MySQL instance with synthetic users and events. Collect p50/p95/p99 and errors by endpoint, accepted/rejected bet counts, achieved request rate, Hikari active/idle/pending connections, SQL timings and lock waits, MySQL CPU/IO/buffer-pool metrics, backend CPU/heap/GC, WebSocket active sessions and delivery lag, and each scheduler's runtime/backlog. Repeat with a cold and warm database cache. Record server shape, storage, pool size, schema cardinality, seed distribution, test duration, and exact commit.

| Scenario | Current result | Required run |
|---|---|---|
| Concurrent sports browsing | Not measured | 25/100/500/1,000 VUs; default and filtered event pages; shallow/deep pagination |
| Frequent feed updates | Not measured | synthetic catalog/live/odds feed message rates; include duplicate and out-of-order messages |
| Rapid odds changes | Not measured | concurrent provider updates and odds reads; capture update-to-WebSocket delivery lag |
| Bet submissions / event start | Not measured | ramp to agreed arrival rates with competing players/events; record lock waits and p99 commit latency |
| Settlement volume | Not measured | large single-event and multi-event volumes; measure rows/sec, transaction duration, backlog drain and restart recovery |
| WebSocket connections | Not measured | 1k/5k/10k concurrent sessions with controlled topics and fan-out |
| Financial contention | Not measured | simultaneous bets, withdrawals and deposits for same and different wallets; verify invariants and deadlocks |
| DB failure / restart / provider outage | Not executed | fault injection during commits, scheduler jobs, feed retry, and outbox dispatch; verify idempotent recovery |

## Capacity limits and infrastructure sizing

There is no verified numeric capacity limit or defensible production sizing from the current repository/local environment. The repository lacks deployable telemetry values, measured query plans, a running isolated database credential, and load results. Any concrete “players per server” estimate would be invented.

For the first performance test environment, use one backend instance and a dedicated MySQL 8.4 instance with production-like storage and monitoring, then establish a baseline before scaling horizontally. Size the MySQL pool from measured concurrent in-flight DB time and server connection budget, not from HTTP VU count; keep headroom for admin and scheduler work. Set backend CPU/memory only after observing heap, allocation and GC under WebSocket and peak bet loads. Add a second backend only after shared WebSocket delivery, scheduler ownership, and deployment readiness checks are exercised. Redis is not included in the baseline design.

## Release gate

Do not claim a release capacity target until the workload has run successfully on an isolated MySQL-backed environment and the report includes p95/p99, throughput, error rates, pool wait, lock wait, job drain time, CPU/memory, and failure recovery evidence. Bet placement, wallet, settlement, and reconciliation invariants must remain passing at every tested concurrency level.
