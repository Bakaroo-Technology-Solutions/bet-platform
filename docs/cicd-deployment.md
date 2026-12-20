# CI/CD and deployment

Sunset Bet uses GitHub Actions, GHCR, Docker Compose, and separate protected hosts/databases for QA, staging, and production. Local development uses the existing Compose MySQL service and optional Redis profile; application processes can run from the IDE or Maven/npm/Flutter commands. Production real-money and live payment settings remain false in the deployment Compose definition.

## Branch promotion

The required flow is:

```text
feature/* -> develop -> release -> main
```

`.github/workflows/ci.yml` rejects PRs that do not follow those source and target pairs. `.github/workflows/deploy.yml` only publishes/deploys `develop` to QA and `release` to staging. A push to `main` only validates and publishes images; production is deployed only through a deliberate manual dispatch from `main`, followed by the protected production environment approval. A manual deployment reruns backend, frontend, browser, and Flutter checks before publishing.

GitHub repository rules must be enabled by an administrator; workflow files cannot enforce server-side branch protection on their own. Configure rulesets for `develop`, `release`, and `main` to:

- Require pull requests and block direct pushes, force pushes, and deletion.
- Require all CI checks, including branch policy, backend, web-apps, mobile, security, dependency review (for PRs), and migration policy where applicable.
- Require review, dismiss stale approvals, and require approval of the latest reviewable push.
- Restrict `release` PR source to `develop`, and `main` PR source to `release`; the CI branch-policy check also enforces these routes.
- Limit bypass to a small break-glass maintainer group and audit every bypass.

Feature PRs target `develop`. Do not create alternate direct deployment branches. A branch not named `develop`, `release`, or `main` cannot publish or deploy images.

## Environments and approvals

Create GitHub Environments named `qa`, `staging`, `production`, `database-recovery-qa`, `database-recovery-staging`, and `database-recovery-production`. Store each environment's deployment secrets only in the corresponding GitHub Environment, not repository files. Configure independent hosts and MySQL databases for QA, staging, and production.

Required environment secrets:

| Secret | Purpose |
|---|---|
| `DEPLOY_HOST`, `DEPLOY_USER` | SSH deployment host and restricted deployment account |
| `DEPLOY_SSH_KEY`, `DEPLOY_KNOWN_HOSTS` | Host-verified SSH access; do not use `ssh-keyscan` at deploy time |
| `MYSQL_URL`, `MYSQL_USER`, `MYSQL_PASSWORD` | Environment-specific managed MySQL connection |
| `AUTH_JWT_SECRET_BASE64` | JWT signing key |
| `AUTH_MFA_ENCRYPTION_KEY_BASE64` | MFA secret encryption key |
| `AUTH_PII_ENCRYPTION_KEY_BASE64`, `AUTH_PII_LOOKUP_KEY_BASE64` | PII encryption and lookup keys |
| `MOCK_PAYMENT_WEBHOOK_SECRET` | Unique non-default mock callback secret; live payments remain disabled |

The remote Docker host must have a least-privilege GHCR pull credential installed in its Docker credential store, outside the repository and deployment bundle. Restrict the SSH account to the deployment directory and required Docker operations.

Configure `production` to require at least two named reviewers, prevent self-review, and disallow administrator bypass except for the documented break-glass path. Production cannot deploy from the automatic push trigger; an authorized operator must manually dispatch a production deployment from `main`, and the environment approval is also required. Configure QA and staging approvers according to the release process. The application image is tagged with the source commit SHA and never uses `latest`; record the resolved registry digest with each release and prevent retagging in the registry policy where supported.

## Validation and security gates

Pull requests and promotion pushes run:

- Java 25 Maven `verify`, including unit and MySQL/Testcontainers integration/migration tests.
- TypeScript checks, production builds, and Playwright tests for Admin and player web.
- Flutter analysis, tests, and a debug Android build.
- CodeQL, Trivy filesystem vulnerability/secret/misconfiguration scanning, and dependency review.
- Migration destructive-operation detection.

Images are built and pushed to GHCR only from the three deployment branches after required checks. Trivy scans the backend image before any environment job can deploy. Any failed validation prevents deployment.

Local pre-commit and pre-push hooks can be installed with `scripts/install-hooks.ps1` or `scripts/install-hooks.sh`. Pre-commit checks staged whitespace, likely secret files, and Flyway migration names. Pre-push runs the full backend/frontend/Flutter build and test script. Server-side CI remains authoritative because local hooks can be bypassed.

## Database migration and recovery gates

Flyway runs from the backend during startup. The migration policy scans the complete Flyway history and treats `DROP`, `TRUNCATE`, `DELETE FROM`, data `UPDATE`, table rename, and column drop/modify/change statements as requiring the target-specific protected `database-recovery-<environment>` approval before deployment proceeds. This conservative scan also covers an older unexecuted migration during a later manual deployment. While destructive statements remain in the migration history, refresh evidence references and obtain recovery approval for each environment deployment.

The current migration history is classified as destructive by this scan, so no environment deployment can pass until the target-specific recovery environments, evidence references, and required reviewers are configured. This is a fail-closed initial state, not evidence that a backup or restore has already been performed.

Before approving that gate:

1. Take a backup using the managed database's supported snapshot/backup process.
2. Verify backup completion and record its immutable ID or audit URL in `DB_BACKUP_VERIFICATION_REFERENCE` on the target's protected `database-recovery-<environment>` environment.
3. Restore that backup into an isolated recovery database, run integrity and application checks, and record the recovery run ID or audit URL in `DB_RECOVERY_TEST_REFERENCE` on that same target-specific environment.
4. A designated reviewer checks both references and approves the protected environment. The workflow rejects missing or identical evidence references.

Backups must be encrypted, access-controlled, retained according to the environment's recovery policy, and never copied into the repository or CI artifacts. Do not use production data for QA/staging recovery tests. Prefer additive, backward-compatible expand/migrate/contract changes; remove old columns only in a later approved migration after all deployed versions stop using them. The generic Compose deployment does not automate backups or destructive schema changes. GitHub cannot prove the contents of external backup/restore records; protected environment reviewers must verify the referenced evidence is current for the target database before approving.

## Docker deployment layout

`infrastructure/docker-compose.deploy.yml` runs a non-root backend, Admin static site, and player web static site. It expects a managed MySQL endpoint and does not provision a production database or Redis. The Admin and web containers proxy API and WebSocket traffic to the backend. The deployment workflow waits for `/api/v1/status` and both frontends before succeeding.

The remote host must provide Docker Compose v2, SSH, curl, outbound access to GHCR, TLS termination and certificates at an approved ingress/reverse proxy, and a firewall that limits direct host ports. Provision `/opt/sunset-bet` on each host and grant the restricted deployment account write access there before enabling the workflow. Only the backend status port is bound to loopback; web ports 8081 and 8082 are exposed for the ingress. Protect them behind TLS and appropriate network access controls.

## Backup and recovery operations

Use the managed MySQL provider's automated encrypted backups and point-in-time recovery where available. Set and test RPO/RTO targets per environment. Maintain a runbook with database restore steps, application image SHA, secret/key recovery procedure, DNS/ingress recovery, and post-restore reconciliation checks. Perform scheduled restore drills in an isolated account and keep evidence outside this repository. A backup is not considered verified until a restore has succeeded and the application has passed integrity and smoke checks against the restored copy.

Application rollback uses a previously approved image SHA through the same protected environment workflow. A code rollback does not roll back a Flyway schema. Schema recovery uses the verified database restore/forward-fix procedure, with ledger and betting immutability preserved.

## Real-money controls

The deployment Compose file explicitly sets `PAYMENTS_LIVE_ENABLED=false`; the backend `app.real-money-enabled` default is also false. Do not make either setting configurable through unreviewed branch variables. Real-money functionality remains disabled until regulatory and operational approval is documented. CI uses synthetic data only.
