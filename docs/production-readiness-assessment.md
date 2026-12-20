# Sunset Bet production readiness assessment

**Assessment date:** 2026-12-19  
**Recommendation:** **NO-GO for production release involving players, external payments, or wagering; NO-GO for real-money activation.**  
**Scope:** Independent repository evidence review of the backend modules, Flyway schema, Admin, player web/mobile source, CI/deployment configuration, existing security/performance/test reports, and documented regulatory/operational controls. No production environment, external provider, regulator, or GitHub organization settings were available for inspection. No production data, secrets, or money were used.

## Decision

The code contains meaningful domain and control implementations, and real-money/payment flags default to disabled. That is not enough to demonstrate production readiness. Critical financial correctness and release authorization remain unverified. MySQL-backed concurrency tests did not execute, important workflow tests are absent, no live provider adapters or licensing/contract evidence are present, and repository documentation itself gives contradictory descriptions of the software. Do not enable real-money wagering or live payments.

| Readiness dimension | Decision | Evidence basis |
|---|---|---|
| Software for real-money production | **NO-GO** | Financial and concurrency invariants are not demonstrated end to end; material tests are skipped or missing; production security and operational controls are not evidenced. |
| Regulatory and operational authorization | **NO-GO / NOT EVIDENCED** | No regulator approval, legal market authorization, provider agreement, data license, signed operational approval, or production recovery evidence was found in the repository. |
| Simulated development | **GO with restrictions** | Local/mock configuration and synthetic fixtures are present. Keep this isolated from real payment rails and production personal data. |

“Not evidenced” means this assessment did not find documentary proof; it does not claim an approval or agreement does not exist outside the repository. External evidence must be reviewed by the authorized business, compliance, and operations owners before release.

## Assessment by area

| Area | Assessment |
|---|---|
| Functional completeness | **Not production-complete.** Backend code exists for identity, customer onboarding, sports, markets, odds, bet placement, settlement, ledger, payments, risk, RG, notifications, reporting and operations. However, README and architecture still call the product shells and say betting/wallet/payment functions are not implemented, while several production workflows are mock-only or have test gaps. This prevents a reliable approved-scope baseline. |
| Financial integrity and reconciliation | Balanced immutable journal posting, database immutability triggers, idempotency checks and read-only reconciliation logic are present in source. The relevant database integration test did not execute; there is no current executed evidence that all wallet balances reconcile to journals and betting/payment records, or that duplicate debits/refunds/payouts remain impossible under MySQL concurrency and retry. **Unverified; release-blocking.** |
| Bet placement | Server-side checks, locking, idempotency and ledger posting are implemented. Test source includes simultaneous placement cases, but integration cases were skipped. No production-level proof exists for atomicity, stale-price rejection, cutoff behavior, and liability limit behavior under concurrent real MySQL transactions. |
| Odds and settlement | Versioned odds and settlement rules, status guards, append-only results, correction revisions and compensating ledger postings exist. Unit tests cover calculation cases, but DB settlement integration was skipped and correction/retry idempotency is identified as missing. Complete settlement correctness is **not demonstrated**. |
| Player eligibility and responsible gambling | Registration and eligibility checks, restrictions and backend bet controls are present. Relevant integration/bypass tests were skipped and dedicated limit lifecycle coverage is missing. Withdrawals/support during self-exclusion and restriction suppression need end-to-end verification. |
| Fraud and risk | Rule-based policy tests executed according to the test report; database case lifecycle, evidence authorization, false-positive handling and consequential human-review workflows are not demonstrated by executed integration evidence. Shared signals must remain non-conclusive as specified. |
| Authentication and authorization | Source includes JWT/session checks, refresh rotation, MFA and permission guards; two route-policy unit regressions are recorded as passing. HTTP/database-backed negative access tests were skipped or absent. Browser permission tests did not run. |
| Privacy | PII encryption and access checks are described in source/security report. No production key-management, database/backups encryption, retention/deletion policy execution, log/export review, or deployed TLS evidence was available. Privacy readiness is unverified. |
| Regulatory readiness | No regulatory approval or documented authorization for the intended market was located. Software flags being false are necessary but not approval evidence. |
| Payments and sports data | Mock/manual providers exist; live payment adapters are absent/disabled and no provider agreement or sports data license is documented. Production payment and sports data use cannot be authorized from repository evidence. |
| Operations, monitoring, backup and DR | Workflow files define deployment and fail-closed recovery evidence variables, but deployment environments, GitHub protection rules, named reviewers, secrets, hosts, monitoring/alert routes, backups, restore drills, RPO/RTO and runbooks were not verified. The deployment guide itself says these external settings/evidence must be configured. |
| Testing, performance and security | Backend unit tests and web builds have partial pass evidence; MySQL ITs were skipped, web Playwright did not launch, Flutter test execution was unresolved. No verified capacity/SLO exists. The performance report describes a global exposure lock, in-memory WebSocket fanout and event settlement bulk transaction as likely bottlenecks. Existing security report records open rate-budget, external audit-boundary and production ingress/SCA gaps. |
| Admin and player experience | Admin and web build/typecheck succeeded per existing reports, but browser E2E did not run. Flutter tests did not complete. No demonstrated end-to-end user journey across registration, verification, bet, settlement and financial support is available. |

## Unresolved findings

### CRITICAL — C-01 Financial correctness and duplicate transaction prevention are not proven

**Description:** The source has good accounting controls, but there is no executed database-backed evidence that wallet balances reconcile and that duplicate debits, refunds, reversals and payouts are prevented through retries and concurrent transactions. The test report says all 28 Testcontainers integration cases were skipped; the financial ledger integration case and bet placement/odds/settlement concurrency cases are among them. Reconciliation has no service test listed. Settlement correction/retry assertions are specifically called out as missing.

**Business impact:** A double debit, missed credit, duplicate refund/payout, or ledger-wallet divergence can cause direct financial loss, incorrect player claims, unreliable financial reporting and inability to close books.

**Supporting evidence:** `docs/test-execution-report.md` (backend integration/concurrency and reconciliation coverage); `docs/financial-chart-of-accounts.md` and `docs/financial-reconciliation.md` (design claims, not execution evidence); `bet-backend/src/main/java/com/sunsetbet/modules/ledger/LedgerPostingService.java`; `bet-backend/src/main/java/com/sunsetbet/modules/ledger/FinancialReconciliationService.java`; `bet-backend/src/main/java/com/sunsetbet/modules/settlement/SettlementEngine.java`; `bet-backend/src/test/java/com/sunsetbet/modules/ledger/FinancialLedgerIntegrationIT.java`; `bet-backend/src/test/java/com/sunsetbet/modules/betslip/BetPlacementConcurrencyIT.java`; `bet-backend/src/test/java/com/sunsetbet/modules/odds/OddsConcurrencyIT.java`.

**Recommended remediation:** Run the full MySQL/Testcontainers suite in a supported Docker CI environment with zero skipped financial integration cases. Add executed tests for duplicate deposit callback/reference races, concurrent withdrawals and fund release, duplicate settlement/payout retries, corrected settlement compensation, reconciliation of all journal/wallet/source records, and restart recovery. Independently inspect actual DB state and posting reports in the test run. Keep real-money disabled until all assertions pass and are reviewed.

**Required verification:** Attach immutable CI run links and SQL/test evidence demonstrating balanced per-currency journals, wallet-to-ledger equality, source-to-journal cardinality, and exactly-once monetary effects under concurrent retry. Include a clean rerun and documented reconciliation output.

### CRITICAL — Regulatory authorization, provider contracts and sports data rights are not evidenced

**Description:** Repository documentation requires regulatory and operational approval but contains no approval artifact, market authorization decision, licensed payment-provider/bank agreement, or licensed sports-data contract. Implemented providers are mock/manual, and live processing is disabled. No production operator/provider integration has been reviewed.

**Business impact:** Enabling wagering or real payments without documented authorization, provider security review and data rights can expose the business and customers to unlawful or unsupported operation, payment loss, service interruption and disputes.

**Supporting evidence:** `README.md`; `docs/architecture.md`; `docs/financial-chart-of-accounts.md`; `docs/cicd-deployment.md`; `bet-backend/src/main/java/com/sunsetbet/modules/sportsdata/MockSportsDataProvider.java`; payment-provider implementation/test inventory in `bet-backend/src/main/java/com/sunsetbet/modules/wallet/` and `bet-backend/src/test/java/com/sunsetbet/modules/wallet/`. No approval/contract/license documents were found in `docs/` or deployment configuration.

**Recommended remediation:** Obtain and retain controlled, reviewable evidence from authorized legal/compliance/business owners for the target jurisdiction, operating entity, product scope, payment provider(s), banks and sports-data rights. Review each provider's callback/authentication, settlement, dispute, outage and data-retention responsibilities. Record the approval owner, scope, date and expiry/revalidation conditions. Do not store confidential contracts or personal data in source control; link to approved secure records.

**Required verification:** Compliance/legal sign-off that explicitly identifies allowed countries, product and money flows; executed provider agreement and security due diligence; active sports data license covering displayed and betting use; operational acceptance signatures. Separately confirm the deployable runtime still rejects live functionality absent the approved feature gate.

### HIGH — Major end-to-end workflow and concurrency tests are incomplete or unexecuted

**Description:** Existing coverage is uneven. There are no dedicated withdrawal lifecycle/concurrency, duplicate deposit race, reconciliation lifecycle, settlement correction/retry or multi-instance scheduler locking tests listed. MySQL integration tests were skipped; Playwright binaries were missing; Flutter commands did not complete. These are not passes.

**Business impact:** Functional regressions, broken authorization, lost notifications and unsafe financial state transitions may survive release, while the product’s most consequential user journeys have not been exercised end to end.

**Supporting evidence:** `docs/test-execution-report.md`; test files under `bet-backend/src/test/java/`; `bet-admin/e2e/permissions.spec.ts`; `bet-web/e2e/player.spec.ts`; `bet-player/test/localization_test.dart`.

**Recommended remediation:** Close the missing suites, provision reproducible test dependencies and database services in CI, and require all test jobs to execute rather than silently skip. Add explicit assertions for Admin API permission denials and user ownership. Publish coverage and test artifacts with failed/skipped case counts.

**Required verification:** Successful protected-branch run with backend unit + MySQL integration, both Playwright suites, Flutter analyze/test, and no unexplained skips. Demonstrate positive and negative flows with synthetic players/funds only.

### HIGH — Production deployment and disaster recovery controls are only specified, not evidenced

**Description:** Workflow YAML describes branch routes, environment approvals and recovery evidence gates. This repository cannot prove GitHub branch rules, protected-environment reviewers, repository/org secrets, hosts, firewall/TLS ingress, monitoring, backup configuration, restore success or tested operational runbooks. Migration history is classified destructive by the migration gate, so evidence/reviewer configuration is a prerequisite.

**Business impact:** An unauthorized or unsafe deployment, unrecoverable database failure, secret exposure, prolonged outage or incompatible migration could affect every financial and betting record.

**Supporting evidence:** `docs/cicd-deployment.md` explicitly says repository rules must be enabled and recovery references reviewed externally; `.github/workflows/deploy.yml`; `scripts/ci/require-recovery-evidence.sh`; `scripts/ci/check-migrations.py`; `infrastructure/docker-compose.deploy.yml`.

**Recommended remediation:** Configure and independently verify protected branches/environments and named reviewers; prove least-privilege secrets and host access; define TLS, firewall, monitoring, alerting, retention and incident response; execute encrypted backup and isolated restore drills against each target; set and meet RPO/RTO; verify post-restore ledger/reconciliation checks. Keep destructive migration approval fail-closed.

**Required verification:** Protected-setting export or admin evidence, deployment dry-run with approved environment, secret scan, external monitoring/alert test, dated backup and restore run IDs, and recovery owner sign-off. No production secrets should be supplied to this assessment or committed.

### HIGH — Independent audit integrity and broad abuse controls remain unresolved

**Description:** Database triggers protect several audit tables from update/delete, but no independently controlled append-only/tamper-evident audit sink, retention lock or restore evidence is demonstrated. The existing security review also identifies the absence of general API, WebSocket and ingress abuse budgets. These require deployment-level evidence and tested controls.

**Business impact:** Privileged actions or consequential financial changes may not be independently reconstructable after privileged database compromise; public endpoints may be exhausted or abused at scale.

**Supporting evidence:** `docs/release-blocking-security-findings.md` H-01 and H-03; `docs/security-assessment.md`; immutable trigger definitions in `bet-backend/src/main/resources/db/migration/V1__foundational_domain_schema.sql` and `V2__secure_identity_and_authorization.sql`.

**Recommended remediation:** Export security, finance and administrative audit events to a separately permissioned append-only/tamper-evident store with access monitoring and retention controls. Define endpoint-, account-, IP/device-, and WebSocket-aware budgets at application and ingress layers, avoiding lockout-based denial of service. Test alerting and bypass resistance.

**Required verification:** Demonstrate restricted database roles, externally retained audit events and tamper detection/restore; load/abuse tests showing configured rate limits and alerts while preserving legitimate recovery and payment callbacks.

### HIGH — Provider freshness and production feed operation are not demonstrated

**Description:** The provider-independent framework and mock provider exist, but there is no licensed production adapter or operational evidence for provider outage detection, data freshness, duplicate/out-of-order updates and safe automatic market suspension under real feed behavior.

**Business impact:** Stale odds or incorrect event state could lead to invalid accepted bets, disputes and avoidable liability.

**Supporting evidence:** `bet-backend/src/main/java/com/sunsetbet/modules/sportsdata/MockSportsDataProvider.java`; `bet-backend/src/main/java/com/sunsetbet/modules/sportsdata/SportsDataIngestionService.java`; `bet-backend/src/main/java/com/sunsetbet/modules/odds/OddsFeedSafetyService.java`; provider integration tests in `bet-backend/src/test/java/com/sunsetbet/modules/sportsdata/` and `bet-backend/src/test/java/com/sunsetbet/modules/odds/OddsConcurrencyIT.java` (integration execution skipped); `docs/sports-data-integration.md`.

**Recommended remediation:** Connect only a contracted/licensed provider through the documented port; validate provider clocks, event mappings, replay/order handling, freshness and suspension thresholds against provider sandbox/replay data. Wire feed-health alerts and operator recovery procedures.

**Required verification:** Signed licensing and provider evidence, sandbox certification results, fault-injection tests for stale/out-of-order/duplicate/outage paths, and production-like alert/suspension drill with no real wagers.

### MEDIUM — Architecture and product-scope documentation is materially inconsistent

**Description:** `README.md` and `docs/architecture.md` say only shells are present and that bet, account, wallet, payment and several architecture functions are not implemented. The tree contains those modules and extensive implementation docs. This assessment cannot infer which specification or code is authoritative.

**Business impact:** Reviewers, operators and future changes may assume functionality or controls are absent/present incorrectly; stale statements can undermine approval, test planning and incident response.

**Supporting evidence:** `README.md`; `docs/architecture.md`; implementation docs including `docs/bet-slip.md`, `docs/settlement-engine.md`, `docs/financial-chart-of-accounts.md`, and corresponding source modules.

**Recommended remediation:** Establish one signed-off capability/status inventory mapping each approved requirement to implemented code, tests, operational controls and known exclusions. Update README/architecture and preserve a release-specific traceability matrix.

**Required verification:** Product, engineering, security and compliance review of the same versioned matrix; automated links/checks where practical; no contradictory claims in release documentation.

### MEDIUM — No verified capacity or production SLO; known bottlenecks need measurement

**Description:** No production capacity limit is established. The performance assessment reports no usable backend/database benchmark and identifies a globally locked exposure guard with history aggregation, in-memory WebSocket fanout, and large per-event settlement transactions as likely bottlenecks.

**Business impact:** Event-start surges or settlement batches may increase latency, contention or outages and delay financial operations.

**Supporting evidence:** `docs/performance-scalability-assessment.md`; `bet-backend/src/main/java/com/sunsetbet/modules/betslip/BetSlipService.java`; `bet-backend/src/main/java/com/sunsetbet/modules/settlement/SettlementScheduler.java`; `bet-backend/src/main/java/com/sunsetbet/modules/odds/OddsWebSocketConfiguration.java`; `scripts/perf/sunset-bet-load.js`.

**Recommended remediation:** Benchmark on production-like isolated infrastructure with synthetic data and realistic bursts, feed churn, websocket populations and settlement volume. Set SLOs and capacity targets, profile/optimize exposure accounting and settlement chunking, then test restart and provider/database failure recovery.

**Required verification:** Reproducible test reports for latency/throughput, DB pool/query/lock waits, CPU/memory, websocket fanout, job duration and failure recovery at agreed load, with headroom and sizing signed off by operations.

### LOW — Admin bundle and player experience remain insufficiently verified

**Description:** Admin production bundle exceeded the Vite 500 kB warning threshold in the prior report. Web browser E2E could not launch and Flutter tests did not complete, so responsive, accessible and localization-critical journeys remain unverified.

**Business impact:** Slow initial loads on constrained devices and user-facing errors in critical account, betting or financial flows may go undetected.

**Supporting evidence:** `docs/test-execution-report.md`; `bet-admin/`; `bet-web/`; `bet-player/`.

**Recommended remediation:** Run browser/mobile suites on supported CI runners, test Android devices/networks representative of target users, and split/lazy-load Admin routes where measurements justify it. Verify accessibility and reviewed Amharic/English/Tigrinya translations for wagering, finance and responsible gambling.

**Required verification:** Executed test artifacts, accessibility review, target-device/network performance measurements and translation sign-off before public launch.

## Evidence limitations and release conditions

This was a source/configuration/documentation assessment, not a penetration test, regulatory opinion, provider certification, production database reconciliation, live deployment review or capacity benchmark. The test execution report records unit/backend build success but also skipped database tests, unlaunched Playwright tests and unresolved Flutter execution. The observed test report is not evidence that the skipped suites passed.

Before any real-money activation, close every CRITICAL and HIGH finding, resolve the MEDIUM scope/documentation issues, and obtain independent sign-off for software, regulatory authorization and operational readiness as separate decisions. Verify the effective production configuration and demonstrate that payment and wagering remain disabled by default and cannot be activated through an unapproved branch, secret or runtime configuration change.
