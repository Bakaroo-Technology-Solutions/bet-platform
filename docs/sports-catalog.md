# Sports catalog and event operations

The sports module is a backend domain inside the modular monolith. Football is seeded for Ethiopia with synthetic teams and a synthetic scheduled fixture; the fixture has no provider identifier or production data. Additional sports reuse `sports`, generic `participants`, `competitions`, `sports_events`, and the lifecycle API. A `team` is a sport-specific participant subtype (`teams.participant_id` references `participants.id`), so individual sports can use participants without creating team rows.

## Relationships

```mermaid
erDiagram
  SPORTS ||--o{ LEAGUES : contains
  COUNTRIES ||--o{ LEAGUES : hosts
  LEAGUES ||--o{ SEASONS : schedules
  SPORTS ||--o{ COMPETITIONS : organizes
  LEAGUES o|--o{ COMPETITIONS : groups
  SEASONS o|--o{ COMPETITIONS : scopes
  COUNTRIES o|--o{ COMPETITIONS : hosted_in
  SPORTS ||--o{ PARTICIPANTS : includes
  PARTICIPANTS ||--o| TEAMS : specializes
  COMPETITIONS ||--o{ SPORTS_EVENTS : contains
  PARTICIPANTS ||--o{ SPORTS_EVENTS : home_or_away
  SPORTS_EVENTS ||--o| SPORTS_EVENT_RESULTS : concludes_with
  SPORTS_EVENTS ||--o{ EVENT_EXTERNAL_IDENTIFIERS : maps_to
  SPORTS_EVENTS ||--o{ SPORTS_EVENT_STATUS_HISTORY : records
  SPORTS_EVENTS ||--o{ SPORTS_EVENT_SCHEDULE_HISTORY : reschedules
```

`competitions` remain the event-bearing tournament entity for compatibility with the foundational schema; `leagues` group competitions and `seasons` are owned by a league. If both league and season are set on a competition, the service requires the season to belong to that league and that league to belong to the selected sport. Countries use ISO alpha-2 keys. ETB and Ethiopia are the only initial market/country seed; the country catalog is extensible.

## Event lifecycle

Events are created as `SCHEDULED`. Only these transitions are accepted:

| From | Allowed next states |
| --- | --- |
| SCHEDULED | LIVE, POSTPONED, CANCELLED, ABANDONED |
| LIVE | SUSPENDED, FINISHED, ABANDONED |
| SUSPENDED | LIVE, POSTPONED, CANCELLED, ABANDONED, FINISHED |
| POSTPONED | SCHEDULED, CANCELLED, ABANDONED |
| CANCELLED | none (terminal) |
| ABANDONED | none (terminal) |
| FINISHED | none (terminal) |

Finishing an event requires both non-negative scores and writes one official result in the same transaction as the transition. Scores cannot be attached to another transition. A postponed event must return to `SCHEDULED` before its schedule can be changed. A schedule change requires the current optimistic-lock version, a distinct UTC instant, and a reason code. Lifecycle and schedule history rows are append-only; hard deletion APIs are not provided. UTC `DATETIME(6)` is used for persistence, while API instants carry UTC offsets.

## Integrity and identifiers

- Database foreign keys use `ON DELETE RESTRICT`; catalog records and settled event-linked data are not hard deleted.
- Unique sport keys, league keys, season keys per league, competition keys, participant keys per sport, event keys, and competition/home/away/schedule tuples prevent duplicate internal records.
- Provider identifiers are separate mappings for competitions, participants, and events. `(provider_key, external_id)` is unique in each entity mapping, so an upstream event cannot be imported twice from the same provider. The mapping and event creation commit together.
- A fixture requires two distinct active participants from the competition's sport. A team is a participant and can only be added once to the team subtype table.
- Results are one-to-one with events and require non-negative scores. Event version checks prevent stale schedule or status edits; the status update also runs under a row lock.
- Reference catalog search uses bound parameters. Event and competition searches support sport, competition, status, UTC time range, free-text query, and bounded page/size (maximum 100 rows per page).

## Administrative APIs

All routes require `SPORT_CATALOG_MANAGE`, `SPORTS_MANAGE`, or `EVENTS_MANAGE` permission, bundled to the sports manager and super administrator:

- `GET/POST/PUT /api/v1/admin/sports` and `/countries`, `/leagues`, `/seasons`, `/competitions`, `/participants`, `/teams`
- `GET/POST /api/v1/admin/sports/events`, plus `GET /events/{id}`
- `PUT /events/{id}/schedule` and `POST /events/{id}/transitions`

Catalog creation and updates, event creation, status changes and schedule changes write audit records. Versioned catalog updates and event transitions require the expected entity version; transitions also require a valid next status and reason. Duplicate keys and external identifiers return HTTP 409. There are no destructive delete endpoints.

## Development and validation

Flyway V5 seeds an `et-premier-league` league, 2026/27 season, Ethiopian Premier League competition, Addis FC and Awash United, and a scheduled synthetic event. The seed uses stable internal keys and `ON DUPLICATE KEY` handling where appropriate. Unit tests cover lifecycle rules; MySQL Testcontainers integration tests validate the expanded schema and persistence invariants when Docker is available.
