# Withdrawal workflow

Withdrawals are independent of betting activity. No turnover or wagering condition is applied. The initial deployment uses simulated ETB funds and mock payment rails only; `PAYMENTS_LIVE_ENABLED` must remain false until provider, regulatory, security and operational approvals are complete.

## Lifecycle and accounting

1. An active player with an identity verification case in `VERIFIED` status adds a provider destination token. The development-only mock verification endpoint marks that token verified; it does not stand in for production beneficiary ownership checks or customer identity verification.
2. The player submits an idempotent request naming a verified beneficiary. Configured minimum, maximum and daily limits apply. The wallet row is locked and `PLAYER_AVAILABLE` is moved to `PLAYER_RESERVED` in one transaction. Duplicate idempotency keys must carry the same amount and beneficiary.
3. A separate risk reviewer changes `REQUESTED` to `REVIEWED`. A finance checker who is neither the player nor the risk reviewer then approves the request, moving `PLAYER_RESERVED` to `WITHDRAWALS_PAYABLE`.
4. A different finance actor submits the approved payment through the provider adapter. This gives the request `PROCESSING`; it does not complete payment.
5. Only a valid, signed, recent, idempotent provider callback matching provider, reference, amount and currency can complete a request. Completion posts `WITHDRAWALS_PAYABLE` debit against `PAYMENT_CLEARING` credit.
6. A signed provider failure moves the payable back to the player's available balance. A confirmed reversal of a completed payment credits the available balance with a compensating journal. Historical journals and callback evidence remain immutable.

All journal postings are balanced and keyed uniquely by withdrawal and transition. Request transitions, audit records and player notifications are recorded in the same transaction as their financial postings. The provider callback endpoint authenticates with the adapter's signature verification and rejects stale timestamps, duplicate event IDs with altered payloads, mismatched amounts and unknown references.

## Production integration boundary

Beneficiary values accepted in this development workflow are opaque provider tokens, not bank account details. The mock adapter is not a production identity, destination-ownership or payment confirmation service. A licensed provider adapter and a protected token vault must replace the mock verification and payment submission paths before live withdrawals are enabled. Do not store account numbers in the beneficiary token field. Withdrawal policy changes should use a version-checked administrative policy API before a production deployment.
