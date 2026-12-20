# Sunset Bet localization and time policy

## Supported locales and review

English (`en`) is the complete fallback locale. Amharic (`am`) has general navigation, validation and preference UI strings and remains subject to language QA. Bets, odds, payout/return explanations, financial status and responsible-gambling content deliberately remain English until compliance and language reviewers approve the exact strings. Do not infer approval from a translation existing in a file. Tigrinya (`ti`) is not selectable or accepted by APIs until its catalog is complete and reviewed. Keep a locale release checklist with reviewer, date, catalog version and scope before enabling it.

Backend message bundles are `messages.properties` and `messages_am.properties`; missing Amharic keys resolve to English. Notification templates must use stable template keys with locale variants and the same reviewed-copy gate. Never interpolate untrusted text as markup.

## Preferences

Player language is stored in `customer_profiles.preferred_language`; Admin language is in `admin_user_preferences`. Both also store calendar choice separately from IANA timezone. Authenticated clients use `GET/PUT /api/v1/preferences/player` or `GET/PUT /api/v1/preferences/admin`; the backend verifies the corresponding account type so a shared account keeps independent Player and Admin settings. Supported initial language values are `en` and `am`; calendar values are `GREGORIAN` and `ETHIOPIAN`. Timezone must be a valid IANA zone. Neither a calendar choice nor device timezone changes the instant represented by a timestamp.

## Time, dates and money

Persist instants in UTC (`DATETIME(6)` fields use the `_utc` suffix). API instants are UTC ISO-8601. Convert to the device timezone at display time. Business reports that use Ethiopian business days must use `Africa/Addis_Ababa` explicitly: convert each local start-of-day and the following local start-of-day to UTC instants, then query the half-open UTC interval `[start,end)`. Do not use the server timezone, browser timezone or calendar preference for business aggregation. Calendar preference changes date presentation only; event and transaction instants stay identical.

Format money with locale-aware grouping but always show the ISO currency code `ETB` (not a locale-dependent symbol alone), two fractional digits for the initial currency configuration, and never use floating point for calculation. The backend remains authoritative for balances, odds and monetary calculations.

## Database and encoding

Use MySQL `utf8mb4` and `utf8mb4_0900_ai_ci` for Unicode names and translated text. Existing migrations are immutable; new schema changes use ordered Flyway migrations. Never normalize or truncate names in a way that loses Ethiopic Unicode code points.

## Frontend conventions

Web and Admin translation dictionaries should have English keys as the source catalog and Amharic overlays. Missing keys fall back to English. Flutter uses the same stable keys and fallback semantics, and supports Ethiopian calendar rendering for event times. Preferences should be restored from the authenticated preference API; local-only preference storage is only a pre-login display hint. Translation must not change permission checks, eligibility, bet calculations, financial state or API codes. Keep machine-readable error codes locale-neutral and translate only presentation text.

## Release review register

| Catalog scope | State | Release requirement |
| --- | --- | --- |
| English base | Present | Editorial review before release |
| Amharic general navigation and validation | Implemented, QA pending | Native-language review |
| Amharic betting, finance, payments and safer-play copy | Not translated; English fallback | Compliance and native-language approval of exact strings before enabling |
| Tigrinya | Not enabled | Complete catalog and compliance/language review |
