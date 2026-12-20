# Architecture

## Shape

Sunset Bet starts as one Spring Boot modular monolith. Modules live within one deployable backend and one relational database, with module-owned tables and explicit Java APIs between domains. Cross-module calls are in-process; no distributed messaging or microservices are introduced at this stage.

Suggested future domain boundaries (not implemented): identity and access, player profile, sports catalogue, wagering, wallet/ledger, settlement, responsible play, market configuration, and operations/audit. Keep interfaces narrow and avoid reaching into another module's persistence layer.

```text
bet-admin ─┐
bet-web ───┼── HTTPS /api/v1 ── bet-backend modular monolith ── MySQL
bet-player ┘                         │                         └─ Flyway schema history
                                     └─ Redis (only for justified ephemeral/cache use)
```

The backend owns domain rules and authorization. Admin and player applications are separate clients; UI checks are never a security boundary.

## Geography and money

Treat country, currency, locale, timezone, and regulatory capabilities as explicit market configuration rather than scattered conditionals. Ethiopia is the initial market (`ET`), ETB the initial currency, and `Africa/Addis_Ababa` the initial display timezone. Persist instants in UTC; convert for display/input at client boundaries. Keep currency alongside amounts, use `BigDecimal`/decimal database columns, define rounding explicitly, and never use binary floating point for monetary values.

## Safety and scope

Current applications are shells with simulated/development-only operation. No real-money wagering, deposit, withdrawal, or payment integration is enabled or implemented. Production real-money functionality is gated on documented regulatory and operational approval. Use simulated sports events and funds for development. Do not add Spring Batch; use Spring Scheduler for future lightweight scheduled work.

## Data and interfaces

MySQL is the system of record. Flyway migrations are forward-only, reviewed, and immutable after sharing. Redis is optional infrastructure for justified ephemeral workloads (for example, bounded caching or rate limiting); do not use it as a source of truth. APIs use `/api/v1`, JSON, explicit request/response DTOs, and RFC 7807 problem responses. OpenAPI documents the HTTP contract. JWT-based authentication is a future integration point and must use short-lived, validated tokens and managed keys.

## Operations

Run as a non-root container, externalize configuration, and expose health/metrics without leaking sensitive information. Emit structured UTC logs with correlation IDs. Scheduled processes run in the backend through Spring Scheduler and must be safe to retry and observable.
