# Financial reconciliation

The backend's UTC Spring Scheduler runs reconciliation daily at `app.finance.reconciliation-cron` (default `02:10 UTC`). Finance staff can also start an on-demand run. A MySQL advisory lock prevents overlapping runs across backend instances; the daily UTC run key is unique, so a restart on the same day returns the completed run instead of repeating it. If a transaction is interrupted, its run changes roll back and the next daily attempt can safely try again. Reconciliation is read-only with respect to wallets, journals, bets and payment requests.

The checks compare:

- Provider callback amounts, currencies and payment references to deposit and withdrawal requests.
- Wallet available and reserved balances to player subledger accounts and outstanding withdrawal obligations.
- Ledger journals for balanced debits and credits and required posting controls.
- Accepted bet stakes to their stake reservation postings; settlement revisions and voids to settlement/refund postings.
- Imported bank statement records to provider-side payment references, amounts, currencies and payment-clearing ledger entries.

External bank records are imported through the finance reconciliation API with a bank key and statement reference. Every transaction has a unique provider transaction identifier and a content hash. Reimporting identical data is idempotent; reusing an identifier with changed contents is rejected. Bank data is retained as immutable evidence.

Findings and matched comparisons are persisted per run. Statuses are `MATCHED`, `UNMATCHED`, `DISCREPANCY`, `UNDER_REVIEW` and `RESOLVED`. Staff can move an unmatched or discrepant item to review and then resolve it with a reason. Each transition is written to immutable history and the audit log. Resolving a case documents a human decision; it never changes or removes the original finding or any financial record. New runs create new observations, so a subsequent match does not silently erase an earlier discrepancy.

Admin routes under `/api/v1/admin/finance/reconciliation` allow on-demand runs, paginated run and exception reports, status filters, exception history, manual bank record imports, and auditable exception transitions. They require `FINANCE_RECONCILIATION_MANAGE`; the permission is granted to finance checkers, auditors and super administrators.
