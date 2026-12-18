# Deployment

## Prerequisites

- Java 21
- Maven Wrapper included in the repository
- Neo4j 5

## 1. Start Neo4j

From the backend directory:

```bash
docker compose up -d
```

Neo4j exposes:

- Browser: `http://localhost:7474`
- Bolt: `localhost:7687`

## 2. Configure the backend

Set environment variables for a non-local Neo4j deployment:

```bash
export NEO4J_URI="neo4j+s://9967332e.databases.neo4j.io"
export NEO4J_USERNAME="neo4j"
export NEO4J_PASSWORD="<secure-password>"
```

Set the password in your deployment environment or secret manager; do not commit it. The default values in [application.properties](src/main/resources/application.properties) are for local development only.

Set these application variables in Render (enter values without `export`):

| Variable | Value |
|---|---|
| `SMTP_HOST` | `smtp.hostinger.com` |
| `SMTP_PORT` | `465` |
| `SMTP_USERNAME` | `info@prodetect.live` |
| `SMTP_PASSWORD` | The password for the Hostinger mailbox |
| `SMTP_AUTH` | `true` |
| `SMTP_STARTTLS` | `false` |
| `EMAIL_FROM` | `info@prodetect.live` |

This backend uses implicit SSL/TLS for SMTP (`mail.smtp.ssl.enable=true`) and disables STARTTLS, as required for Hostinger port 465. Do not set STARTTLS to `true` while using this port. Keep the mailbox password in Render's environment/secrets settings; never commit it.

Other application settings:

| Variable | Value |
|---|---|
| `SUPER_ADMIN_BOOTSTRAP_ENABLED` | `true` only during initial setup; otherwise `false` |
| `SUPER_ADMIN_INVITATION_RECOVERY_ENABLED` | `true` to check and recover the existing Super Admin invitation on startup; defaults to `false` |
| `SUPER_ADMIN_INVITATION_RECOVERY_COOLDOWN_MINUTES` | Minimum minutes between recovery attempts; defaults to `15` |
| `SUPER_ADMIN_EMAIL` | Email address for the initial Super Admin |
| `APP_BASE_URL` | Frontend origin, for example `https://prodetect.live` |
| `PASSWORD_RESET_BASE_URL` | Password-reset frontend URL, for example `https://prodetect.live/reset-password` |
| `CORS_ALLOWED_ORIGIN_PATTERNS` | Trusted frontend origin(s), for example `https://prodetect.live` |

Bootstrap is disabled by default. When enabled, it creates an invited Super Admin only if no Super Admin exists; no password is configured on the server. It sends a single-use link to `{APP_BASE_URL}/activate-account?token=...`. `APP_BASE_URL` must be HTTPS, except for localhost development. Replace the former `INVITATION_BASE_URL` and `PRODETECT_BOOTSTRAP_SUPER_ADMIN_*` settings with the settings above. Set `INVITATION_EXPIRATION_MINUTES` if the default of 1440 minutes is unsuitable.

When recovery is enabled, startup checks the existing Super Admin identified by `SUPER_ADMIN_EMAIL`. It does nothing for an active account or a valid unused invitation. If an invited account has no valid invitation and the cooldown has elapsed, it preserves the old records and sends a replacement. Recovery never creates an account; enable bootstrap separately for first-time creation. An invalid configured email or a mismatch with the existing Super Admin fails startup.

The cooldown uses the latest invitation creation or recorded bootstrap/recovery attempt, including failed attempts. A failed email rolls back the user and invitation changes but retains the attempt, so the next attempt occurs only on a later startup after the cooldown. A process crash can likewise postpone recovery until a later restart. The manual command below bypasses this cooldown.

Invitation records now include a `status` (`PENDING`, `USED`, `EXPIRED`, or `REVOKED`), in addition to the existing timestamps. Older records remain valid without a status and are classified when recovery inspects them; expiry is not marked until such an inspection or replacement. `InvitationRecoveryAttempt` nodes store the bootstrap scope, attempt time and, for existing users, user ID, never raw tokens. No data migration or sample data is required.

The Neo4j account requires permission to create the `prodetect_bootstrap_lock` uniqueness constraint when bootstrap **or recovery** is enabled, and to read and write `BootstrapLock` nodes. Review existing constraints and duplicate lock nodes before enabling either in an existing database. Failure to create the constraint stops startup; do not bypass it for multi-instance deployments.

Both invitation creation (`InvitationService`) and password-reset requests (`PasswordResetService`) invoke the shared `EmailService`; the existing `SmtpEmailService` sends both email types through Spring Boot's configured `JavaMailSender`. The sender address is taken from `EMAIL_FROM`. Missing SMTP host/sender configuration and send failures are logged without logging recipient addresses, credentials, email contents, or tokens; the request/bootstrap fails rather than reporting delivery success.

Bootstrap or recovery delivery failure aborts that startup and rolls back its invitation transaction. A later startup can retry after the cooldown. Email delivery and the database commit are not atomic: an email could be delivered even if the subsequent commit fails, and that link would not work. A production-grade transactional outbox is needed for reliable delivery.

Search application logs for `[SUPER_ADMIN_RECOVERY]` to follow startup flags, invitation classification, cooldown, email submission, and transaction outcomes. A `JavaMailSender.send returned successfully` message means SMTP submission returned, not that the inbox received the message or that the invitation transaction committed. Transaction completion messages are emitted after the corresponding Spring transaction completes; an unavailable or unknown outcome is reported explicitly. A process crash can prevent completion callbacks from running. SMTP exception messages are fully redacted, while exception types, stack frames, and nested causes are retained. The prefix also appears on shared SMTP send diagnostics for password-reset and other invitation emails. Avoid verbose SMTP or database parameter logging, and review framework-generated exception logs separately: those are outside these redaction controls.

### Reissue an initial Super Admin invitation

This is a one-time operator command, not an API endpoint. Deploy the version containing the command, then use an authorized Render Shell on that service. Ensure the shell has the service's `NEO4J_URI`, `NEO4J_USERNAME`, `NEO4J_PASSWORD`, SMTP settings, `EMAIL_FROM`, `APP_BASE_URL`, and `SUPER_ADMIN_EMAIL` environment variables. Set `SUPER_ADMIN_EMAIL` to the existing Super Admin's email; never print passwords or tokens. Keep `SUPER_ADMIN_BOOTSTRAP_ENABLED=false`.

From the deployed container's `/app` directory, run exactly:

```bash
java -jar app.jar --reissue-super-admin-invitation
```

The command starts no web server or bootstrap runner and exits after one attempt. It locks and verifies the existing account is an `INVITED` Super Admin, revokes its unused invitations, and sends a fresh link using the configured expiry. It creates no user. A successful transaction records `SUPER_ADMIN_INVITATION_REISSUED` with the target user ID; the actor is recorded as a system operation, so retain Render's operator access logs for attribution. A successful SMTP call is not proof of inbox delivery.

An email failure rolls back the database changes; resolve the failure before retrying. SMTP and the database cannot commit atomically: if mail is accepted but the transaction subsequently fails, the new link will not work, and the previous invitation remains valid if unexpired. Concurrent activation or reissue can result in a transaction conflict; check the account status before retrying. Never share links or tokens.

### Test activation

1. Configure Neo4j and a test SMTP provider, set `SUPER_ADMIN_BOOTSTRAP_ENABLED=true`, `SUPER_ADMIN_EMAIL` and `APP_BASE_URL`, and start the backend. Check the recipient mailbox for the link; never share its token in logs or tickets.
2. The frontend submits `POST /api/auth/activate-account` with JSON `{"token":"<token-from-link>","password":"<chosen-password>"}`. Passwords must contain at least 12 characters and no more than 72 UTF-8 bytes. The old `/api/auth/invitations/accept` endpoint remains an alias.
3. Log in using `POST /api/auth/login` with the email and chosen password. Retry the activation token: it must be rejected. Restart with bootstrap enabled and verify no new invitation is created, then disable bootstrap.
4. As Super Admin, create an institution and invite its first admin through `POST /api/institutions/{institutionId}/admins`. As that admin, invite an admin or analyst with `POST /api/users/invitations`. Each recipient uses the same activation link and endpoint. Their institution must be active.

Unit tests do not verify actual SMTP delivery, Neo4j concurrency, or complete tenant isolation. An opt-in concurrency test targets a **fresh disposable Neo4j database** and leaves test records there. Set `PRODETECT_RECOVERY_TEST_DISPOSABLE_DB=true` and `PRODETECT_TEST_NEO4J_URI`, `PRODETECT_TEST_NEO4J_USERNAME`, and `PRODETECT_TEST_NEO4J_PASSWORD`, then run `./mvnw -Dtest=SuperAdminRecoveryConcurrencyTest test`. Never point this test at production.

## 3. Build and run

```bash
./mvnw clean test
./mvnw clean package
java -jar target/backend-0.0.1-SNAPSHOT.jar
```

The API runs on port `8080`. Override it when needed:

```bash
java -jar target/backend-0.0.1-SNAPSHOT.jar --server.port=8081
```

## Container deployment

Build and run locally from the backend directory, passing Neo4j settings at runtime:

```bash
docker build -t prodetect-backend .
docker run --rm -p 8080:8080 -e PORT=8080 \
  -e NEO4J_URI="bolt://neo4j-host:7687" \
  -e NEO4J_USERNAME="neo4j" \
  -e NEO4J_PASSWORD="<secure-password>" \
  prodetect-backend
```

For Render, create a **Web Service** with **Docker** as the runtime and set its root directory to `backend` (or the backend repository root if deploying this repository alone). Render supplies `PORT`; the application binds to it. Add `NEO4J_URI`, `NEO4J_USERNAME`, and `NEO4J_PASSWORD` as Render environment variables. Do not put credentials in the Dockerfile or commit them.

The API allows local Angular development and Vercel origins matching `https://prodetect-graph-frontend*.vercel.app`. To use another frontend hostname, set `CORS_ALLOWED_ORIGIN_PATTERNS` in Render to a comma-separated list of exact origins or origin patterns.

## Production checks

- Use HTTPS and a non-default Neo4j password.
- Place the API behind a reverse proxy or gateway.
- Configure authentication and authorization before exposing institution APIs.
- Restrict Neo4j network access to the backend.
- Persist Neo4j data using the `neo4j_data` Docker volume or an externally managed database.
- Verify `GET /api/rules/{institutionId}` and `GET /api/alerts/{institutionId}` after deployment.
