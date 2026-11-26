# Progress

Last updated: 2026-11-26

## Current milestone
**M1 — Backend foundation and auth**: implemented and tested locally, **waiting for owner review**.
Next: **M2 — Catalog and inventory**.

## Completed
- 2026-11-26 — **M0**: architecture/ADRs, data model + ER diagrams, business rules + state machines, API
  contract outline, milestone checklist.
- 2026-11-26 — **M1**:
  - Spring Boot 3.5.16 project (Java 21 target), Maven wrapper, `dev`/`test`/`prod` profiles, `.env.example`.
  - Flyway `V1__identity.sql`: users, roles (seeded), user_roles, refresh_tokens, otp_challenges, addresses,
    audit_logs, store_settings, number_sequences, shedlock.
  - Common: RFC 9457 errors with stable codes, request-id filter, UUIDv7 ids, optimistic locking, audit
    service with redaction, phone normalisation, PII masking, in-memory rate limiter.
  - Auth: register, password login (email or phone), lockout after 5 failures, mobile OTP sign-in (mock SMS),
    RS256 JWT access token (15 min) + rotating refresh token (30 days, reuse detection with a 10 s grace for
    parallel tabs), logout, change password (signs out other sessions), CSRF double-submit cookie.
  - Separate admin sign-in (`admin` audience, own cookies, 12 h sessions), role → permission mapping,
    `--bootstrap-admin` command, admin sign-ins (and failures) audited.
  - Customer: `/me` (view, update name), addresses CRUD (first = default, max 20, archive on delete, 404 on
    other users' addresses, Indian state + PIN validation).
  - springdoc OpenAPI; committed `docs/openapi.json` with a snapshot test; ArchUnit module-boundary rules.
  - Dockerfile, `infra/docker-compose.yml`, GitHub Actions workflow.
  - **Tests: 69 passing** (26 unit, 43 integration) — run against local PostgreSQL 18 via `TEST_DB_URL`.

## Remaining
See [docs/05-milestones.md](docs/05-milestones.md) (M2–M8, Phase 2, Phase 3).

## Not yet verified
| Item | Why | How it will be verified |
|---|---|---|
| Docker image and `docker compose up` | Docker isn't installed on the dev machine | Install Docker Desktop, or first CI run |
| Testcontainers path of the integration tests | Same | GitHub Actions on first push |
| GitHub Actions workflow | No remote repository yet | Push to GitHub |
| `prod` profile startup | Needs real keys, and a real SMS adapter (no mock in prod by design) | M4/M8 |

## Dev machine notes
| Item | Status |
|---|---|
| JDK | 17 (default) and 22 installed. Build with JDK 22: `JAVA_HOME="C:\Program Files\Java\jdk-22"`. JDK 21 is fine too. |
| PostgreSQL | Project-only cluster in `.localdb/pgdata` (git-ignored) on **port 5433**, trust auth, localhost only. Databases `foodstore` and `foodstore_test`. Start: `pg_ctl -D .localdb/pgdata -o "-p 5433" -l .localdb/postgres.log start` (binaries in `C:\FORD\Softwares\pgsql\bin`). Your existing PostgreSQL data directory was not touched. |
| Docker | Not installed. |
| Flyway warning | Flyway 11 warns that PostgreSQL 18 is untested; harmless locally. Docker/CI/prod use PostgreSQL 17. |

## Known limitations / decisions pending owner confirmation
- **Spring Boot 3.5 open-source support ended mid-2026** (as of today, 2026-11-26). The spec asks for 3.5.x, so I
  used the latest patch (3.5.16). Recommended: upgrade to Spring Boot 4.x before launch (or buy commercial
  support). Needs an owner decision.
- All business values (brand "Desi Pantry", GST rates, seller state/GSTIN, COD limits, delivery fees, pincodes,
  return policy, FSSAI details) are **placeholders**. See [docs/03 §8](docs/03-business-rules-and-states.md).
- Tax rules and food labelling requirements must be verified by a qualified adviser.
- No provider accounts yet: Razorpay test mode (needs test keys from the owner); mock adapters for the rest.
  No real SMS adapter yet, so the `prod` profile won't start until one is chosen (intentional).
- Rate limiting is in-memory (single instance only) until Redis is added.
- The OTP code is written to the application log in `dev`/`test` (by design, for local testing). It is never
  logged in `prod` because the log adapter isn't loaded there.
- Registering an email that already exists returns `409 EMAIL_ALREADY_REGISTERED`. This reveals that the
  account exists; it's the usual trade-off for usable sign-up and is limited by rate limiting.
- Email verification and changing email/phone are not built yet (planned with the notifications work in M4).
- Admin sign-in has no second factor yet (TOTP 2FA recommended before launch; would be a Phase 2 item).
