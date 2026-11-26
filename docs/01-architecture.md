# 01 — Architecture and decisions

Status: **Draft for owner review** (2026-11-26). Source requirements: [`ECOMMERCE_SPEC.md`](../ECOMMERCE_SPEC.md).

## 1. System overview

```mermaid
flowchart LR
  subgraph Clients
    C[Customer browser]
    A[Admin browser]
  end
  subgraph Edge
    P[Reverse proxy<br/>nginx / Caddy<br/>TLS, gzip, routing]
  end
  subgraph Apps
    S[storefront/<br/>Next.js SSR/ISR]
    AD[admin/<br/>Vite + React SPA<br/>static files]
    B[backend/<br/>Spring Boot modular monolith]
  end
  subgraph Data
    DB[(PostgreSQL)]
    FS[(Object storage<br/>S3-compatible / local disk in dev)]
  end
  subgraph External["External providers (adapters; mocks in dev)"]
    RZ[Razorpay]
    SR[Shiprocket]
    MSG[Email / SMS / WhatsApp]
  end
  C --> P
  A --> P
  P -- "/" --> S
  P -- "/admin" --> AD
  P -- "/api" --> B
  S -- "server-side fetch" --> B
  B --> DB
  B --> FS
  B <--> RZ
  B <--> SR
  B --> MSG
```

Single origin in production (e.g. `https://shop.example.in`): the proxy routes `/` to the storefront,
`/admin` to the admin SPA and `/api` to the backend. One origin means first-party cookies, no CORS in
production, and simpler CSRF handling.

## 2. Repository layout

```
backend/      Spring Boot app (Maven), Flyway migrations, tests
storefront/   Next.js (App Router) + TypeScript + Tailwind
admin/        Vite + React + TypeScript + Tailwind SPA
infra/        docker-compose, nginx config, backup scripts, deployment notes
docs/         These documents, ADRs, generated OpenAPI snapshot
.github/      CI workflows
PROGRESS.md   Completed / remaining / known limitations
```

## 3. Backend module structure

Java base package: `com.foodstore` (brand-neutral, so a brand rename touches config, not code).

Modules (one top-level package each): `auth`, `customer`, `catalog`, `inventory`, `cart`, `checkout`,
`order`, `payment`, `shipping`, `promotion`, `notification`, `reporting`, `content` (banners, pages),
`review`, `invoice`, plus `common` (errors, money, time, audit, security utilities).

Inside each module:

```
catalog/
  api/          @RestController classes + request/response DTOs (records). Only public HTTP surface.
  application/  Services (use cases), transactional boundaries, port interfaces for other modules
  domain/       JPA entities, enums, domain rules (package-private where possible)
  infra/        Repositories, external adapters
```

Rules (enforced with ArchUnit tests from M1):
- Controllers never return entities; DTOs are Java records mapped explicitly (static `of(...)` factories; MapStruct only if mapping volume grows).
- A module may call another module only through its `application` service interfaces — never its
  repositories or entities.
- External providers are hidden behind ports (`PaymentGateway`, `ShippingProvider`, `SmsSender`,
  `EmailSender`, `WhatsAppSender`, `ObjectStorage`) with a `mock` implementation selected by profile.

## 4. Architecture decision records

| # | Decision | Reasoning / alternatives |
|---|---|---|
| ADR-01 | **Modular monolith**, one deployable JAR | Spec requirement; one small team; modules can be extracted later. |
| ADR-02 | **Java 21, Spring Boot 3.5.x, Maven** | Spec. Compiled with `--release 21`; CI and Docker use JDK 21. The dev machine builds with its installed JDK 22 (it can target 21). ⚠ Spring Boot 3.5 open-source support ended in mid-2026; plan an upgrade to Boot 4.x (see PROGRESS.md). |
| ADR-03 | **UUID primary keys** everywhere, generated in the application (time-ordered) | No enumeration of IDs via the API; safe to generate before insert. Human-friendly numbers kept separately (`order_number`, `invoice_number`). |
| ADR-04 | **Money = `BigDecimal` / `NUMERIC(12,2)`**, INR only, `RoundingMode.HALF_UP` at paise | Never floats. Razorpay amounts converted to integer paise only at the adapter boundary. |
| ADR-05 | **Displayed prices include GST** (Indian B2C/MRP practice). Tax is back-calculated per line: `tax = price × rate / (100 + rate)` | Rates per product (HSN) are configuration. CGST+SGST when the shipping state equals the seller's state, IGST otherwise. **Owner must verify rates with a tax adviser.** |
| ADR-06 | **Flyway** owns the schema; Hibernate `ddl-auto=validate` | Reviewable, repeatable migrations. |
| ADR-07 | **PostgreSQL full-text search** (`tsvector` generated column + `pg_trgm` for typos) | Enough for a catalog of hundreds of products; no extra infrastructure. Meilisearch/OpenSearch only if needed later. |
| ADR-08 | **Auth: own JWT access token (15 min) + opaque rotating refresh token (30 days)** | Both delivered as `HttpOnly; Secure; SameSite=Lax` cookies. Refresh tokens stored hashed (SHA-256) with a *family id*; reusing a rotated token revokes the whole family. JWTs signed with RS256; `iss` and `aud` differ per environment, and admin tokens use audience `admin` so a customer token can never call `/api/v1/admin/**`. |
| ADR-09 | **CSRF**: Spring Security `CookieCsrfTokenRepository` (double-submit `XSRF-TOKEN` cookie + `X-XSRF-TOKEN` header) on all cookie-authenticated unsafe methods | Webhooks are exempt (they're authenticated by signatures instead). |
| ADR-10 | **Passwords**: bcrypt (cost 12) via `DelegatingPasswordEncoder` | Upgrade path to Argon2 kept open by the delegating encoder. |
| ADR-11 | **Rate limiting**: Bucket4j in-memory on login, OTP request/verify, register, coupon apply | Fine for one instance. Needs Redis when running more than one instance (documented limitation). |
| ADR-12 | **Errors**: RFC 9457 Problem Details (`application/problem+json`) with a stable `code` field (e.g. `OUT_OF_STOCK`, `COUPON_EXPIRED`) | Frontends switch on `code`, not on message text. |
| ADR-13 | **OpenAPI**: springdoc generated from code. DTOs and controller signatures are written and reviewed *first* in each milestone; the generated `docs/openapi.json` is committed and CI fails if it drifts. Frontends generate TypeScript types with `openapi-typescript`. | One source of truth for the contract; no hand-written drift. |
| ADR-14 | **Inventory reservation at order placement, not add-to-cart** | Carts don't hold stock. `POST /orders` reserves stock atomically (row locks on batches, FEFO). Online-payment reservations expire after 15 min (configurable); COD orders commit immediately. See [03-business-rules](03-business-rules-and-states.md). |
| ADR-15 | **Transactional outbox** (`notification_outbox`) for emails/SMS/WhatsApp and other side effects | Messages are written in the same transaction as the state change; a scheduled dispatcher sends them with retry and backoff. Nothing is lost on a crash, and nothing is sent for rolled-back transactions. |
| ADR-16 | **Scheduled jobs** with Spring `@Scheduled` + ShedLock (JDBC) | Reservation expiry, outbox dispatch, payment reconciliation, low-stock alerts. ShedLock keeps them single-run if we scale out. |
| ADR-17 | **Storefront: Next.js App Router**, server components for catalog pages (ISR, revalidated on admin changes), client components for cart/checkout/account | SEO: metadata, canonical URLs, `sitemap.xml`, `robots.txt`, JSON-LD `Product`. |
| ADR-18 | **Admin: separate Vite + React SPA**, TanStack Query, React Router, React Hook Form + Zod | No SEO needs; simpler static deploy; independent of storefront releases. |
| ADR-19 | **Image storage** behind `ObjectStorage` port: local disk in dev (served at `/media/**`), S3-compatible (AWS S3 / Cloudflare R2 / MinIO) in prod. Upload goes through the backend: format checked by magic bytes (JPEG/PNG/WebP), dimensions checked before decoding, re-encoded (drops EXIF/GPS) to a ≤1600 px main image + ≤400 px thumbnail as JPEG (PNG if transparent) | WebP/AVIF are produced per browser by the storefront image optimiser (`next/image`), so the backend needs no native WebP encoder. Cloudinary remains an option as a different adapter. |
| ADR-20 | **External providers in dev/test = mocks**; Razorpay **test mode** for manual end-to-end checks | No real money or messages outside production. |
| ADR-21 | **Testing**: JUnit 5, Spring Boot Test, Testcontainers PostgreSQL, WireMock for providers; Vitest + Testing Library for frontends; Playwright for E2E | ⚠ Docker isn't installed on the dev machine. Until it is, integration tests can run against a local PostgreSQL test database via a `localdb` test profile. CI (GitHub Actions) has Docker, so Testcontainers always runs there. |
| ADR-22 | **Soft delete / archival** for catalog items (`status = ARCHIVED`); orders, payments, invoices are never deleted | Historical orders keep immutable snapshots, so archiving a product doesn't change past orders. |
| ADR-23 | **Optimistic locking** (`version` column) on aggregates edited by admins (products, variants, coupons, orders); **pessimistic row locks** only for stock and coupon-usage counters during checkout | Prevents lost updates without slowing down normal reads. |
| ADR-24 | **Time**: store `timestamptz` (UTC); display in `Asia/Kolkata` | Business dates (expiry, manufacture) use `date`. |
| ADR-25 | **Spring profiles**: `dev`, `test`, `prod` (+ `mock-providers`). Secrets only from environment variables; `.env.example` holds placeholders | No default production admin password: the first admin is created with a one-off CLI command (`--bootstrap-admin`) that reads the password from an env var. |
| ADR-26 | **`sellable_stock` view is the inventory module's read contract.** It sums unreserved units of ACTIVE batches whose best-before is at least the minimum shelf life away (store setting, India date). Catalog search joins this view; it never reads batch tables | Keeps "what can be sold" defined in one place (SQL), used by search, product pages and the admin stock screen alike. Java FEFO allocation (M4) applies the same rule with row locks. |

## 5. Cross-cutting concerns

- **Logging**: JSON logs in prod, request id (MDC) on every line, a redaction filter for tokens,
  passwords, OTPs, phone/email (masked) and payment signatures.
- **Audit**: every admin write calls `AuditService.record(actor, action, entityType, entityId, before, after)`
  in the same transaction (`audit_logs`).
- **Observability**: Spring Boot Actuator (`health`, `info`, `prometheus` on a private port), uptime check,
  error alerts. Details in M8.
- **Security headers**: CSP, HSTS, `X-Content-Type-Options`, `Referrer-Policy`, set by the proxy and Next.js.
- **Input validation**: Bean Validation on all DTOs; HTML is never accepted from customers (reviews are plain
  text, escaped on render). Admin rich text (banners/pages) is sanitized server-side (OWASP Java HTML Sanitizer).

## 6. Deployment target (initial)

One VPS (2 vCPU / 4 GB) running Docker Compose: proxy (Caddy for automatic TLS), backend, storefront,
PostgreSQL (or managed PostgreSQL), plus nightly `pg_dump` to off-site object storage. The AWS path
(Lightsail/EC2 + RDS + S3) is documented as an alternative in M8. Rollback = redeploy the previous image
tag; Flyway migrations are written to be backward-compatible for one release.
