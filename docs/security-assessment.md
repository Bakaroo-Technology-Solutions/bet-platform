# Sunset Bet security assessment

**Assessment date:** 2026-12-19  
**Scope:** Source-level assessment of the modular Spring backend, MySQL/Flyway design and transaction services, React Admin and player web clients, mobile source presence, CI and local infrastructure. The review focused on authentication and privileged sports, betting, payment, settlement and wallet APIs. It included static inspection and the test commands listed below; it was not a penetration test or production configuration review.

## Executive assessment

The project has several sound security foundations: short-lived HS256 access tokens with a database-backed active-session check, opaque rotating refresh tokens, account lockout, staff MFA, parameterized JDBC, player ownership checks in wallet and bet reads, financial idempotency and locking, signed/timestamped mock callbacks, and permission checks on financial and settlement actions. Live payments and real-money wagering are disabled in the current configuration.

Two code hardening changes were made during this review. The sports catalog controller no longer relies on a broad class-level OR permission for every write: catalog mutations are separately guarded from event mutations. The Admin UI no longer persists its bearer token in `sessionStorage`; it is held in memory. Regression tests for the sports route policies passed. These changes reduce risk but do not make the current scaffold release-ready for real-money or public production operation.

**Release recommendation: blocked for production or real-money use.** Principal blockers are the absence of production-grade API abuse controls and deployment security configuration, lack of a dependency scanner in CI, lack of tamper-evident audit storage evidence, and unexecuted database-backed financial/security tests in this environment. No production penetration test, live-provider verification, or production secrets/edge configuration was available.

## Findings by severity

### High

**H-01 — General API abuse controls are absent from the application and deployment definition (open; release-blocking).** Login, refresh and registration have database rate limits, and provider polling is throttled internally. There is no general per-account/IP/device request quota, body/request-size policy, or configured ingress/WAF rate limit in the repository. Public odds reads and `/ws/odds` are available without authentication and do not have an application-level connection/message budget. The local Docker Compose file does not define an ingress tier. This leaves availability and resource-consumption controls dependent on an unreviewed deployment environment. Add edge and application controls with explicit limits for authentication, public odds/WebSocket, expensive reports, search and provider callbacks; bound concurrent WebSocket sessions and message sizes. Do not use account-only limits that let an attacker trivially lock a victim out. **OWASP mapping:** API4 Unrestricted Resource Consumption; API6 Unrestricted Access to Sensitive Business Flows.

**H-02 — Financial and settlement integration/concurrency tests were not executed (open; release-blocking verification gap).** The repository contains Testcontainers integration tests for authentication, wallet/ledger, deposits/withdrawals, bet placement and odds concurrency, but `mvn verify` skipped all 28 Failsafe cases because Docker was unavailable. Duplicate payout, reversal/correction, callback replay races and multi-instance scheduler locking consequently remain unverified here. This is not evidence of a code exploit, but it blocks release assurance for operations that can move simulated balances and would later guard regulated funds.

**H-03 — Audit records are database-resident without demonstrated tamper evidence or independent retention (open; release-blocking operational control).** Business code inserts audit rows, and the reviewed paths do not expose an application endpoint to edit or delete them. The repository does not define a restricted append-only database role, immutable external log sink, integrity chaining/signatures, backup retention, or privileged DBA access monitoring. A party with write access to the application database can potentially alter both transaction and audit rows. Before any financial operation, export security/financial audit events to access-separated, retention-locked storage and prove alerting/restore controls.

### Medium

**M-01 — Sports administration authorization was over-broad (remediated).** `SportsCatalogController` originally applied `SPORT_CATALOG_MANAGE OR SPORTS_MANAGE OR EVENTS_MANAGE` to every method. That permitted a principal with event-only authority to invoke catalog mutations such as sport, country, competition and team writes. Catalog mutations now require `SPORT_CATALOG_MANAGE` or `SPORTS_MANAGE`, and event create/schedule/transition requires `EVENTS_MANAGE`. `SportsCatalogAuthorizationTest` checks the route-level policies. The two regression tests passed; an HTTP authorization integration test was not run. **OWASP mapping:** API5 Broken Function Level Authorization.

**M-02 — Admin bearer credential persisted in browser session storage (remediated).** Admin previously wrote the entered bearer token to `sessionStorage`, where same-origin scripts can read it and where it survives component teardown. It now remains in component memory and requires re-entry after reload. Player web credentials were already memory-only. An Admin browser assertion was added, but Playwright could not run because the local CLI/browser installation is missing. Continue to prevent DOM injection and apply a restrictive production CSP.

**M-03 — No production browser security-header or TLS policy is defined (open deployment gate).** Spring Security defaults provide some headers, but the repo has no production reverse-proxy/hosting configuration specifying HSTS behavior, CSP, `frame-ancestors`, referrer policy, TLS minimum/cipher policy, trusted proxy behavior or cache policy for authenticated APIs. Default development WebSocket origins are localhost and production allowlisting must be explicitly supplied. Validate the deployed origin policy and header set before release. A CSP should be designed to fit the actual Vite hosting and API origins rather than copied blindly.

**M-04 — Dependency vulnerability coverage is incomplete (open release gate).** Offline `npm audit` reported zero advisories for the Admin and player-web lockfiles. This is not a complete or fresh Software Composition Analysis result. The CI workflow has no Maven dependency vulnerability scan, no dependency review gate, and no container image scan. Add online/current advisory scanning (for Maven, npm and the built image) and fail protected builds for agreed severity thresholds. No dependency vulnerability can be claimed confirmed from the available offline scan.

**M-05 — JWT audience is not validated (low/medium future integration risk).** The issuer validates signature, issuer, standard time claims, `sid`, and live user/session state. The token has no audience claim and the decoder has no audience validator. Within this single backend this is not a confirmed cross-service acceptance bug; if another component later shares the HMAC key, token substitution across consumers becomes easier. Add an explicit audience before introducing another token consumer, and keep signing keys isolated.

**M-06 — In-memory admin token handling reduces persistence but does not protect against active same-origin script execution (residual).** XSS was not found in the reviewed React sources (no `dangerouslySetInnerHTML` or raw `innerHTML`; dynamic table content is rendered as React text). React escaping is helpful, not a substitute for CSP and dependency hygiene. Any future unsafe HTML rendering or compromised script can act with the active Admin token.

### Low / informational

**L-01 — Current callback adapter is mock-only.** The public callback routes are intentionally unauthenticated at the HTTP layer and rely on provider signature verification, timestamp checks, event ID/payload deduplication, amount/currency/reference matching, and durable callback rows. This is appropriate for a webhook pattern only if every real adapter implements cryptographic verification and key rotation. `ManualEthiopianBankProvider` rejects callbacks; live provider adapters are absent and live payments are disabled. MySQL callback replay/concurrency tests exist but were skipped in this run.

**L-02 — CSRF is disabled for the stateless bearer API.** Reviewed browser clients send bearer tokens in the `Authorization` header and do not use ambient auth cookies, so the usual cookie-based CSRF threat does not currently apply. Keep this assumption true. If cookie auth is introduced, enable CSRF tokens and origin validation; do not rely on `SameSite` alone. **OWASP mapping:** CSRF Cheat Sheet deployment model.

**L-03 — No source-level SQL injection, mass-assignment or direct XSS issue was confirmed in the reviewed paths.** JDBC values are parameter-bound; dynamic SQL fragments in reporting are selected from server-defined report metadata and allow-listed sort columns. Request DTOs expose explicit fields instead of binding persistence entities. Dynamic UI values use normal React rendering. This static review is not a substitute for fuzzing and database-backed execution.

**L-04 — No present SSRF sink was identified.** The checked code does not fetch a client-supplied URL. Current sports/payment adapters are mock/manual. Reassess URL allowlisting, DNS/IP validation, redirect behavior and egress policy when licensed provider HTTP adapters are introduced.

## Control review matrix

| Area | Assessment |
|---|---|
| Broken authentication | No direct bypass identified. Login and reset paths have throttling; passwords use BCrypt cost 12; staff require MFA. DB-backed auth IT cases were not executed. |
| Broken access control / privilege escalation | Confirmed sports write-scope defect fixed. Role assignment excludes SUPER_ADMIN, requires independent approval, MFA for staff, and prevents assignment beyond the actor's permissions except out-of-band SUPER_ADMIN. Security integration cases were not executed. |
| Object-level authorization | Wallet/deposit/withdrawal views and bet/session operations derive the actor ID from JWT and include owner predicates. Admin finance queues are permission-gated. No confirmed BOLA found in sampled endpoints; broad endpoint fuzzing remains undone. |
| JWT | Fixed HS256 algorithm and >=32-byte key enforcement; issuer/time claims and live session are checked. `sid` is mandatory. Audience is absent. Refresh token values are stored hashed, rotate, and are revoked on reuse. |
| Session hijacking | Refresh token rotation, revocation, account-state checks and five-minute access TTL exist. Admin storage issue fixed. Bearer tokens remain susceptible to active XSS/endpoint compromise; WebSocket auth semantics require deployment-specific review. |
| SQL injection | No confirmed injection in reviewed paths. Queries are parameterized; report select/from/order fragments are server-owned and report sort columns allow-listed. |
| XSS | No unsafe HTML sink found in reviewed React files. Production CSP is not specified. Browser E2E suite unavailable. |
| CSRF | Disabled in Spring; justified only by Authorization-header bearer auth with no cookie session. Revisit if cookie auth or cross-origin credential mode is added. |
| SSRF | No present arbitrary URL fetch found. Future adapters need an explicit egress allowlist and redirect/DNS protections. |
| Mass assignment | Explicit validation DTOs are used for financial and administrative mutations; no entity binding found. |
| API abuse / rate limits | Auth and registration rate limits exist. No global endpoint/WebSocket/ingress budgets found; release-blocking operational gap H-01. |
| Webhook replay | Signature, timestamp, provider/event uniqueness and payload hash checks exist in the mock workflow; live providers are disabled. Integration tests skipped. |
| Financial manipulation / double payout | Transactional ledger APIs, state guards, idempotency and journal keys are present. High-value DB concurrency scenarios are not verified in this environment. |
| Race conditions | Bet placement locks exposure guard, event, slip and wallet; wallet operations lock rows; unique indexes protect idempotency. Multiple-instance scheduler tests and DB execution are outstanding. |
| Secrets | JWT/MFA keys fail startup when missing/short; PII key sizes are checked on use. Local database and mock callback defaults are explicitly development-only. Production profile/secret-manager enforcement is not supplied in this repo. Never deploy those local defaults. |
| Sensitive data | PII encryption and keyed lookup exist. Admin endpoints intentionally return limited financial/player attributes. Verify TLS, DB encryption/backups, log scrubbing and exports in deployment. |
| Audit integrity | Business and security audit writes exist; independent immutable storage is not configured (H-03). |
| Admin privilege escalation | Maker-checker and role-boundary checks were found; sports route scope fixed. HTTP-level negative permission tests still need execution. |

## Validation performed

- `mvn test` after remediation: **65 tests, 0 failures, 0 errors, 9 skipped**. The two new `SportsCatalogAuthorizationTest` cases executed and passed. Nine skips are Docker-dependent.
- `mvn verify` before the final authorization regression was added: unit phase had 63 tests, 9 skipped; Failsafe discovered and skipped all 28 MySQL/Testcontainers integration cases because Docker was unavailable.
- Admin `npm run typecheck` and `npm run build` completed after the session-token change; build retains a Vite large-chunk warning.
- `npm audit --offline` in `bet-admin` and `bet-web`: each reported 0 vulnerabilities using the available local advisory state. This is not a current online full-stack SCA scan.
- Admin and player-web Playwright commands were not executable because `node_modules` lacked the Playwright CLI. No browser security regression was marked passed.
- Flutter was outside this source-level assessment; the prior test run could not complete in this environment.

## OWASP guidance applied

The review used the [OWASP API Security Top 10 2023](https://owasp.org/API-Security/editions/2023/en/0x00-header/) categories for object-level and function-level authorization, resource consumption, sensitive business flows, SSRF and unsafe API consumption, and the [OWASP JWT Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/JSON_Web_Token_Cheat_Sheet.html) and [CSRF Prevention Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Cross-Site_Request_Forgery_Prevention_Cheat_Sheet.html) for token/session and browser threat assumptions.

## Release conditions

Do not enable live payments or real-money betting until H-01 through H-03 are closed, the skipped MySQL integration/concurrency tests pass in CI, current Maven/npm/container SCA is attached to the release, production TLS/CSP/origin and secret-management controls are reviewed, and an independent penetration test covers wallet, settlement, callbacks, player object ownership and administrative authorization.
