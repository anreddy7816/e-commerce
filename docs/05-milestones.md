# 05 — Milestones and checklist

Status: **Draft for owner review** (2026-11-26).

Each milestone is **one reviewable change**: runnable code, migrations, tests and doc updates. I stop at the end of
each one for your review before starting the next. Hours come from the spec's baseline and are planning estimates,
not guarantees.

## Dependency order

```mermaid
flowchart LR
  M0[M0 Plan] --> M1[M1 Foundation + auth]
  M1 --> M2[M2 Catalog + inventory]
  M2 --> M3[M3 Cart, wishlist, pricing, coupons]
  M3 --> M4[M4 Orders + payments + COD]
  M2 --> M5[M5 Admin portal MVP]
  M4 --> M5
  M2 --> M6[M6 Storefront]
  M4 --> M6
  M5 --> M7[M7 E2E + hardening]
  M6 --> M7
  M7 --> M8[M8 Deploy + ops]
```

## Phase 1 — MVP (target 160–200 h)

### M0 — Plan ✅
- [x] Architecture and ADRs — [01](01-architecture.md)
- [x] Data model and ER diagram — [02](02-data-model.md)
- [x] Business rules and state machines — [03](03-business-rules-and-states.md)
- [x] API contract outline — [04](04-api-contract.md)
- [x] Milestones (this file), PROGRESS.md, README skeleton, .gitignore

### M1 — Backend foundation and auth (~24 h) ✅
Built with JDK 22 targeting Java 21. Docker Compose and the CI workflow are written but not yet run (no Docker locally; CI runs on first push).
- [x] Maven project (Spring Boot 3.5.x, Java 21), Maven wrapper, profiles `dev`/`test`/`prod`, `.env.example`
- [x] `infra/docker-compose.yml` (PostgreSQL 17 + backend); local-PostgreSQL alternative documented
- [x] Common: Problem Details handler, error codes, injectable clock, request-id filter, PII masking helpers + audit redaction, audit service (money utilities moved to M3 with pricing; a log-pattern redaction filter is in M7)
- [x] Flyway `V1__identity.sql`
- [x] Register, login, refresh rotation with reuse detection, logout, CSRF, cookies
- [x] Mobile OTP (mock SMS adapter), rate limiting, account lockout
- [x] Separate admin audience/login; role → permission mapping; `--bootstrap-admin` command
- [x] `/me`, addresses CRUD (ownership enforced)
- [x] springdoc + `docs/openapi.json` snapshot check; ArchUnit module rules
- [x] Tests: auth flows, token reuse, lockout, OTP limits, ownership 404s, admin vs customer audience
- [x] GitHub Actions: backend build + tests (Testcontainers)

### M2 — Catalog and inventory (~40 h) ✅
- [x] `V2__catalog.sql`, `V3__inventory.sql`; dev seed (synthetic ghee/honey/pickle/oil/dry fruit products, variants, batches)
- [x] Public catalog API: category tree, product list (search, filters, sort, paging), product detail by slug
- [x] Admin: category CRUD, product CRUD with food label fields, variants and prices, image upload (local storage adapter; resized JPEG/PNG main + thumbnail, WebP/AVIF via the storefront optimiser)
- [x] Inventory: batches (receive), adjustments, movements ledger, availability calculation (FEFO, minimum shelf life), expiry job, low-stock list
- [x] Tests: search/filter, slug uniqueness, price ≤ MRP, availability excludes expired/short-dated batches, audit on admin writes

### M3 — Cart, wishlist, pricing, coupons, delivery (~30 h) ✅
- [x] `V4__…` migration; sample pincodes and delivery rates
- [x] Cart (user + guest cookie, merged into the account cart on the first cart call after sign-in), wishlist
- [x] Admin APIs for coupons, delivery rates and PIN code CSV import (backend only; screens come in M5)
- [x] `QuoteService` + pure `PriceCalculator`: GST-inclusive tax split, CGST/SGST vs IGST, coupons (all types/limits), shipping fee, COD eligibility
- [x] `POST /checkout/quote`; pincode check endpoint
- [x] Tests: pricing table-driven cases incl. rounding, every coupon rule, non-serviceable pincodes, COD limits

### M4 — Orders, payments, COD (~40 h) ✅ (awaiting review)
The Razorpay adapter is tested against a local fake of its REST API. It has not been run against Razorpay test mode yet (no test keys).
- [x] `V5__orders_payments.sql` migration
- [x] `POST /orders` with idempotency, FEFO reservation with row locks, coupon reservation, snapshots, order numbers
- [x] Reservation expiry job (checks the provider first); cancellation (customer/admin) with stock return
- [x] Razorpay adapter + mock adapter: create order, verify signature + API fetch, webhook (signature, dedupe, out-of-order), reconciliation job
- [x] COD flow and COD status (pending collection, not collected on cancel; collected/remitted arrive with shipping in M5); manual refund records (Razorpay refunds API in Phase 2)
- [x] Notification outbox + mock email/SMS senders; order confirmation and cancellation templates
- [x] Guest order access token
- [x] Customer order history/detail; admin order list/detail/cancel; admin refund list/complete
- [x] Tests: **concurrent checkout can't oversell** (parallel threads on the last units), duplicate/out-of-order webhooks, bad signature, amount mismatch, payment after expiry, failed payment, COD, cancellation returns stock, coupon limit under concurrency

### M5 — Admin portal MVP (~30 h)
- [ ] Vite + React + TS + Tailwind; login, role-aware navigation, generated API types
- [ ] Backend for fulfilment: `V6__shipping_content.sql` (shipments, shipment events), pack, manual ship with AWB, delivery updates, COD collected/remitted, packing slip
- [ ] Dashboard, categories, products/variants/images, inventory & batches, orders (pack, manual ship, cancel, COD collected), customers, coupons, shipping rates/pincodes, refunds, banners/pages, settings
- [ ] Loading/error/empty states, form validation, optimistic-lock conflict message
- [ ] Vitest component tests; CI build

### M6 — Storefront (~40 h)
- [ ] Next.js + TS + Tailwind; layout, header/search, footer with policy pages, WhatsApp support button
- [ ] Home (banners, categories, featured), category/listing with filters and sort, product detail (variants, food info, pincode check)
- [ ] Cart, checkout (logged-in and guest), Razorpay Checkout integration, COD, confirmation
- [ ] Account: login/register/OTP, profile, addresses, order history, order detail with tracking, cancel
- [ ] SEO: metadata, canonical, sitemap, robots, JSON-LD Product/Breadcrumb, image optimization; accessibility checks
- [ ] Vitest tests; CI build

### M7 — E2E tests and hardening (~20 h)
- [ ] Playwright: guest COD checkout, logged-in online checkout (mock gateway), cancellation, admin creates product → visible in store, admin ships order → customer sees tracking
- [ ] Security pass: headers/CSP, CSRF, authZ sweep test over every admin endpoint, dependency scan, log-redaction test
- [ ] Performance: indexes checked with `EXPLAIN`, catalog caching/ISR, Lighthouse on key pages

### M8 — Deployment and operations (~16 h)
- [ ] Production Dockerfiles, `docker-compose.prod.yml`, Caddy config
- [ ] VPS deployment guide (+ AWS alternative), rollback procedure
- [ ] Nightly `pg_dump` backup to object storage + **tested** restore procedure
- [ ] Monitoring: health checks, uptime alerts, error alerting, log retention
- [ ] README complete: setup/build/test/deploy commands

## Phase 2 — Automation (additional 180–220 h, indicative)

- [ ] Shiprocket integration (serviceability, AWB, labels, pickup, tracking webhook), manual fallback kept
- [ ] GST invoices (gap-free numbering, PDF, credit notes) — rules confirmed by owner's adviser
- [ ] Refund workflow with Razorpay refunds API + return requests with photos
- [ ] Reviews (verified purchase) and moderation
- [ ] Real email/SMS/WhatsApp providers; templates for all order events
- [ ] Sales, product and GST reports with CSV export
- [ ] Low-stock / expiry alerts to admins
- [ ] Analytics (GA4 or Plausible), Search Console setup
- [ ] S3-compatible / Cloudinary storage adapter in production
- [ ] Production hardening: Redis-backed rate limits if multi-instance, load test

## Phase 3 — Growth (estimate separately)
Subscriptions, loyalty, referrals, wholesale, Telugu/Hindi, abandoned cart, AI features, mobile apps.
