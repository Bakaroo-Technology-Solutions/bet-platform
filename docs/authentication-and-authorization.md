# Authentication and authorization

Sunset Bet authentication is implemented in `com.sunsetbet.modules.identity` and exposed under `/api/v1/auth`. The API uses stateless Spring Security bearer authentication, but access tokens are session-bound: every token is validated against the live session and user state in MySQL. Logout, password reset, suspension, role changes, and refresh-token replay therefore revoke access immediately.

## Authentication lifecycle

- Passwords use BCrypt cost 12. Authentication failures use the same public message for unknown names and incorrect passwords. Five wrong passwords lock the account for 15 minutes; successful login clears the counter. Hashed identity/IP buckets apply request throttles to login, refresh, reset, and MFA paths.
- Access JWTs use HS256, have a five-minute lifetime, and carry user ID, session ID, permissions, roles, and MFA status. The signing key is an externally supplied Base64 encoded random 32-byte key. The decoder checks issuer, expiry, session revocation/expiry, account status, suspension, and lock state on each request.
- Refresh credentials are random 256-bit opaque tokens. Only SHA-256 hashes are stored. Each refresh consumes the old token and issues a new token in the same family. Reuse of a consumed token revokes the family and session.
- Logout revokes the current session. Logout-all and session revocation invalidate refresh credentials and subsequent access-token use. Session history shows active, expired, and revoked devices for the last 90 days (up to 100 rows) and includes device label, user agent, remote address, creation time, and last activity; protect these fields according to the approved privacy schedule.
- Password reset responses do not reveal whether an account exists. Reset tokens are random, stored as hashes, expire after 30 minutes, are single-use, and are sent through configured SMTP as a URL fragment so the token is not sent in HTTP request logs or referrers. The player reset page must read the fragment and POST the token in the request body. Reset revokes all active sessions. Set `PASSWORD_RESET_BASE_URL` to the trusted player reset page and configure SMTP credentials through the deployment secret manager.
- Every account with a non-PLAYER role must enroll TOTP before login. TOTP secrets are encrypted with AES-256-GCM using a separate externally supplied key. Enrollment requires the current password and confirmation code; login requires password plus TOTP. The provisioning secret is returned only by the password-authenticated enrollment call and must be shown once over TLS.

## Authorization and operational controls

Roles bundle granular `PERM_*` authorities; endpoint authorization uses permissions. Role and permission catalogs are seeded by Flyway. `SUPER_ADMIN` deliberately does not receive finance approval permissions. `FINANCE_MAKER` and `FINANCE_CHECKER` have distinct create and approve permissions and cannot be combined by the role-assignment service. `SensitiveActionPolicy` requires a different checker from the initiating user and rejects checker accounts that also hold maker permission.

Role assignment is permission-gated, cannot be self-assigned, cannot assign `SUPER_ADMIN`, requires staff MFA first, prevents granting permissions the operator does not hold, and revokes the target's sessions after a successful change. Only an existing super administrator may grant the ADMIN role. Super-administrator bootstrap is an out-of-band operations task using controlled database access and a pre-hashed password; never add a public bootstrap endpoint or committed bootstrap credential. Account suspension/reinstatement is permission-gated, disallows self-action, records security audit evidence, and revokes all sessions. These sensitive account and role changes are submitted as durable pending requests and require approval by a different authorized operator before applying; the requester cannot approve or reject their own request. Request creation is idempotent and conflicting key reuse is rejected.

Security audit rows cover successful and failed login, MFA enrollment, token rotation/replay, password reset, logout, role changes, account state changes, and rejected authentication/authorization. They contain no passwords, tokens, TOTP values, reset links, or raw account identifiers for failed-name lookup. The security audit table is append-only. Expired authentication rate-limit buckets are purged daily by Spring Scheduler; session and audit retention remains subject to the platform's approved retention schedule.

Generate unrelated random keys for local development and place them in an untracked `.env` file. For example, use a cryptographically secure random generator to create 32 bytes and Base64-encode them. Production keys must come from the deployment secret manager and never be the `.env.example` placeholders. Rotating the JWT key invalidates existing access tokens. Before rotating the MFA encryption key, decrypt and re-encrypt all stored TOTP secrets under controlled maintenance, then retire the old key. Run only behind TLS, use a trusted reverse proxy, and do not trust client-supplied forwarded IP headers unless the proxy trust boundary is configured. SMTP STARTTLS is required by default; configure its credentials and trusted host through secrets.

## API routes

| Route | Access | Purpose |
|---|---|---|
| `POST /api/v1/auth/login` | Public, throttled | Username/password, optional TOTP for staff; returns access and refresh credentials. |
| `POST /api/v1/auth/refresh` | Public, throttled | Consume and rotate refresh credential. |
| `POST /api/v1/auth/logout` | Bearer | Revoke current session. |
| `POST /api/v1/auth/logout-all` | Bearer | Revoke all sessions for current user. |
| `GET /api/v1/auth/sessions` | Bearer | List current user's active device/session history. |
| `DELETE /api/v1/auth/sessions/{sessionId}` | Bearer | Revoke one of the current user's sessions. |
| `POST /api/v1/auth/password-reset` | Public, throttled | Request email reset without account enumeration. |
| `POST /api/v1/auth/password-reset/confirm` | Public, throttled | Apply a single-use reset token. |
| `POST /api/v1/auth/mfa/enroll`, `/mfa/confirm` | Public, password-verified and throttled | Enroll and confirm staff TOTP. |
| `POST /api/v1/admin/users/{id}/suspend`, `/reinstate` | `PERM_AUTH_USERS_MANAGE` | Submit a suspension/reinstatement request; JSON includes an `idempotencyKey`. |
| `POST /api/v1/admin/users/{id}/roles` | `PERM_AUTH_ROLES_ASSIGN` | Submit a role grant request; JSON includes `roleKey` and `idempotencyKey`. |
| `GET /api/v1/admin/change-requests` | User or role administration permission | List pending changes the operator may review. |
| `POST /api/v1/admin/change-requests/{requestId}/approve`, `/reject` | Matching user or role administration permission | Independently approve or reject a pending change. |

## Test coverage and launch gates

Unit tests cover RFC TOTP vectors, MFA secret encryption/authentication, token signing/claims, role-action separation, and self-approval rejection. `AuthenticationSecurityIT` runs end-to-end identity lifecycle cases against MySQL 8.4 using Testcontainers: successful player login, device sessions, refresh rotation and replay revocation, logout, failed-password lockout, reset-token single use and session revocation, enforced admin MFA, and role-escalation/maker-checker rejection. CI must run with Docker available; local environments without Docker skip the database integration suite.

The finance and administrative workflow APIs themselves remain future work; this implementation supplies permission boundaries and a shared maker-checker policy for those operations. Before production, configure SMTP and secure key storage/rotation, conduct an independent security review, tune rate thresholds, define session/audit retention, and verify deployment TLS and reverse-proxy boundaries. Real-money flows remain disabled.
