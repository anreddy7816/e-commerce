# Food store — D2C e-commerce platform

Single-vendor Indian food store (ghee, honey, pickles, oils, dry fruits…): Spring Boot backend, Next.js
storefront and React admin portal. Brand name is a placeholder until the owner confirms it.

> Status: **M3 (cart, pricing, coupons, delivery) complete, awaiting review.** See [PROGRESS.md](PROGRESS.md).

## Documentation
- [Requirements spec](ECOMMERCE_SPEC.md)
- [01 Architecture and decisions](docs/01-architecture.md)
- [02 Data model and ER diagram](docs/02-data-model.md)
- [03 Business rules and state machines](docs/03-business-rules-and-states.md)
- [04 API contract outline](docs/04-api-contract.md) · generated contract: [docs/openapi.json](docs/openapi.json)
- [05 Milestones](docs/05-milestones.md)
- [Progress](PROGRESS.md)

## Repository layout
| Folder | Contents |
|---|---|
| `backend/` | Java 21, Spring Boot 3.5, Maven, PostgreSQL, Flyway |
| `storefront/` | Next.js storefront (M6) |
| `admin/` | Vite + React admin portal (M5) |
| `infra/` | Docker Compose (later: proxy config, backup scripts) |
| `docs/` | Design documents, OpenAPI snapshot |

## Prerequisites
- JDK 21 or newer (the build targets Java 21 with `--release 21`)
- PostgreSQL 17+ **or** Docker Desktop
- No global Maven needed: use the wrapper (`./mvnw`, or `mvnw.cmd` on Windows)

## Backend: run locally

### Option A — Docker
```bash
cp .env.example .env            # set POSTGRES_PASSWORD at least
cd infra
docker compose --env-file ../.env up --build
```

### Option B — local PostgreSQL
```bash
# once: create a role and two databases (dev + tests)
psql -U postgres -c "create role foodstore login password 'foodstore';"
psql -U postgres -c "create database foodstore owner foodstore;"
psql -U postgres -c "create database foodstore_test owner foodstore;"

cd backend
DB_URL=jdbc:postgresql://localhost:5432/foodstore ./mvnw spring-boot:run
```
The default `DB_URL` is `jdbc:postgresql://localhost:5433/foodstore` (the project-only cluster used on the
original dev machine); override it as above.

The API runs on http://localhost:8080. In the `dev` profile:
- Swagger UI: http://localhost:8080/swagger-ui.html · OpenAPI JSON: http://localhost:8080/v3/api-docs
- OTP codes are **written to the log** instead of being sent by SMS (`[DEV SMS] OTP for +91******3210 is …`)
- A temporary JWT key is generated at startup, so sessions end when the app restarts
- A **synthetic sample catalogue** is loaded (`db/seed-dev`) with sample PIN codes (e.g. 500034 Hyderabad,
  560001 Bengaluru, 400001 Mumbai, 744101 Port Blair — no COD), delivery tiers and coupons (WELCOME10, FLAT100,
  FREESHIP, GHEE15). Try
  `curl "http://localhost:8080/api/v1/products?q=ghee"` or `curl http://localhost:8080/api/v1/categories`.
  All names, prices, tax rates and licence numbers in it are placeholders.
- Uploaded images are stored in `backend/storage/` and served at http://localhost:8080/media/…

### Create the first administrator
There is no default admin account or password. Run once:
```bash
cd backend && ./mvnw -q package -DskipTests
BOOTSTRAP_ADMIN_EMAIL=owner@example.in BOOTSTRAP_ADMIN_PASSWORD='at-least-12-chars' \
BOOTSTRAP_ADMIN_NAME='Store Owner' java -jar target/foodstore-backend-*.jar --bootstrap-admin
```
It refuses to run if an administrator already exists.

## Backend: tests
```bash
cd backend
./mvnw verify                    # unit tests + integration tests (Testcontainers PostgreSQL; needs Docker)

# without Docker: point the integration tests at an existing, disposable database
TEST_DB_URL=jdbc:postgresql://localhost:5432/foodstore_test ./mvnw verify
# (optional TEST_DB_USERNAME / TEST_DB_PASSWORD, default foodstore/foodstore)
```
⚠ Integration tests **truncate every table** in the test database before each test. Never point
`TEST_DB_URL` at a database whose data you care about.

After an intentional API change, regenerate the contract snapshot and commit it:
```bash
UPDATE_OPENAPI=true ./mvnw verify
```

## How the frontend calls the API (summary)
1. `GET /api/v1/auth/csrf` → sets the `XSRF-TOKEN` cookie.
2. Send its value in the `X-XSRF-TOKEN` header on every POST/PUT/PATCH/DELETE.
3. Sign-in endpoints set HttpOnly cookies (`fs_at` access, `fs_rt` refresh; admin: `fs_adm_at`, `fs_adm_rt`).
4. On `401`, call `POST /api/v1/auth/refresh` once, then retry; if that fails, show the sign-in page.

Errors are RFC 9457 Problem Details with a stable `code` field (e.g. `INVALID_CREDENTIALS`, `RATE_LIMITED`).
