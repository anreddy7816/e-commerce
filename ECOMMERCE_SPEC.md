# Food e-commerce platform — Claude Code implementation specification

## Goal and scope
Build a production-ready, single-vendor Indian direct-to-consumer store selling ghee, honey, pickles, oils, dry fruits and other food products. Support additional categories without code changes. Responsive customer storefront and separate protected admin portal. INR currency, Asia/Kolkata display timezone, English initially. Mobile apps and marketplace are out of initial scope.

## Instructions for Claude Code
Inspect the existing repository before changing anything. If empty, initialize the structure below. First produce an implementation plan, architecture decisions, database ER model and milestone checklist. Implement incrementally by phase, with runnable code, migrations, tests and documentation in each phase. Do not claim an integration works without testing it. Use sandbox credentials and mock adapters for unavailable external services. Never commit secrets. Ask before destructive operations or major scope changes. Maintain PROGRESS.md with completed tasks, remaining tasks and known limitations. Do not implement all phases in one unreviewed change.

## Technology and architecture
- Java 21, Spring Boot 3.5.x (supported patch), Maven, Spring Data JPA, Hibernate, Spring Security, Bean Validation, Flyway, PostgreSQL, OpenAPI.
- Next.js + React + TypeScript + Tailwind CSS for SEO-friendly storefront; React/TypeScript admin portal. Use compatible supported dependency versions and lockfiles.
- Modular monolith; packages by domain (auth, catalog, inventory, cart, checkout, order, payment, shipping, promotion, customer, notification, reporting). Controllers, services, repositories, DTOs; never expose persistence entities directly.
- Repository: backend/, storefront/, admin/, infra/, docs/. Docker Compose for local PostgreSQL and applications; GitHub Actions for build/test. Production deployment documentation for VPS or AWS.
- Razorpay payments, Shiprocket shipping, S3-compatible storage or Cloudinary, email/SMS/WhatsApp provider adapters. Redis optional, not required initially.

## Customer features and baseline effort
| Feature | Hours |
|---|---:|
| Responsive homepage | 8 |
| Categories | 4 |
| Product listing | 8 |
| Product details | 8 |
| Variants (weight/volume) | 6 |
| Search, filters, sorting | 8 |
| Registration and login | 8 |
| Mobile OTP | 6 |
| Profile | 4 |
| Multiple addresses | 6 |
| Cart | 8 |
| Wishlist | 4 |
| Checkout and guest checkout | 10 |
| Coupons | 6 |
| Payment gateway | 12 |
| COD | 4 |
| Order history | 6 |
| Order tracking | 8 |
| Cancellation/refund requests | 8 |
| Reviews | 8 |
| WhatsApp support | 2 |
| About/contact | 4 |

## Admin features and baseline effort
| Feature | Hours |
|---|---:|
| Admin login and roles | 8 |
| Dashboard | 8 |
| Product CRUD | 12 |
| Category CRUD | 4 |
| Product images | 6 |
| Prices and variants | 8 |
| Inventory | 10 |
| Batch and expiry | 10 |
| Orders | 12 |
| Customers | 6 |
| Coupons | 6 |
| Shipping | 8 |
| Cancellation/refunds | 8 |
| GST invoice | 8 |
| Sales reports | 10 |
| Banners/content | 6 |
| Review moderation | 4 |
| Low-stock alerts | 4 |

## Integrations and infrastructure effort
| Feature | Hours |
|---|---:|
| Shiprocket | 12 |
| Email | 4 |
| SMS | 4 |
| WhatsApp notifications | 6 |
| Analytics | 3 |
| Search Console and SEO | 6 |
| Image storage | 5 |
| Architecture | 8 |
| Database design | 8 |
| Backend setup | 4 |
| Frontend setup | 4 |
| Security | 8 |
| Unit/integration tests | 16 |
| E2E tests | 12 |
| Performance | 6 |
| Docker | 4 |
| CI/CD | 6 |
| Deployment | 6 |
| Backups | 4 |
| Monitoring | 6 |

## Data model (proposed)
Use UUID or bigint consistently, timestamps, constraints, indexes and optimistic locking where needed. Tables: users, roles, user_roles, addresses, categories, products, product_variants, product_images, inventory_batches, inventory_movements, stock_reservations, carts, cart_items, wishlists, wishlist_items, coupons, coupon_redemptions, orders, order_items, payments, payment_events, refunds, shipments, shipment_events, invoices, reviews, banners, notification_outbox, audit_logs. Store immutable order item price/tax/product snapshots and shipping address snapshots. Use BigDecimal and PostgreSQL NUMERIC for money. Unique SKU, order number, provider event ID and idempotency keys. Store quantities in consistent units. Avoid hard deletion of historical order data.

## API contract (proposed, versioned /api/v1)
Public: GET /categories, /products, /products/{slug}; POST /auth/register, /auth/login, /auth/refresh, /auth/logout, /auth/otp/request, /auth/otp/verify. Customer: /me, /addresses, /cart, /wishlist, POST /checkout/quote, POST /orders, GET /orders/{id}, POST /orders/{id}/cancel, POST /orders/{id}/refund-requests, POST /products/{id}/reviews. Guest checkout uses secure scoped token. Payment: POST /payments/razorpay/order, /payments/razorpay/verify, /webhooks/razorpay. Shipping: /webhooks/shiprocket. Admin: /admin/products, /categories, /inventory, /orders, /customers, /coupons, /shipments, /refunds, /reports, /banners, /reviews under admin prefix. Define exact request/response DTOs and OpenAPI before implementation. Use pagination, validation and consistent Problem Details errors.

## Critical business rules and acceptance criteria
- Server computes price, discounts, tax, delivery charges and final payable amount; never trust client totals. Validate coupon limits and eligibility atomically.
- Inventory reservations must be atomic, expire safely and prevent overselling; use FEFO (first-expiring-first-out) for eligible food batches; exclude expired stock. Audit stock changes.
- Order, payment, fulfillment and refund states are separate. Document valid transitions. Pending online payment cannot trigger fulfillment. COD has separate collection/reconciliation status.
- Verify Razorpay signatures and webhook authenticity using provider documentation; idempotent handling of duplicates, retries and out-of-order events. Verify amount/currency/order linkage. Never store card details. Reconcile payments and refunds.
- Validate serviceable PIN codes, shipping fees and tracking; provide manual shipping fallback. Authenticate shipping webhooks according to provider capabilities.
- Enforce customer ownership and admin permissions on every endpoint. Hash passwords, rate-limit login/OTP, rotate refresh tokens, use secure HttpOnly cookies where appropriate and protect against CSRF/XSS. Separate dev/test/prod secrets and token issuer/audience. Audit admin changes; redact sensitive data from logs.
- Food product fields: ingredients, allergens, nutrition, net quantity, MRP, manufacturer/packer details, FSSAI information, storage instructions, batch, manufacturing and best-before/expiry dates as applicable. Configurable GST/HSN, invoice numbering and tax breakdown. Do not assume tax rates or licence requirements; owner must verify with qualified advisers. Include privacy, terms, shipping, cancellation/refund and grievance contact pages.
- Accessible responsive UI, loading/error/empty states, SEO metadata, canonical URLs, sitemap, robots and product structured data. Optimize images. Never fabricate reviews or food health claims.
- Tests: auth/authorization, pricing, coupons, stock concurrency, duplicate webhooks, failed payments, COD, refund, expiry, shipping and full checkout. Use Testcontainers for PostgreSQL and mocked external services. Include E2E customer and admin flows.

## Delivery phases
1. MVP: catalog, responsive storefront, cart, checkout, online payment/COD, basic admin, inventory, manual shipping, essential security/testing and deployment. Target 160–200 hours (aggressive estimate).
2. Automation: courier integration, GST invoices, refunds, reviews, notifications, reports, batch inventory and production hardening. Additional 180–220 hours (indicative).
3. Growth: subscriptions, loyalty, referral, wholesale, multilingual support and optional AI. Estimate separately after requirements.

## Original schedule (10-week full-time target)
W1 architecture; W1–2 database/auth; W2–3 catalog; W4 cart/checkout; W4–5 payments/orders; W5–6 admin/inventory; W7 shipping/notifications; W8 reports/invoices/SEO; W9–10 testing/security; W10 launch. Sequence dependencies before implementation.

## Future feature estimates
Subscriptions 16h; loyalty 12h; referrals 12h; Telugu/Hindi/English 20h; abandoned cart 8h; wholesale 16h; distributors 24h; AI recommendations 16h; AI chatbot 16h; React Native apps 120–180h; marketplace 100–160h; multi-warehouse 24h. These are rough incremental estimates, not launch requirements.

## Operating budget (indicative INR/year)
Domain 800–1500; server 6000–18000; database 0–12000; image storage 0–3000; SSL 0; email 0–3000; SMS/OTP 2000–6000; backups/monitoring 1000–4000. Total 9800–47500 excluding transaction fees, courier, WhatsApp, packaging and marketing. Verify actual provider prices.

## Configuration and deliverables
Provide .env.example with placeholders for database, JWT, Razorpay, shipping, storage and messaging; separate Spring profiles; local seed data for sample ghee variants and categories; no default production admin password. Provide README with exact setup/build/test commands, API docs, ER diagram, deployment/rollback and backup/restore instructions. CI must run backend and frontend tests/builds. Use synthetic data only.

## Decisions pending owner confirmation
Brand name/logo, product list and pricing, delivery regions, COD eligibility, tax and invoice rules, food licence details, return policy, hosting and provider accounts. Use clearly labelled placeholders/configuration until confirmed. No real payment or messaging in development.

## Corrected baseline estimate
Customer 146h + admin 138h + integrations 40h + infrastructure 92h = 416h. With 15% contingency: approximately 479h (60 eight-hour working days, or 27 weeks at 3h/day, 6 days/week). Future features listed above total 384–504h. Estimates are planning assumptions, not guarantees; allow extra time for provider onboarding, compliance and production validation.
