# Release-blocking security findings

**Status: release blocked for production and real-money operation.** This list separates confirmed code defects (now remediated) from outstanding assurance and deployment gates. A successful compile or unit-test run does not close a skipped integration test.

| ID | Severity | Finding | Status | Required closure evidence |
|---|---|---|---|---|
| H-01 | High | No repository-defined general API, public WebSocket, or ingress abuse budgets. | Open | Add tested rate/concurrency/request-size controls at app and edge; demonstrate legitimate traffic and abuse limits without allowing easy victim account lockout. |
| H-02 | High | Financial/authentication/settlement MySQL integration and concurrency suites were skipped because Docker was unavailable; settlement correction/retry and several concurrency cases also need dedicated assertions. | Open | Add any missing callback replay, duplicate payout/correction, withdrawal/deposit race and settlement retry tests; then show CI `mvn verify` with no skipped Testcontainers cases. |
| H-03 | High | Audit history has no demonstrated independent append-only/tamper-evident retention boundary. | Open | Show restricted DB grants plus immutable external audit sink, retention lock, alerting and restore evidence. |
| M-03 | Medium | Production TLS, CSP, security headers, trusted proxy and WebSocket-origin policy are not defined in repository deployment config. | Open | Production ingress config and automated header/origin checks. |
| M-04 | Medium | No current full SCA in CI (Maven and container scans absent; npm offline audit only). | Open | Attach current Maven/npm/container results and make severity policy a protected CI gate. |
| M-01 | Medium | Sports catalog writes were guarded by a broad OR permission. | **Remediated in source** | Route-specific annotations and two JUnit regression tests passed. Still run HTTP-level authorization tests in DB-backed CI. |
| M-02 | Medium | Admin token was persisted in sessionStorage. | **Remediated in source** | Token now lives in memory; Playwright storage regression added but browser suite remains unexecuted. |

The live payment and real-money paths remain disabled. Keep them disabled until every open high-severity item and the deployment/release gates above have evidence of closure.
