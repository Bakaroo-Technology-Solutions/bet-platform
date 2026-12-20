# Player registration and onboarding

## Boundaries and data protection

`modules.customer` owns registration, customer profile, identity-verification cases, jurisdiction eligibility, player status and eligibility assessments. `modules.identity` continues to own credentials, sessions, roles and authentication. Registration creates an opaque username, assigns only `PLAYER`, and keeps email and phone out of the legacy plaintext login columns. First/last name, date of birth, address, email and phone are encrypted with AES-GCM using `AUTH_PII_ENCRYPTION_KEY_BASE64`; contact lookup uses a separate HMAC-SHA-256 key (`AUTH_PII_LOOKUP_KEY_BASE64`). Keys must be independently generated and held in the deployment secret manager. Key rotation requires a planned data re-encryption and lookup-hash migration.

Admin review returns the player's name and masked contact details only to `PLAYER_REGISTRATION_READ` holders. Only `COMPLIANCE_REVIEW` holders can decide identity cases. Notes must not contain ID document contents, credentials, or unnecessary personal information. Decisions are stored in append-only `identity_verification_decisions` and `audit_events`. Customer profile status changes also write an administrative audit event. No identity documents or production records are copied into development.

## Registration and review

`POST /api/v1/players/registration` is public and validates E.164 phone format, password policy, date of birth, current terms/privacy versions, both explicit consent flags, and jurisdiction availability. `ET` is enabled for simulated onboarding under policy `ET-INITIAL-1` (18+; manual compliance review). The endpoint returns `PENDING_VERIFICATION`; a verification case is created with the workflow key configured for the jurisdiction. Consent versions and UTC acceptance times are recorded separately.

`GET /api/v1/admin/players/verification-queue` requires `PLAYER_REGISTRATION_READ`. `POST /api/v1/admin/players/verification-cases/{caseId}/decision` requires `COMPLIANCE_REVIEW` and records an immutable verified/rejected decision and reason code. A verified case activates a pending profile only after the configured age, jurisdiction and any required contact checks pass. Rejection blocks a pending profile. Player status administration is exposed at `/api/v1/admin/players/{playerId}/status/{status}` and permits suspension, blocking, self-exclusion and closure; closed and self-excluded records cannot be reopened by that endpoint.

Phone contact verification is represented independently by `phone_verified_at_utc` and the jurisdiction's `require_phone_verification` policy. It is never used as identity evidence. An external SMS verification provider and evidence-document storage workflow are not configured in this initial scaffold; policy must not require phone verification until a verified contact channel is deployed.

## Eligibility and money boundary

`GET /api/v1/player/eligibility` creates a UTC eligibility assessment and returns stable reason codes. Betting eligibility requires an ACTIVE player profile, a verified identity case, age at or above the jurisdiction minimum, an enabled jurisdiction, and no active self-exclusion or other status restriction. Future bet placement must call this module's eligibility policy before reserving funds or accepting a bet. A UI-only check is insufficient.

Real-money eligibility is the conjunction of ordinary eligibility, `jurisdiction_eligibility_policies.real_money_approved`, and `app.real-money-enabled`. The ET seed policy has `real_money_approved=FALSE`, and `app.real-money-enabled` remains hardcoded false. No API enables either setting. Regulatory and operational approval must be recorded outside this scaffold before the platform can be configured for real-money operations.

Jurisdiction policies are versioned rows with minimum age, workflow key, contact requirement, enablement and compliance approval fields. Changes require a Flyway migration or an audited, permission-gated configuration workflow; policy version changes should trigger a new eligibility assessment. All instants use UTC `DATETIME(6)`; date of birth is an encrypted date string and age is calculated using the configured presentation zone only for calendar-date comparison.

## API response and testing

Success responses are JSON. Validation and domain errors use the shared RFC 7807 problem response. Registration secrets and PII are not written to logs. Database integration tests run against isolated MySQL Testcontainers and are skipped when Docker is unavailable. Admin screens use the compliance APIs and do not make eligibility decisions locally.
