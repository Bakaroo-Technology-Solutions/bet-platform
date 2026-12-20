# Sunset Bet functional and technical test review

**Execution date:** 2026-12-19 (America/New_York)  
**Purpose:** Record the test coverage found in the repository, commands executed in this environment, observed results, and unresolved verification gaps.  
**Data safety:** No production players, credentials, provider services, or real money were used. Existing integration fixtures use generated records and mock providers. MySQL integration tests are configured to use disposable Testcontainers databases.

## Execution summary

| Area | Command | Result | Interpretation |
|---|---|---|---|
| Backend unit tests | `mvn verify` in `bet-backend` (Surefire phase) | 63 tests; 0 failures; 0 errors; **9 skipped** | Executed tests passed. The skipped tests are Docker-dependent schema/notification tests; they are not passes. |
| Backend MySQL integration tests | Same `mvn verify` (Failsafe phase) | 28 tests; 0 failures; 0 errors; **28 skipped** | Not verified. Testcontainers could not find a Docker environment. |
| Backend package/build | Same `mvn verify` | `BUILD SUCCESS` | Compile/package/verification lifecycle succeeded; this does not establish the skipped integration tests. |
| Player web typecheck | `npm run typecheck` in `bet-web` | Command completed successfully | Static TypeScript check only. |
| Player web production build | `npm run build` in `bet-web` | Build completed successfully | E2E suite did not run. |
| Player web Playwright E2E | `npm run test:e2e` in `bet-web` | **Could not start**: `'playwright' is not recognized` | Installed `node_modules` does not contain the declared Playwright test runner. No E2E assertions ran. |
| Admin typecheck | `npm run typecheck` in `bet-admin` | Command completed successfully | Static TypeScript check only. |
| Admin production build | `npm run build` in `bet-admin` | Build completed successfully, with a chunk-size warning (579.76 kB JS) | Permission E2E source and Playwright configuration were added in this review; the E2E command could not launch because the local Playwright executable is absent. |
| Admin Playwright E2E | `npm run test:e2e` in `bet-admin` | **Could not start**: `'playwright' is not recognized` | Two permission-gating workflows are authored but no E2E assertions ran. |
| Flutter tests | `flutter test` and `flutter test --no-pub` in `bet-player` | **Unresolved / did not produce test output** | Both processes remained without output and were interrupted. No Flutter test can be marked as passed. |

The backend run used Java 25.0.2, Maven 3.9.6, Spring Boot 3.5.9, and Testcontainers 1.21.3. The Failsafe integration phase discovered the `*IT` classes and skipped them because no valid Docker environment was available. The web E2E command failed before Playwright launched because its local executable was absent.

## Coverage inventory

This section describes repository tests found and whether this execution actually ran them. “Unit passed” means the named unit/policy tests were included in the 63 executed Surefire tests. It does not claim end-to-end behavior beyond their assertions.

| Requested area | Existing test coverage | Execution status / gap |
|---|---|---|
| Authentication and authorization | `AuthenticationSecurityIT`, `TotpAndTokenTest`, `SensitiveActionPolicyTest` | Token/MFA policy unit tests executed; the 8 MySQL-backed authentication/security cases were skipped. No separately named authorization/Admin permission test class was found. |
| Player registration and identity verification | `PlayerOnboardingIT` | 5 integration cases skipped. No identity-verification decision workflow test ran. |
| Sports feed ingestion | `MockSportsDataProviderTest`, `SportsDataIntegrationIT` | Mock provider unit tests executed; 1 database integration case skipped. |
| Market lifecycle | `FootballMarketRulesTest`, `FootballMarketIntegrationIT`, `EventLifecycleTest` | Unit rules/transitions executed; 1 MySQL integration case skipped. |
| Odds changes | `OddsCalculationTest`, `OddsAcceptancePolicyTest`, `OddsConcurrencyIT` | Calculation and acceptance policy tests executed; 2 DB/concurrency cases skipped. |
| Bet placement | `BetSlipCalculationTest`, `BetPlacementConcurrencyIT` | Calculation tests executed; all 8 MySQL placement/idempotency/concurrency cases skipped. |
| Single bet settlement | `SettlementEngineTest`, `SettlementSchemaIT` | Settlement outcome calculation unit tests executed; settlement schema integration case skipped. |
| Accumulator settlement | `SettlementEngineTest` | Unit cases executed for accumulator push/half outcomes and payout arithmetic; no DB transaction test ran. |
| Cancelled events and voided selections | `SettlementEngineTest` | Unit cases executed for cancelled/postponed event voiding. A distinct partial/voided-selection persistence test was not found. |
| Result corrections / settlement retries | No dedicated correction/reversal/retry test found | **Missing.** No executed coverage for compensating correction journals, duplicate retry behavior, or restart recovery. |
| Wallet transactions / ledger | `LedgerPostingInvariantTest`, `FinancialLedgerIntegrationIT` | Ledger balance invariant unit tests executed; 1 financial MySQL integration case skipped. No executed wallet concurrency coverage. |
| Deposits | `MockPaymentProviderTest`, `DepositSeparationPolicyTest` | Mock provider and maker/checker policy unit tests executed. No deposit workflow MySQL integration or duplicate-deposit concurrency test found. |
| Withdrawals | No dedicated withdrawal lifecycle/concurrency test found | **Missing.** Concurrent withdrawal, reserve/release, provider completion, and retry cases are not covered by tests found. |
| Financial reconciliation | No reconciliation service test found | **Missing.** No test verifies matching, discrepancy resolution, audit preservation, or retry-safe reconciliation. |
| Responsible gambling | Some bet placement integration assertions in `BetPlacementConcurrencyIT` | 8 placement integration cases, including a self-exclusion/limit concurrency case, were skipped. No dedicated limit lifecycle/bypass unit suite found. |
| Fraud alerts | `FraudRulePolicyTest` | 3 risk-rule policy tests executed. No database case lifecycle/evidence/assignment integration test found. |
| Notifications | `NotificationTemplateTest`, `NotificationFrameworkTest` | 2 template unit tests executed; 3 database/framework cases skipped. No executed durable outbox retry/deduplication integration coverage. |
| Admin permissions | `bet-admin/e2e/permissions.spec.ts` adds allowed/denied navigation workflows; `ReportingControllerTest` covers the backend reporting controller | Controller tests ran; the new Admin browser tests could not launch because Playwright is not installed locally. Admin frontend permission behavior remains unverified in a browser. |
| Player web workflows | `bet-web/e2e/player.spec.ts` | Source contains registration, quoted bet, changed odds, expiry and offline scenarios. None ran because Playwright executable is missing. |
| Flutter functionality | `bet-player/test/localization_test.dart` | Two localization/calendar test cases exist but the Flutter test command did not finish or report results. No betting/wallet/auth mobile workflows were found in test files. |
| Scheduler overlap / multiple backend instances | No explicit multi-instance scheduler test found | **Missing.** No evidence that distributed lock behavior works across instances. |

## Concurrency review

| Scenario requested | Existing test evidence | Status |
|---|---|---|
| Simultaneous bet placements | `BetPlacementConcurrencyIT` contains duplicate retry, competing wallet bets, event/operator exposure, and responsible-gambling limit races. | Test code exists; all cases skipped without Docker. |
| Concurrent withdrawals | No test found. | Missing. |
| Duplicate deposits | No concurrency test found. | Missing. |
| Odds changing during placement | `OddsConcurrencyIT` exists and bet-placement tests reject reviewed stale odds. | Test code exists; 2 odds ITs and relevant placement ITs skipped. |
| Settlement retries | No dedicated retry/idempotency integration test found. | Missing. |
| Multiple scheduler instances | No multi-instance lock test found. | Missing. |

## Unresolved failures and blockers

1. **MySQL integration suite unverified:** Docker/Testcontainers cannot start in this environment. All 28 Failsafe integration cases were skipped (including the concurrency tests); this is an environment blocker, not a passing result.
2. **Player web E2E suite did not launch:** `npm run test:e2e` failed because the Playwright CLI was not installed in local `node_modules`. The test sources were not executed.
3. **Flutter test runner did not complete:** Both Flutter commands remained silent past the command wait window; they were interrupted. The reason was not established, so the test status is unresolved.
4. **Coverage gaps:** No tests were found for withdrawal lifecycle/concurrency, duplicate deposit races, reconciliation lifecycle, settlement correction/retry, or multi-instance scheduled-job locking. Admin permission Playwright scenarios have now been added, but remain unexecuted until dependencies/browser tooling are restored.
5. **Build warning:** Admin production bundle JS is 579.76 kB minified, above Vite's 500 kB warning threshold. Build still succeeded; no performance assertion was run.

## Recommended next verification

Run `mvn verify` in an environment with a working Docker daemon to execute disposable MySQL tests. Restore/install locked npm dependencies and browser binaries before running the Playwright suites in both web apps. Run `flutter test` in a healthy Flutter SDK environment. Add focused integration tests for deposits, withdrawals, reconciliation, settlement corrections/retries, and scheduler locking before treating those areas as verified. Keep every future report explicit about skips and infrastructure failures.
