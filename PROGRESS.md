# Progress

Last updated: 2026-11-26

## Current milestone
**M3 — Cart, wishlist, pricing, coupons, delivery**: implemented and tested locally, **waiting for owner review**.
Next: **M4 — Orders, payments, COD**.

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
- 2026-11-26 — **M2**:
  - Flyway `V2__catalog.sql` (categories, products with food-label fields, variants, images; full-text +
    trigram indexes) and `V3__inventory.sql` (batches, movement ledger, `sellable_stock` view, min-shelf-life
    setting). Dev-only synthetic seed `db/seed-dev/R__dev_seed.sql` (7 categories, 11 products, 18 variants,
    18 batches incl. out-of-stock, low-stock and short-dated examples).
  - Public API: category tree; product listing with full-text search, typo tolerance, category (incl.
    sub-categories), price, stock and veg filters, 5 sort orders, paging; product page by slug with food info,
    breadcrumb and in-stock / low-stock flags (exact counts are not exposed). 60 s `Cache-Control`.
  - Admin catalog (permission CATALOG): categories (cycle/depth checks, delete only when empty), products
    (draft → publish with completeness checks, unpublish, archive), variants (SKU unique, price ≤ MRP, last
    active variant protected), optimistic locking via `version`, image upload/reorder/alt text/remove.
  - Admin inventory (INVENTORY write, INVENTORY_READ read): receive batches (date checks), adjust
    (ADJUSTMENT/DAMAGE/RETURN, never below reserved), quarantine/release, per-variant stock overview,
    low-stock list, movement ledger; daily expiry job (00:15 IST, ShedLock) writes off expired batches.
  - FEFO allocator (pure function, unit-tested) ready for M4 reservations.
  - Money/decimals serialised as strings; standard `PageResponse`; local object storage served at `/media/**`.
  - **Tests: 111 passing** (34 unit, 77 integration).
- 2026-11-26 — **M3**:
  - Flyway `V4__cart_promotion_shipping.sql`: carts, cart_items, wishlists, wishlist_items, coupons,
    coupon_redemptions, serviceable_pincodes, delivery_rates; placeholder settings (seller state TS, COD
    ₹199–₹3,000, 18% GST on fees). Dev seed: 9 PIN codes in 3 zones, delivery tiers, 4 sample coupons.
  - Cart: guest carts via HttpOnly `fs_cart` cookie (token stored hashed, 30-day expiry, nightly clean-up job),
    account carts, merge after sign-in, live prices and per-line stock problems, quantity checked against
    sellable stock. Wishlist (product level).
  - Pricing: pure `PriceCalculator` (GST-inclusive back-calculation, CGST/SGST vs IGST, proportional discount
    allocation, GST on delivery/COD fees) and `QuoteService` (stock checks, destination from saved address /
    typed address / PIN code, coupon eligibility, delivery tiers, COD rules). `POST /api/v1/checkout/quote`
    for guests and customers; public `GET /api/v1/shipping/pincodes/{pincode}`.
  - Coupons: PERCENT (with cap), FLAT, FREE_SHIPPING; dates, minimum order, category (incl. parents), total
    and per-customer limits, first-order-only. Admin API with audit.
  - Admin API for delivery tiers (replace all) and PIN-code CSV import with per-row error report.
  - **Tests: 153 passing** (45 unit incl. 2,000 random-basket rounding checks, 108 integration).

## Remaining
See [docs/05-milestones.md](docs/05-milestones.md) (M4–M8, Phase 2, Phase 3).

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
- **Publishing rules (owner to confirm):** a product can be published only with ingredients, manufacturer
  name + address, veg/non-veg mark, GST rate, HSN code, an active variant, an active category and an FSSAI
  licence number. The FSSAI requirement can be switched off (`app.catalog.require-fssai-to-publish`).
- **Minimum remaining shelf life to sell = 30 days** (placeholder; store setting
  `inventory.min_remaining_shelf_days`). Batches closer to their best-before are kept but not sold.
- Typo-tolerant search catches typical misspellings (`honney`, `pikle`, `almnds`) but not very short words with
  a missing letter (`gee` → ghee). Good enough for a catalogue of this size; a search engine is not needed yet.
- Public catalogue responses are cacheable for 60 s, so admin changes can take up to a minute to appear when a
  CDN/proxy caches them. The storefront (M6) will revalidate pages on demand.
- Removing a product image keeps its files in storage (order history may show the thumbnail). An orphan-file
  clean-up job is a later task.
- **Pricing placeholders (owner/adviser to confirm):** seller state Telangana; delivery and COD fees are
  treated as including 18% GST; COD allowed for totals ₹199–₹3,000 (fees included); delivery tiers and
  PIN codes in the seed are invented. All are settings or admin data, not code.
- Coupon usage counters (`used_count`, redemptions) are written by order placement, which arrives in M4. Until
  then limits are checked but nothing consumes them, and first-order coupons treat everyone as a first-time buyer.
- A guest cart is merged into the account cart on the first cart request after signing in (not during the
  sign-in call itself), so the storefront should load the cart right after sign-in.
- Seed data uses the same placeholder GST rate (5%) and invented HSN/FSSAI numbers for every product; they are
  only for local testing.
