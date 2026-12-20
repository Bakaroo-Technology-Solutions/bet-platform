# Football market model and settlement rules

## Model

```mermaid
erDiagram
  SPORTS ||--o{ MARKET_TYPE_DEFINITIONS : supports
  SPORTS_EVENTS ||--o{ BETTING_MARKETS : offers
  MARKET_TYPE_DEFINITIONS ||--o{ BETTING_MARKETS : defines
  BETTING_MARKETS ||--|{ MARKET_OUTCOMES : contains
  BETTING_MARKETS ||--|{ MARKET_SETTLEMENT_RULES : versions
  MARKET_OUTCOMES ||--o{ BET_SELECTIONS : selected_as
  MARKET_SETTLEMENT_RULES ||--o{ BET_SELECTIONS : snapshotted_by
  BET_PLACEMENTS ||--|{ BET_SELECTIONS : includes
```

`market_type_definitions` is the sport-scoped catalog of market templates and their outcome schema. `betting_markets` is an event-specific instance with its line, match period, scoring scope, lifecycle state, and current settlement-rule version. `market_outcomes` contains the offered selections. Each rule version is an immutable `market_settlement_rules` row. A bet selection stores both the composite market/rule version reference and a JSON snapshot of scope, period, cancellation policy, and settlement conditions. Database triggers reject a selection whose snapshot does not match the market's current rule at insertion. Rules and their referenced versions cannot be updated or deleted.

## Supported templates

| Type | Required outcomes | Parameter | Default scoring behavior |
| --- | --- | --- | --- |
| `FULL_TIME_RESULT` | `HOME`, `DRAW`, `AWAY` | None | Full match regulation time, including stoppage time |
| `DOUBLE_CHANCE` | `1X`, `12`, `X2` | None | Full match regulation time |
| `BOTH_TEAMS_TO_SCORE` | `YES`, `NO` | None | Each team must score at least once in the configured scope |
| `TOTAL_GOALS` | `OVER`, `UNDER` | Half-goal line, such as 2.5 | Combined regulation-time goals compared with the line |
| `DRAW_NO_BET` | `HOME`, `AWAY` | None | Regulation-time winner; a draw voids the selection |
| `HALF_TIME_RESULT` | `HOME`, `DRAW`, `AWAY` | First-half period | Score at the end of the first half including stoppage time |
| `ASIAN_HANDICAP` | `HOME`, `AWAY` | Signed home handicap in quarter-goal increments | Adjust regulation-time score by the configured handicap; quarter lines split stake equally |
| `CORRECT_SCORE` | At least two `home-away` score keys, such as `1-0` | Configured score set | Exact score in the configured period/scope |

Outcome keys are normalized to uppercase and must be unique. Fixed-outcome types must have exactly the listed set. Correct-score keys are bounded non-negative integer scores from 0 to 99; duplicate or malformed keys are rejected. Total-goals lines use half-goal increments. Asian handicap lines use quarter-goal increments. A line is mandatory only for those two types and is bounded to +/-30. Half-time result requires `FIRST_HALF`; all other initial football templates require `FULL_TIME`. The database also has unique outcome keys and an insert trigger restricting keys to the corresponding template.

## Settlement definitions

Rule condition algorithm keys are versioned with the market and identify the evaluator contract. The evaluator uses an official result from the configured scope; provisional results are not settlement inputs. The definitions are:

- `FOOTBALL_1X2`: select home if home goals exceed away goals, draw if equal, away if lower.
- `FOOTBALL_DOUBLE_CHANCE`: `1X` wins for home win or draw, `12` for either team win, and `X2` for draw or away win.
- `FOOTBALL_BTTS`: `YES` wins iff both scoped team scores are greater than zero; otherwise `NO` wins.
- `FOOTBALL_TOTAL_GOALS`: sum the scoped scores; `OVER` wins above the configured line and `UNDER` below it. A push is returned if the sum equals a whole-goal line in a future supported configuration.
- `FOOTBALL_DRAW_NO_BET`: the winning team selection wins; if scores are equal, the stake is voided.
- `FOOTBALL_HALF_TIME_1X2`: the 1X2 comparison uses the official half-time score only.
- `FOOTBALL_ASIAN_HANDICAP`: add the signed home handicap to the home score and compare with away score. Whole-line equality is a push. A quarter line is two equal half-stakes on the adjacent half-lines, so an equality on one half yields half win/half push or half loss/half push.
- `FOOTBALL_CORRECT_SCORE`: exactly one listed score key can win when it matches the official scoped score; other selections lose. Unlisted outcomes are not synthesized.

`REGULATION_TIME` includes normal and stoppage time and excludes extra time and penalties. `INCLUDING_EXTRA_TIME` includes extra-time goals when the competition's approved rules define extra time as part of the market; penalties are excluded. Half-time markets cannot use extra-time scope. Rule configuration is explicit per market and exposed to administrators before opening.

Cancellation policies are stored on the same immutable rule version:

- `VOID_IF_CANCELLED`: void if the event is cancelled before play.
- `VOID_IF_ABANDONED_UNLESS_OFFICIAL`: if abandoned, settle only when an official result is available and accepted for the configured market; otherwise void.
- `VOID_IF_NOT_STARTED`: void if the scheduled event does not start.

The market module records and versions rules; result ingestion and bet settlement are owned by their respective modules. Corrections to official results must use the separately audited result-correction flow. They must not rewrite an old rule version or selection snapshot.

## Lifecycle and permissions

| Current state | Allowed next states |
| --- | --- |
| `OPEN` | `SUSPENDED`, `CLOSED`, `SETTLED`, `VOIDED` |
| `SUSPENDED` | `OPEN`, `CLOSED`, `SETTLED`, `VOIDED` |
| `CLOSED` | `OPEN`, `SUSPENDED`, `SETTLED`, `VOIDED` |
| `SETTLED` | None |
| `VOIDED` | None |

All state changes require the expected market version and write an audit event. `MARKETS_MANAGE` controls ordinary transitions; `BETTING_SETTLE` is required to mark a market settled. Creation and settlement-rule version changes require `MARKET_RULES_MANAGE`. Rule edits are allowed only while closed or suspended, use optimistic locking against the market version, and append a new sequential rule version. Existing accepted selections keep their old rule ID and snapshot. Market type and line are immutable; create a new market instance to change either. Outcomes can be added only while the market is closed. Terminal markets cannot have new outcomes or rule edits. Markets begin `CLOSED` after creation and must be explicitly opened after review.

The administrator API is under `/api/v1/admin/markets`: `GET /types`, filtered and paginated `GET /`, `POST /`, `GET /{marketId}`, `PUT /{marketId}/settlement-rules`, `POST /{marketId}/transitions`, and the separately permissioned `POST /{marketId}/settle`.

## Data integrity and tests

Flyway `V7` seeds the football templates, adds line/scope/rule fields and checks to the existing market schema, migrates existing market/rule snapshots, and adds append-only and lifecycle triggers. Markets and accepted selections are never hard-deleted through this module. Unit tests cover all market types, invalid outcome sets, line increments, periods, and terminal transitions. MySQL integration tests cover rule version immutability, selection snapshots, lifecycle transitions, and rule/snapshot constraints with Testcontainers.
