# Sports data integration

## Design

`modules.sportsdata` is the provider-neutral boundary in the modular monolith. An adapter implements `SportsDataAdapter` and one or more capability interfaces: `SportsCatalogFeed`, `CompetitionFeed`, `UpcomingFixturesFeed`, `LiveScoresFeed`, `OddsFeed`, `MatchStatisticsFeed`, `FinalResultsFeed`, and `ResultCorrectionsFeed`. Adapters return only the neutral `FeedMessage` envelope. Provider-specific response parsing belongs inside the adapter; validation and domain translation belong in a `FeedMessageHandler` owned by the destination module. Business code does not import an SDK or provider DTO.

The current adapter boundary deliberately does not apply provider payloads to sports or odds domain tables. Domain handlers are registered as those modules gain write workflows. Until then, accepted messages are durably traced as processed and surfaced in feed health. This prevents an unreviewed provider payload from changing schedules, scores, odds, or settlement outcomes.

```mermaid
flowchart LR
  P[Licensed provider] --> A[Provider adapter]
  A --> E[Neutral feed envelope]
  E --> V[Timestamp and schema validation]
  V --> I[Durable inbox and deduplication]
  I --> H[Feed-specific domain handler]
  H --> D[Sports catalog, event, odds, result modules]
  I --> F[Freshness and provider health]
  F --> S[Market safety port]
  S --> M[Markets module: suspend open markets]
```

External event, competition, and participant IDs use the existing `event_external_identifiers`, `competition_external_identifiers`, and `participant_external_identifiers` tables. Provider keys are stable, normalized identifiers configured by operations. Provider mappings are unique per provider/external ID; do not use an external identifier as a Sunset Bet primary key.

## Reliability and safety

Every envelope has a provider-scoped message ID, entity ID, provider timestamp, optional monotonic source sequence, and raw JSON. The inbox stores the JSON, SHA-256, receive time, event mapping, status, retry count, and failure code. `UNIQUE(provider_key,message_id)` makes ingestion idempotent. The same ID is treated as a duplicate and is not applied a second time. Raw data is restricted operational data: it must not contain credentials or player PII, and access/retention should follow the organization's approved provider-data and audit retention policy.

Provider timestamps more than the configured future skew are rejected. Updates older than the latest processed timestamp for the same mapped event/feed are marked `OUT_OF_ORDER`; they do not reach a handler. A provider sequence should also be checked by a handler when a provider offers a sequence with stronger ordering semantics. Timestamps are UTC `DATETIME(6)` in MySQL and `Instant` in Java.

Handler failures enter a durable retry queue with exponential backoff (2 seconds, doubling to a one-hour cap, up to eight attempts). Poll failures back off from 2 seconds up to 300 seconds. Five consecutive provider failures open a provider circuit for 60 seconds; after cooldown the poller permits a half-open attempt. Successful polls close the circuit. Scheduled polling, retry processing, and freshness evaluation use Spring Scheduler; no Spring Batch or separate service is introduced. `ProviderPollRateLimiter` enforces the configured minimum interval per provider/feed, and adapters report HTTP 429 or equivalent quota responses using `ProviderRateLimitException`; the scheduler honors its retry delay without treating quota pressure as a provider outage. Adapters must enforce any additional provider-wide quota, parse provider `Retry-After` headers, and use bounded connect/read timeouts.

Feed thresholds and future timestamp skew are configured per `(provider_key, feed_type)` in `sports_data_provider_configs`; no provider is enabled by migration. Feeds without a successful message remain `UNKNOWN`; messages become `FRESH`; threshold expiry changes them to `STALE`. Handler failures and out-of-order updates mark data `UNRELIABLE`. Stale or unreliable odds, live-score, and fixture feeds suspend currently `OPEN`/`ACTIVE` markets for mapped affected events. Only open markets are changed; the safety record stores cause and source. Recovery does not reopen markets automatically. A trader must review the feed and market before reopening.

## Local mock and tests

`MockSportsDataProvider` is active only under the `local` Spring profile. It emits deterministic JSON marked `synthetic` for every feed type and makes no network calls. It is not a source for settlement or real-money operation. To run it locally, activate `local`, migrate the database, and enable synthetic feeds with this local-only configuration. Keep `app.real-money-enabled=false`.

```sql
INSERT INTO sports_data_provider_configs
  (provider_key,feed_type,enabled,poll_interval_seconds,stale_after_seconds,max_future_skew_seconds,updated_at_utc)
SELECT 'sunset-mock', feed_type, TRUE, 15, 120, 30, UTC_TIMESTAMP(6)
FROM (
  SELECT 'SPORTS_CATALOG' AS feed_type UNION ALL SELECT 'COMPETITIONS' UNION ALL
  SELECT 'UPCOMING_FIXTURES' UNION ALL SELECT 'LIVE_SCORES' UNION ALL SELECT 'ODDS' UNION ALL
  SELECT 'MATCH_STATISTICS' UNION ALL SELECT 'FINAL_RESULTS' UNION ALL SELECT 'RESULT_CORRECTIONS'
) AS mock_feeds;
```

The MySQL-backed integration test verifies deduplication and that stale odds suspend an open market. It uses a disposable Testcontainers MySQL instance. Unit tests verify all mock feed types and their payloads are valid synthetic JSON.

An operator with `SPORT_DATA_MANAGE` can view health at `GET /api/v1/admin/sports-data/health`. This endpoint exposes health metadata, not raw payloads or credentials.

## Connecting a licensed production provider

1. Complete licensing, geographic rights, permitted use, display, retention, latency, correction, and audit review for the specific market and feed types. Do not scrape websites or use unlicensed feeds.
2. Implement an adapter module class for each supported capability. Translate only into the provider-neutral envelope and keep provider DTOs isolated. Map provider event/competition/participant IDs using the existing identifier tables through an explicit reviewed mapping workflow.
3. Implement and test feed handlers which validate schemas, identifier mappings, event lifecycle transitions, odds precision, sequence/correction semantics, and domain invariants. Result corrections must be separately auditable and must not overwrite immutable settlement/ledger history; downstream correction policy requires compliance approval.
4. Resolve credentials from the deployment secret manager using a secret reference. The optional `credential_reference` column holds a reference only, never secret material. Never log authorization headers or raw credential-bearing responses. `ProviderAuthentication` is the generic adapter seam; a production adapter can exchange a secret reference for the provider's required header/signature.
5. Add provider-specific documented quotas, bounded timeouts, `Retry-After` parsing, and circuit tests. Configure feed-specific stale/future-skew values only after the provider's delivery SLA is known. Start disabled, validate in a non-production environment using licensed test access, then seek separate compliance and operational approval before enabling production feeds.

No commercial provider, API credential, production sports data, real-money workflow, or scraping implementation is included.
