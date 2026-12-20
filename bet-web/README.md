# Sunset Bet player website

Responsive React/TypeScript player portal. Browser logic presents server state; bet eligibility, current odds, quotes, wallet balances, and financial transitions remain authoritative in `bet-backend`.

## Local development

Run the backend on port 8080, then run `npm ci` and `npm run dev`. Vite proxies `/api` to `http://localhost:8080`. Set `VITE_API_BASE_URL` only when using a same-site reverse proxy or an explicitly configured trusted API origin. Production should serve the web client and API from the same origin; the Vite preview headers include a restrictive Content Security Policy.

The web client stores access and refresh tokens in memory only. Reloading the page requires signing in again. It does not persist bearer credentials in local storage or cookies. All API calls disable HTTP caching and reject redirects.

## End-to-end tests

Install the Playwright browser with `npx playwright install chromium`, then run `npm run test:e2e`. Tests use synthetic events and mocked API replies; they do not use production accounts, balances, or payment providers.

## Current backend API gaps

The current backend supports authenticated player event browsing, public event odds, authentication, registration, eligibility status, bet slips, bet and transaction history, wallet requests, and session management. It does not expose player APIs for live scores, profile editing, notification data, identity-document submission, or responsible-gambling limit/self-exclusion settings. The website surfaces those limits and never fabricates status or success.
