# Odds management

Sunset Bet stores decimal odds as `DECIMAL(12,5)` and uses `BigDecimal` throughout. Inputs are rounded to five places with `HALF_UP` at the domain boundary. Odds must be in `[1.00001, 1000.00000]`; market margins must be in `[0, 0.500000]`. No odds arithmetic uses binary floating point.

## Price flow and margin

Licensed provider adapters call the `OddsProviderPort` boundary with a market ID, provider/message identifiers, provider timestamp, and the complete active outcome set. Messages are rejected if incomplete, inconsistent, too far in the future, or older than the last source timestamp. Provider/message replay is idempotent. For each outcome, the provider raw odds are canonicalized, implied probabilities are calculated to 16 decimal places with `HALF_UP`, normalized proportionally, and scaled to `1 + targetMargin`. The resulting decimal prices are rounded to five places with `HALF_UP`.

The default profile is a 5% target margin and 120-second expiry. `market_odds_settings` stores the configurable target and TTL with an optimistic version. A profile change applies to subsequent provider updates. Manual adjustments set an individual outcome price directly and are restricted to `PERM_ODDS_MANAGE`; each requires an expected price version and reason. Every committed adjustment has an append-only `odds_history` row with source, source time, expiry, raw/adjusted prices, margin, actor/reason, and change ID. Provider identifiers and raw prices remain server-side.

## Current price, expiry, and market availability

`odds_current.source_version` increases atomically for every accepted price update. Writers lock the market, then its outcomes, then current prices; stale expected versions return HTTP 409. Database uniqueness protects both per-outcome versions and provider message replay. Historical rows cannot be updated or deleted. `bet_selections` now snapshots the accepted odds version alongside its decimal price, and the insert trigger requires an exact match to current, unexpired odds on an open market. Existing accepted prices and versions are immutable, so later price updates cannot change placed bets.

The scheduler checks expired or missing active-outcome prices every five seconds by default. Any OPEN market with an expired or missing active outcome is moved to SUSPENDED and audited. This operation never reopens a market. A trader must use the existing market lifecycle API to resume it after reviewing feed quality. The market service also emits availability events after committed state changes, including sports-data safety suspensions.

## Player feed and confirmation

`GET /api/v1/player/events/{eventId}/odds` returns current non-expired prices and public market status. `GET /api/v1/player/outcomes/{outcomeId}/odds/history` returns the public price timeline to an authenticated player. Admins with `PERM_ODDS_MANAGE` can read and update `GET/PUT /api/v1/admin/odds/markets/{marketId}/settings`. `ws://<host>/ws/odds` exposes STOMP topic `/topic/events/{eventId}/odds`. It is outbound-only and broadcasts price, public market status, and timestamps. DTOs omit provider identifiers, raw source odds, margin configuration, actor identity, and all risk/trading fields. Production deployments must configure `APP_ODDS_ALLOWED_ORIGINS` to the player web origins.

Bet placement must call `OddsManagementService.acceptForPlacement(outcomeId,quoted,acceptChangedOdds)` inside its transaction immediately before writing selections. The method locks the market, outcome, and authoritative current price in the same order as all odds writers, rejects closed/suspended/expired markets, and returns current price plus version. If the quote changed and the player has not explicitly confirmed, it raises HTTP 409. With confirmation it returns only the current price to snapshot. The placement must persist the player's confirmation on `bet_placements.accepted_changed_odds`, then write the returned price and version; the insert trigger checks the original slip quote, confirmation flag, exact current price/version, market status, and expiry. The confirmation flag becomes immutable after selections are accepted. The bet-placement workflow has not yet been implemented, so this is the required module boundary for it.

## Verification

`OddsCalculationTest` covers precision, range, explicit rounding, margin math, and inconsistent input. `OddsAcceptancePolicyTest` covers changed-price confirmation. `OddsConcurrencyIT` covers competing manual updates, provider replay, and out-of-order updates against MySQL; it is a Testcontainers integration test and requires Docker.
