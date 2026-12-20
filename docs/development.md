# Development and delivery

## Build commands

```sh
cd bet-backend && mvn verify
cd bet-admin && npm ci && npm run build
cd bet-web && npm ci && npm run build
cd bet-player && flutter pub get && flutter analyze
```

Use `scripts/build-all.ps1` on Windows or `scripts/build-all.sh` on Unix-like systems. The scripts build all available projects and report missing toolchains.

## Engineering standards

Follow the project-specific instructions in the repository root `AGENTS.md`. In summary: Java uses constructor injection and module-owned persistence; TypeScript stays strict; Flutter follows Dart naming conventions. APIs use `/api/v1`, JSON and RFC 7807 error payloads. Centralize exception mapping and never expose stack traces. Logs are structured, UTC, and free of secrets or sensitive player data.

Database changes use immutable ordered Flyway migrations. Monetary calculations use `BigDecimal`, explicit currency, and documented rounding. Store instants in UTC; localize only in clients. Add unit tests for domain logic and integration tests for database/API boundaries; use isolated test dependencies and never production systems.

## Configuration and secrets

Set deployment configuration through environment variables or an approved secret manager. `.env.example` is illustrative and contains no credentials. Never commit `.env`, signing keys, tokens, or production credentials. Apply least privilege and rotate secrets.

## Git workflow

Use `feature/<name> -> develop -> release -> main`; protect each long-lived branch and require the documented CI status checks. Install local Git hooks with `scripts/install-hooks.ps1` or `scripts/install-hooks.sh` for staged-file checks and pre-push build/tests. Deployment environments, approvals, secrets, backup gates, and recovery procedures are documented in [cicd-deployment.md](cicd-deployment.md).
