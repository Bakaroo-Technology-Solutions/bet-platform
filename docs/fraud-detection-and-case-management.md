# Fraud detection and compliance case management

Sunset Bet fraud monitoring is a configurable review queue. Rules create immutable alerts and open cases; a match alone never blocks an account, reserves or withholds funds, changes accepted odds, affects a bet, or determines fraud. Consequential account, financial, betting, or compliance decisions require an authorized human workflow and its existing controls.

## Signals and reason codes

| Rule | Reason code | Source and interpretation |
|---|---|---|
| `ACCOUNT_CREATION_NETWORK_CLUSTER` | `POSSIBLE_ACCOUNT_CREATION_CLUSTER` | Several registrations share a keyed registration network fingerprint. Shared household, carrier, or public networks are common. |
| `DUPLICATE_IDENTITY_CANDIDATE` | `POSSIBLE_DUPLICATE_IDENTITY` | Keyed first/last-name and birth-date match; coincidental matches require review. |
| `SHARED_DEVICE_ACCOUNTS` | `SHARED_DEVICE_REVIEW` | Device labels are a weak signal and can be generic or shared. |
| `SHARED_NETWORK_ACCOUNTS` | `SHARED_NETWORK_REVIEW` | Shared IP/network use is not evidence that accounts have a common controller. |
| `UNUSUAL_LOGIN_ACTIVITY` | `MULTIPLE_LOGIN_NETWORKS` | Multiple source networks for a user; travel and mobile networks can explain this. |
| `ACCOUNT_TAKEOVER_INDICATOR` | `FAILED_LOGIN_THEN_DISTANT_SUCCESS` | Denied login attempts followed by success from another network; investigate session context. |
| `DUPLICATE_DEPOSIT_REFERENCE` | `REPEATED_PAYMENT_REFERENCE` | Provider callback reference repeats, or a player/provider submits a reference already attached elsewhere. |
| `SUSPICIOUS_PAYMENT_PATTERN` | `REPEATED_HIGH_VALUE_DEPOSITS` | Repeated requests at the current configurable count threshold; amount threshold is currently a conservative fixed ETB 10,000 development rule. |
| `UNUSUAL_WITHDRAWAL_ACTIVITY` | `REPEATED_WITHDRAWAL_REQUESTS` | Repeated requests in the configured window; not grounds to delay a valid withdrawal. |
| `INCONSISTENT_IDENTITY_INFORMATION` | `REPEATED_IDENTITY_REJECTIONS` | Repeated identity verification rejection decisions; compliance reviewer must examine each reason. |
| `RESTRICTION_BYPASS_ATTEMPT` | `RESTRICTION_BYPASS_ATTEMPT` | Betting eligibility rejection attempts are recorded with reason codes, then counted over the configured window. Eligibility enforcement remains separate. |
| `COORDINATED_BETTING_PATTERN` | `COORDINATED_OUTCOME_ACTIVITY` | Many accounts choose a shared outcome in a short window; popular outcomes naturally cluster. |

Rule rows in `fraud_detection_rules` configure enabled state, count threshold, time window, priority, and optimistic version. Changes are permission-checked and audited. Signal metadata is allowlisted and excludes raw PII, credentials, payment references, IP addresses, and device labels. Network and identity matching uses keyed fingerprints where persisted; session records already contain operational network/device data, but fraud case summaries do not expose them.

## Case lifecycle

`OPEN` → `ASSIGNED` → `INVESTIGATING` → `ESCALATED` → `RESOLVED` or `DISMISSED`. Direct transitions are constrained by `FraudRulePolicy`; terminal cases cannot be reopened or edited. Every transition uses the case version to reject stale concurrent updates and requires a reason code for resolution/dismissal. Assignment is limited to active staff with `FRAUD_CASE_MANAGE`. Evidence descriptions and resolution notes are encrypted with the configured PII key service; safe metadata accepts only bounded scalar values. Evidence and case history are append-only. Alert, evidence, signal, and case-history deletion is blocked by database triggers.

## Access and API

The Admin API is under `/api/v1/admin/fraud`:

- `GET /alerts`, `GET /cases` require `FRAUD_ALERT_READ`; `GET /cases/{id}` (which decrypts notes and evidence) requires both `FRAUD_ALERT_READ` and `FRAUD_CASE_MANAGE`.
- `POST /cases/{id}/assignment`, `/transition`, `/evidence` require `FRAUD_ALERT_READ` and `FRAUD_CASE_MANAGE`.
- `GET /rules`, `PUT /rules/{key}` require `FRAUD_RULES_MANAGE`.

New permissions are assigned to risk, compliance, and super-admin roles; auditors receive alert and case-list read access without access to decrypted investigation evidence. Backend authorization is authoritative; hiding navigation is not security enforcement. PII detail access is audited. Staff should add only necessary investigation information and external evidence references, not duplicate identity documents into case notes.

## Processing and limits

A Spring Scheduler runs rule scans (default 60 seconds). A process-local overlap guard prevents local overlap; unique signal and alert keys make retries/restarts idempotent across instances. A scan failure logs the failure and does not change customer or financial state. Dedupe windows avoid creating repeated alerts for a continuously matching aggregate. Retain fraud records only under the organization’s approved legal retention schedule; do not put secrets or copied production records into development fixtures.

The current module is rules-based triage, not a validated fraud model. Thresholds need operational calibration against reviewed outcomes and false positives before production use. No rule in this initial implementation should be treated as a legal finding or used as the sole basis for an adverse decision.
