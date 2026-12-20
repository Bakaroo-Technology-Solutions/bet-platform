# Player deposits and payment-provider boundary

Sunset Bet currently accepts simulated ETB deposits only. `PaymentProvider` is the provider-neutral boundary for initiation, payment instructions, and signed callbacks. The local adapters are `MOCK_ETHIOPIA` and `MANUAL_ETHIOPIA`; neither contacts a bank, wallet, or commercial payment service. No live provider adapter is registered. `PAYMENTS_LIVE_ENABLED=true` intentionally prevents application startup, and the provider registry/schema reject live providers.

## Lifecycle

Player-initiated deposits move through `PENDING` → `VERIFIED` → `COMPLETED`. A provider callback can only move a pending deposit to verified; a finance checker must still approve and credit it. Manual maker-created deposits move through `REQUESTED` → `REVIEWED` → `COMPLETED`. Review requires a player payment reference and at least one supporting-document record. Rejection is terminal and never credits the wallet. Completion, wallet credit, balanced `PAYMENT_CLEARING` / `PLAYER_AVAILABLE` journal, immutable wallet transaction, request history, audit event, and notification outbox insert share one database transaction.

The deposit maker, evidence reviewer/verifier, player, and approving checker must be different wherever they are human actors. A provider callback is an independent authenticated provider attestation rather than a human reviewer. The player cannot approve or verify their own deposit. The former direct confirmation path has been replaced by the staged approval endpoint.

## Provider callback contract

Callbacks are accepted at `POST /api/v1/payment-providers/{provider}/callbacks`. The mock adapter signs the UTF-8 canonical string

```
eventId|providerTimestampEpochMillis|depositReference|paymentReference|amount|currency|STATUS
```

with HMAC-SHA256. The hex signature is sent in `X-Provider-Signature`. Timestamps more than five minutes from UTC server time are rejected. Event ID and provider are unique; an exact retry is acknowledged without reprocessing, while reuse with a different payload is rejected. The provider-specific adapter verifies signatures with constant-time comparison. Production adapters must add their own authenticated transport and key rotation strategy before connection.

The mock signing key is read from `MOCK_PAYMENT_WEBHOOK_SECRET`. Its local fallback is for development only. Never configure real provider credentials or secrets in source control. The callback route is unauthenticated at the JWT layer because provider HMAC is its authentication mechanism; all other finance routes require permission-based JWT authorization.

## API flow

- Player: `GET /api/v1/player/wallet/deposit-providers` lists enabled simulated providers for Ethiopia; `POST /api/v1/player/wallet/deposits` takes amount, idempotency key, provider key and payment method. The response includes the generated external reference and instructions.
- Player: `POST /api/v1/player/wallet/deposits/{id}/payment-details` to submit a payment reference and supporting document metadata. Document references are opaque object-storage keys, not URLs or document contents; the storage/upload service must enforce private access, malware scanning, retention and PII controls.
- Provider: signed callback marks provider payments verified.
- Finance maker: `POST /api/v1/admin/finance/deposits/manual` initiates a manual deposit for a player.
- Independent finance reviewer: `POST /api/v1/admin/finance/deposits/{id}/review` verifies submitted evidence.
- Independent checker: `POST /api/v1/admin/finance/deposits/{id}/approve` posts the journal and credits the wallet, or `/reject` rejects without a credit.
- Finance operations: `GET`/`PUT /api/v1/admin/finance/deposits/policy` read and version-update the ETB minimum, maximum, daily player cap and enabled switch.

Every initiation and manual creation requires an idempotency key bound to the request payload. Provider external references and player payment references are unique per provider. Configured limits include the total of active deposit requests for the UTC day to prevent splitting one deposit across repeated requests. The daily reconciliation job compares completed deposits with their journals.

## Production connection gate

Production work must select an authorized Ethiopian provider or bank, complete provider agreements and licensing checks, threat-model and penetration-test callback verification, establish secret storage/rotation and monitoring, validate settlement and reconciliation files, and obtain regulatory and operational sign-off. Then implement a provider-specific adapter behind `PaymentProvider`, add its configuration with live execution still separately gated, and test its contract against the provider sandbox. Do not add scraping or use unlicensed payment access.
