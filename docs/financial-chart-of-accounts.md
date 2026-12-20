# Sunset Bet chart of accounts and posting rules

This chart is designed for simulated ETB operations. It borrows only general accounting controls assessed in the Sunset Bingo review: immutable journals, positive debit/credit lines, source idempotency, atomic posting, explicit reversals, finance maker/checker separation, and reconciliation. No Bingo account names, game transaction types, or production financial records are reused.

## Chart

| Account code | Class / normal balance | Scope | Purpose |
| --- | --- | --- | --- |
| `PAYMENT_CLEARING` | Asset / debit | Global | Confirmed simulated incoming funds and outgoing payment clearing |
| `DEPOSITS_IN_TRANSIT` | Asset / debit | Global | Provider-confirmed deposit receivable before clearing; not used to credit a player before confirmation |
| `PLAYER_AVAILABLE` | Liability / credit | Per player, per currency | Spendable wallet funds |
| `PLAYER_RESERVED` | Liability / credit | Per player, per currency | Wallet funds reserved for a pending withdrawal or pre-bet hold |
| `BETTING_LIABILITY` | Liability / credit | Per player, per currency | Accepted stakes reclassified from player reserve until the bet is resolved |
| `WITHDRAWALS_PAYABLE` | Liability / credit | Global, per currency | Approved withdrawals awaiting payment completion |
| `TAX_LIABILITY` | Liability / credit | Global, per currency | Jurisdictional tax accrued but not remitted |
| `OPERATOR_REVENUE` | Revenue / credit | Global, per currency | Retained losing stakes and other approved operating revenue |
| `PAYOUT_EXPENSE` | Expense / debit | Global, per currency | Winning and half-winning amounts above the accepted stake |
| `REFUNDS_EXPENSE` | Expense / debit | Global, per currency | Approved goodwill or non-wager refunds; voided stake returns release betting liability instead |
| `ADJUSTMENTS_EXPENSE` | Expense / debit | Global, per currency | Independently approved, explained manual correction counterpart |
| `TAX_EXPENSE` | Expense / debit | Global, per currency | Tax expense accrued against operator results |
| `LEGACY_SETTLEMENT_CLEARING` | Equity / credit | Global, per currency | Explicitly segregates historical journals posted before this chart; excluded from new postings |

Every amount is a positive `DECIMAL(19,4)` line. Currency is part of every account and journal line; cross-currency journals are prohibited. Wallet presentation and bet settlement round to ETB 0.01 using `HALF_UP`; the ledger stores the exact 0.01 wallet movement at scale 4. Timestamps are UTC.

## Posting matrix

| Event | Debit | Credit |
| --- | --- | --- |
| Confirmed deposit | `PAYMENT_CLEARING` | Player `PLAYER_AVAILABLE` |
| Provider confirms deposit before bank clearing | `DEPOSITS_IN_TRANSIT` | Player `PLAYER_AVAILABLE` |
| Deposit transit clears | `PAYMENT_CLEARING` | `DEPOSITS_IN_TRANSIT` |
| Bet accepted | Player `PLAYER_AVAILABLE`; player `PLAYER_RESERVED` | Player `PLAYER_RESERVED`; `BETTING_LIABILITY` |
| Winning settlement | `BETTING_LIABILITY` for stake; `PAYOUT_EXPENSE` for net winnings | Player `PLAYER_AVAILABLE` for gross payout |
| Losing settlement | `BETTING_LIABILITY` | `OPERATOR_REVENUE` |
| Void or push refund | `BETTING_LIABILITY` | Player `PLAYER_AVAILABLE` |
| Withdrawal requested | Player `PLAYER_AVAILABLE` | Player `PLAYER_RESERVED` |
| Withdrawal approved / sent to payment rail | Player `PLAYER_RESERVED` | `WITHDRAWALS_PAYABLE` |
| Withdrawal completed | `WITHDRAWALS_PAYABLE` | `PAYMENT_CLEARING` |
| Withdrawal rejected | Player `PLAYER_RESERVED` | Player `PLAYER_AVAILABLE` |
| Credit adjustment | `ADJUSTMENTS_EXPENSE` | Player `PLAYER_AVAILABLE` |
| Debit adjustment | Player `PLAYER_AVAILABLE` | `ADJUSTMENTS_EXPENSE` |
| Tax accrual | `TAX_EXPENSE` | `TAX_LIABILITY` |
| Tax remittance | `TAX_LIABILITY` | `PAYMENT_CLEARING` |
| Reversal | Exact opposite of every original line | Exact opposite of every original line |

Bet acceptance uses one balanced four-line journal to move available funds into the player reserve and then reclassify the staked portion into betting liability. Therefore wallet available equals the player available control account; wallet reserved equals player reserved plus betting liability. On settlement, the original stake liability is released once and only the gross payout is credited to the player. Operator revenue is the retained stake; payout expense is net winnings. A void/push returns stake without revenue or payout expense.

Deposit requests do not create spendable funds. The confirmed-deposit posting is idempotent and must be atomically coupled to a verified deposit state. Withdrawal requests reserve available funds immediately. Completion and rejection are terminal and idempotent. Approval requires a different finance checker than the maker. No administrator can edit wallet balances directly.

## Posting and reconciliation invariants

`LedgerPostingService` rejects an empty journal, non-positive or scale-overflow line, invalid player/global account ownership, and any journal whose debits differ from credits. Multiple lines to the same account are allowed where a posting intentionally reclassifies funds, such as bet reservation. Journal, lines, wallet transaction, source state, wallet balance update, audit event, and notification outbox write commit or roll back together. Idempotency keys bind one immutable source event to one journal. Corrections and reversals append compensating journals; posted rows are never updated or deleted.

Daily reconciliation compares each wallet's available and reserved balances with its player control-account balances, validates every journal's per-currency debits and credits, checks each wallet transaction maps to one journal, and checks bet, deposit, and withdrawal source cardinality against their expected journals. It reports exceptions without mutating balances. Corrections require an approved adjustment or reversal workflow; reconciliation never silently repairs a wallet.

This chart is not authorization for real-money operation. `app.real-money-enabled=false`; payment rails, bank clearing, deposit transit, tax configuration, and cash withdrawals remain disabled until regulatory and operational approval.
