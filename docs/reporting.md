# Sunset Bet Admin reporting

Reports are read-only projections over operational records and the immutable financial ledger. The Admin UI uses the `/api/v1/admin/reports/{category}/{key}` endpoint for server-side filtering and pagination and the matching `/export.csv` endpoint for bounded downloads. Report keys are allow-listed in `ReportingController`; filters, sort columns, and SQL are never accepted from the browser.

## Definitions and accounting source

- **Gross gaming revenue (GGR)** is settled accepted stake minus payout using the latest settlement revision for each bet. It can be negative and excludes operating expenses and tax. The Financial Revenue report independently computes GGR from the net general-ledger effect of operator revenue and payout expense; compare the betting GGR and financial Revenue reports to identify posting discrepancies.
- **Net gaming revenue (NGR)** is GGR less posted refunds, promotional credits, and tax expense classifications. The initial development ledger has no recognized NGR deductions, so NGR currently equals ledger GGR; it does not estimate unbooked costs.
- **Outstanding betting liabilities** are estimated potential gross payouts for open accepted bets. They are exposure estimates, not booked liabilities, guaranteed payouts, or wallet balances.
- **Wallet liability** is available plus reserved player wallet balances at report refresh time. It is a current snapshot and cannot be reconstructed historically from this report; use ledger journals to audit balance movements.
- **Cash flow** counts only confirmed deposit and completed withdrawal clearing postings. Reports use ledger entries, not request totals, for booked flows. Request reports show workflow records and statuses and should be compared with the ledger report for booked amounts.
- **Revenue by sport and market** allocates each accumulator's stake, payout, and GGR evenly across its selections to avoid multiplying totals when a bet has multiple selections.

The financial ledger report exposes journal, account, debit/credit, currency, and amount fields from `ledger_entries`. A journal balances when its debit total equals its credit total per currency; the financial reconciliation report exposes recorded reconciliation findings. Neither report edits financial facts.

## Time and pagination

All stored instants remain UTC. `from` and `to` are local calendar dates interpreted in the requested IANA `timeZone`, with an inclusive `to` converted to an exclusive next-day UTC boundary. The default is `Africa/Addis_Ababa`. Ethiopia business-date grouping uses that zone. Current snapshots such as wallet liability are point-in-time results even when a date range is supplied. Page size is capped at 100 and date ranges at 366 days. CSV export is capped at 10,000 rows.

## Access, privacy, and exports

Report categories require their underlying read permissions: finance reports require `FINANCE_LEDGER_READ`, ordinary bet records require `BETTING_READ`, player reports require `PLAYER_REGISTRATION_READ`, compliance reports require `COMPLIANCE_REVIEW`, and operational reports require `REPORTS_READ`. Betting GGR/NGR and sport-market revenue also require `FINANCE_LEDGER_READ`; outstanding liability estimates require `TRADING_EXPOSURE_READ`. Financial ledger, direct identity values, beneficiary, device, network, and fraud evidence details are minimized or omitted from report output. CSV downloads are generated on demand, marked `Cache-Control: no-store`, protected by the same backend permissions, and recorded as `REPORT_CSV_DOWNLOADED` audit events with the category/key and date scope. CSV cells are escaped and formula-prefixed values are neutralized.

## Scheduled job history

Spring Scheduler remains the only scheduling mechanism. `scheduled_job_executions` coalesces high-frequency scheduler invocations into one row per job per UTC minute and records invocation/success/failure counts, latest duration, and a safe exception class. It contains no scheduler payloads or secrets. Reporting is synchronous read-only SQL with bounded pages and exports; no Spring Batch dependency or batch framework is used.
