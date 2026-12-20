# Notification framework

## Delivery model

Business services call `NotificationService` inside their existing transaction. It writes one durable `notification_outbox` row per opted-in channel, with an idempotency key, locale, category, and quiet-hours-adjusted due time. The outbox commit is atomic with the business update. A Spring Scheduler claims work using `FOR UPDATE SKIP LOCKED`; provider calls happen after that claim commits. Delivery attempts are append-only, retry with exponential backoff, and stop after the configured attempt limit. The inbox insert and outbox completion are one database transaction, so restarts do not lose or duplicate in-app messages.

The event catalog covers bet acceptance/rejection/settlement/void/correction, deposit and withdrawal lifecycle, refunds, security, identity decisions, and responsible-gambling controls. Message keys are stable and localized using the recipient's saved language, with English fallback. Betting, financial, and responsible-gambling text stays in English until reviewed translations are supplied.

## Channels and privacy

Providers implement `NotificationChannelProvider` for `IN_APP`, `FCM`, `EMAIL`, and `SMS`. The included channel adapters are simulation-only; real vendor credentials and live sends remain disabled pending provider agreements and security review. Delivery destinations are decrypted only at send time. FCM device tokens are encrypted at rest and HMAC-indexed for duplicate detection. Players may register, refresh, or revoke Android, iOS, and web tokens.

Push messages receive only generic localized title/body copy. Business payloads, amounts, bet identifiers, and identity information are never passed into public push previews. In-app messages are stored separately in a read-only-history table and exposed through authenticated inbox APIs.

## Consent, preferences, and quiet hours

Essential and marketing preferences are separate. Essential notifications always include an in-app channel; players can opt into additional channels. Marketing is opt-in per channel, and no default preference enables it. Each change records an immutable consent history. Backend enqueue checks consent and responsible-gambling restrictions; a database trigger also cancels restricted-player marketing outbox rows. Restricted players cannot turn marketing back on while the restriction is active.

Players set quiet hours with an explicit IANA timezone. Outbound messages are scheduled for the next local quiet-hours end and stored as UTC instants. In-app notifications remain available immediately. Account security and financial events remain essential and are never treated as marketing.

## APIs

- `GET /api/v1/player/notifications`, `POST /api/v1/player/notifications/{id}/read`
- `GET/PUT /api/v1/player/notification-preferences`
- `PUT /api/v1/player/notification-preferences/quiet-hours`
- `POST/DELETE /api/v1/player/notification-devices`
- `GET /api/v1/admin/notifications/deliveries` (permission-gated, paginated)

Delivery history and player inbox rows cannot be deleted. Deduplication keys prevent duplicate deliveries when a business transaction is retried. Failure details use safe provider codes and logs omit message content and destinations.
