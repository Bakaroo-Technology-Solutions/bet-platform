# Sunset Bet development guide

## Project boundaries
- Keep this repository a modular monolith. Business modules belong under `bet-backend/src/main/java/com/sunsetbet` and communicate through explicit module APIs; do not add microservices or Spring Batch.
- The current release is a buildable scaffold only. Use simulated funds and events for future development. Real-money and production wagering must remain disabled until regulatory and operational approval is documented.
- Initial market settings: Ethiopia (`ET`), currency `ETB`, display timezone `Africa/Addis_Ababa`. Store timestamps in UTC and convert only at UI boundaries. Model monetary amounts with `BigDecimal` and explicit currency; never use floating point.
- Use Spring Scheduler for future scheduled processes.

## Standards
- Java: 4-space indentation, `com.sunsetbet` packages, `UpperCamelCase` types, `lowerCamelCase` members. Prefer constructor injection, immutable DTOs, and module-owned persistence. Do not expose entities from APIs.
- TypeScript/React: 2-space indentation, `PascalCase` components/types, `camelCase` values, strict TypeScript, functional components, and feature-oriented folders.
- Dart/Flutter: `lower_snake_case.dart` files, `UpperCamelCase` types, `lowerCamelCase` members, immutable UI state where practical.
- Use descriptive names; avoid abbreviations except established terms such as API, DTO, and UTC.
- HTTP APIs are versioned under `/api/v1`. Return JSON; errors use RFC 7807 `application/problem+json` with stable machine-readable codes and a trace ID. Do not return stack traces or internal details.
- Validate at boundaries. Centralize exception mapping; use domain-specific exceptions and never swallow errors.
- Structured logs go to stdout, include timestamp (UTC), level, service, trace/correlation ID, and safe contextual fields. Never log credentials, tokens, sensitive personal data, or payment secrets.
- Database changes are immutable, ordered Flyway migrations named `V<version>__<description>.sql`; do not edit a migration after it has been shared. Use UTC `DATETIME(6)` by convention and explicit decimal precision for money.
- Unit tests are colocated by package (`*Test`); integration tests use `*IT`, isolated dependencies/Testcontainers when available, and never connect to production. Cover boundary validation and error behavior.
- Configuration comes from environment variables or profile-specific external configuration. Commit only harmless local defaults. Keep `.env` files out of Git; provide `.env.example` without secrets.

## Git and delivery
- Branch promotion is `feature/<name>` into `develop`, `develop` into `release`, and `release` into `main`. Do not merge feature branches directly into release or main; protect all three long-lived branches and require CI.
- CI must run formatting/lint checks, backend tests/package, frontend typecheck/build, and dependency/security scanning. Pin runtime/tool versions; publish artifacts only from protected, reviewed tags or branches.
- Manage secrets with the deployment platform's secret manager or an approved vault. Rotate credentials, use least privilege, and never commit secrets or production credentials.
- Container images should be reproducible, minimal, non-root, and scanned. Infrastructure changes require review and environment separation.
