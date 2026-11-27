# 02 — Data model

Status: **Draft for owner review** (2026-11-26).

## Conventions

- PK `id UUID` (application-generated, time-ordered). FK columns are named `<entity>_id`.
- Every table has `created_at timestamptz NOT NULL DEFAULT now()` and `updated_at timestamptz NOT NULL`.
  Admin-editable aggregates also have `version bigint NOT NULL DEFAULT 0` (optimistic locking).
- Money: `NUMERIC(12,2)`, currency fixed to INR (a `currency char(3)` column only on payment/refund records).
- Enums stored as `varchar` with `CHECK` constraints (easier to evolve than PG enum types).
- Quantities: integer count of **variant units** (e.g. 3 × "Ghee 500 ml jar"). Net content per unit lives on
  the variant (`net_quantity_value` + `net_quantity_unit`: `G`, `KG`, `ML`, `L`, `PCS`).
- No hard deletes for catalog, orders, payments, invoices; `status`/`archived_at` instead.
- Tables added beyond the spec's list (needed by the design): `refresh_tokens`, `otp_challenges`,
  `serviceable_pincodes`, `delivery_rates`, `store_settings`, `number_sequences`, `idempotency_keys`,
  `pages`, `shedlock`.

## ER diagram — core commerce

```mermaid
erDiagram
  users ||--o{ user_roles : has
  roles ||--o{ user_roles : grants
  users ||--o{ addresses : owns
  users ||--o{ refresh_tokens : has
  users ||--o| carts : has
  users ||--o| wishlists : has
  wishlists ||--o{ wishlist_items : contains
  carts ||--o{ cart_items : contains

  categories ||--o{ categories : parent_of
  categories ||--o{ products : groups
  products ||--o{ product_variants : has
  products ||--o{ product_images : has
  products ||--o{ reviews : receives
  product_variants ||--o{ inventory_batches : stocked_as
  inventory_batches ||--o{ inventory_movements : logs
  inventory_batches ||--o{ stock_reservations : reserved_in
  product_variants ||--o{ cart_items : in
  product_variants ||--o{ wishlist_items : in

  users ||--o{ orders : places
  orders ||--o{ order_items : contains
  order_items }o--|| product_variants : "snapshot of"
  orders ||--o{ stock_reservations : holds
  orders ||--o{ payments : paid_by
  payments ||--o{ payment_events : logs
  orders ||--o{ refunds : has
  payments ||--o{ refunds : refunded_via
  orders ||--o{ shipments : shipped_as
  shipments ||--o{ shipment_events : logs
  orders ||--o| invoices : billed_by
  coupons ||--o{ coupon_redemptions : used_in
  orders ||--o| coupon_redemptions : applies
  users ||--o{ reviews : writes
```

## ER diagram — supporting tables

```mermaid
erDiagram
  users ||--o{ audit_logs : "actor of"
  users ||--o{ otp_challenges : requests
  serviceable_pincodes }o--|| delivery_rates : "zone →"
  notification_outbox
  banners
  pages
  store_settings
  number_sequences
  idempotency_keys
```

## Table definitions

### Identity and customers

| Table | Key columns | Constraints / indexes |
|---|---|---|
| `users` | `email citext NULL`, `phone varchar(15) NULL` (E.164), `password_hash NULL`, `full_name`, `status` (ACTIVE, LOCKED, DISABLED), `email_verified_at`, `phone_verified_at`, `last_login_at`, `failed_login_count`, `locked_until` | Unique partial index on `email` and on `phone` (where not null); `CHECK (email IS NOT NULL OR phone IS NOT NULL)` |
| `roles` | `code` (CUSTOMER, ADMIN, CATALOG_MANAGER, ORDER_MANAGER, SUPPORT), `name` | Unique `code`. Permission mapping is in code (enum → authorities). |
| `user_roles` | `user_id`, `role_id` | PK (`user_id`, `role_id`) |
| `refresh_tokens` | `user_id`, `token_hash varchar(64)`, `family_id uuid`, `audience` (CUSTOMER/ADMIN), `expires_at`, `revoked_at`, `replaced_by_id`, `user_agent`, `ip` | Unique `token_hash`; index `family_id` |
| `otp_challenges` | `phone`, `purpose` (LOGIN, VERIFY_PHONE, GUEST_CHECKOUT), `code_hash`, `expires_at`, `attempts`, `consumed_at` | Index (`phone`, `created_at`) |
| `addresses` | `user_id`, `label`, `full_name`, `phone`, `line1`, `line2`, `landmark`, `city`, `state_code` (ISO 3166-2:IN, e.g. `TS`), `pincode varchar(6)`, `is_default`, `archived_at` | Partial unique (`user_id`) where `is_default AND archived_at IS NULL`; `CHECK (pincode ~ '^[1-9][0-9]{5}$')` |

### Catalog

| Table | Key columns | Constraints / indexes |
|---|---|---|
| `categories` | `parent_id NULL`, `name`, `slug`, `description`, `image_key`, `sort_order`, `status` (ACTIVE, HIDDEN), `seo_title`, `seo_description` | Unique `slug` |
| `products` | `category_id`, `name`, `slug`, `short_description`, `description`, `status` (DRAFT, ACTIVE, ARCHIVED), `hsn_code`, `gst_rate NUMERIC(5,2)`, **food label fields**: `ingredients`, `allergens text[]`, `nutrition jsonb` (per-100 g/ml table), `storage_instructions`, `shelf_life_days`, `veg_mark` (VEG, NON_VEG), `manufacturer_name`, `manufacturer_address`, `packer_name`, `packer_address`, `fssai_license_no`, `country_of_origin` (default IN), `attributes jsonb` (category-specific extras, e.g. honey "floral source"), `seo_title`, `seo_description`, `search_vector tsvector GENERATED`, `avg_rating NUMERIC(2,1)`, `review_count` | Unique `slug`; GIN on `search_vector`; GIN trigram on `name`; index (`category_id`, `status`) |
| `product_variants` | `product_id`, `sku`, `name` (e.g. "500 ml"), `net_quantity_value NUMERIC(10,3)`, `net_quantity_unit`, `mrp`, `price`, `compare_at_price NULL`, `weight_grams` (shipping weight), `length_cm`/`width_cm`/`height_cm`, `low_stock_threshold`, `status`, `sort_order` | Unique `sku`; `CHECK (price > 0 AND price <= mrp)` |
| `product_images` | `product_id`, `variant_id NULL`, `storage_key`, `thumb_key`, `alt_text`, `width`, `height`, `sort_order` | Index (`product_id`, `sort_order`) |

### Inventory

| Table | Key columns | Constraints / indexes |
|---|---|---|
| `inventory_batches` | `variant_id`, `batch_code`, `manufactured_on date`, `best_before date NULL`, `received_on`, `cost_price NULL`, `qty_received`, `qty_on_hand`, `qty_reserved`, `status` (ACTIVE, QUARANTINED, DEPLETED, EXPIRED), `version` | Unique (`variant_id`, `batch_code`); `CHECK (qty_on_hand >= 0 AND qty_reserved >= 0 AND qty_reserved <= qty_on_hand)`; index (`variant_id`, `status`, `best_before`) for FEFO |
| `inventory_movements` | `batch_id`, `variant_id`, `type` (RECEIPT, RESERVE, RELEASE, COMMIT_SALE, RETURN, ADJUSTMENT, DAMAGE, WRITE_OFF_EXPIRED, QUARANTINE, RELEASE_QUARANTINE), `qty_after`, `qty_delta`, `reserved_delta`, `reason`, `reference_type`, `reference_id`, `actor_id NULL` | Append-only; index (`batch_id`, `created_at`) |
| `stock_reservations` | `order_id`, `order_item_id`, `batch_id`, `qty`, `status` (ACTIVE, COMMITTED, RELEASED, EXPIRED), `expires_at` | Index (`status`, `expires_at`) for the expiry job; index `order_id` |

Available to sell for a variant = Σ(`qty_on_hand − qty_reserved`) over ACTIVE batches where Implemented as the view `sellable_stock` (ADR-26).
`best_before IS NULL OR best_before >= today + min_remaining_shelf_days` (store setting, default 30).

### Cart and wishlist

| Table | Key columns | Constraints / indexes |
|---|---|---|
| `carts` | `user_id NULL`, `guest_token_hash NULL`, `expires_at` | Exactly one of `user_id` / `guest_token_hash` (CHECK); each unique. Guest carts expire after 30 days of inactivity. Guest carts merge into the user cart at login. |
| `cart_items` | `cart_id`, `variant_id`, `qty` | Unique (`cart_id`, `variant_id`); `CHECK (qty BETWEEN 1 AND 20)` |
| `wishlists` | `user_id` | Unique `user_id` |
| `wishlist_items` | `wishlist_id`, `product_id` (product level; a size is chosen when adding to cart) | Unique (`wishlist_id`, `product_id`) |

### Promotions

| Table | Key columns | Constraints / indexes |
|---|---|---|
| `coupons` | `code citext`, `description`, `type` (PERCENT, FLAT, FREE_SHIPPING), `value`, `max_discount NULL`, `min_order_value`, `starts_at`, `ends_at`, `usage_limit_total NULL`, `usage_limit_per_user`, `used_count`, `first_order_only`, `applicable_category_ids uuid[] NULL`, `status`, `version` | Unique `code` |
| `coupon_redemptions` | `coupon_id`, `order_id` (FK added in M4 with `orders`), `user_id NULL`, `phone NULL` (for guest limits), `discount_amount`, `status` (RESERVED, CONFIRMED, RELEASED) | Unique `order_id`; index (`coupon_id`, `user_id`) |

### Orders

| Table | Key columns | Constraints / indexes |
|---|---|---|
| `orders` | `order_number` (e.g. `FS-2026-000123`), `user_id NULL`, `guest_email`, `guest_phone`, `guest_access_token_hash NULL`, `status`, `payment_method` (ONLINE, COD), `payment_status`, `cod_status`, `fulfillment_status`, **shipping address snapshot** (`ship_name`, `ship_phone`, `ship_line1`, `ship_line2`, `ship_landmark`, `ship_city`, `ship_state_code`, `ship_pincode`), billing snapshot (same fields, nullable = same as shipping), `customer_gstin NULL`, `items_subtotal`, `discount_total`, `shipping_fee`, `cod_fee`, `tax_total`, `grand_total`, `coupon_code NULL`, `placed_at`, `confirmed_at`, `cancelled_at`, `cancel_reason`, `customer_note`, `version` | Unique `order_number`; index (`user_id`, `placed_at DESC`); index (`status`, `placed_at`) |
| `order_items` | `order_id`, `variant_id`, **snapshot**: `product_name`, `variant_name`, `sku`, `hsn_code`, `image_key`, `mrp`, `unit_price`, `qty`, `line_discount`, `taxable_value`, `gst_rate`, `cgst`, `sgst`, `igst`, `line_total` | Index `order_id`. Never updated after placement. |
| `idempotency_keys` | `key`, `scope` (e.g. `POST /orders`), `user_or_guest_ref`, `request_hash`, `response_status`, `response_body jsonb`, `expires_at` | Unique (`scope`, `key`) |

### Payments and refunds

| Table | Key columns | Constraints / indexes |
|---|---|---|
| `payments` | `order_id`, `provider` (RAZORPAY, COD), `provider_order_id`, `provider_payment_id NULL`, `amount`, `currency`, `status` (CREATED, AUTHORIZED, CAPTURED, FAILED), `method_detail` (upi/card/netbanking — no card data), `failure_code`, `failure_reason`, `captured_at`, `version` | Unique `provider_order_id`; unique `provider_payment_id` (where not null) |
| `payment_events` | `provider`, `provider_event_id`, `event_type`, `payment_id NULL`, `payload jsonb` (redacted), `signature_valid`, `processed_at`, `processing_error` | **Unique (`provider`, `provider_event_id`)** → duplicate webhooks are ignored |
| `refunds` | `order_id`, `payment_id NULL` (null for COD/bank refunds), `refund_number`, `type` (CANCELLATION, RETURN, GOODWILL), `amount`, `currency`, `reason`, `customer_comment`, `status`, `provider_refund_id NULL`, `requested_by`, `approved_by`, `processed_at`, `version` | Unique `refund_number`; unique `provider_refund_id`; total refunded ≤ amount paid (checked in service + reconciliation) |

**As built in M4 (`V5__orders_payments.sql`), differences from the plan above:**
- `orders`: `contact_name`, `contact_email`, `contact_phone` hold the contact for every order (account or guest)
  instead of `guest_email` / `guest_phone`. Added `taxable_total`, `cgst_total`, `sgst_total`, `igst_total`,
  `intra_state`, `paid_payment_id`, `payment_due_at` (end of the payment window), `paid_at`, `cancel_note`,
  `cancelled_by` (CUSTOMER/ADMIN/SYSTEM). There is no billing-address snapshot yet; it comes with GST invoices.
  CHECKs enforce `grand_total = items_subtotal − discount_total + shipping_fee + cod_fee`, COD ↔ payment
  status consistency, and "account or guest token".
- `order_items`: `line_no`, `product_id`, `image_url` (instead of `image_key`), and `line_subtotal`, with
  `line_total = line_subtotal − line_discount` checked.
- `stock_reservations`: added `variant_id` and status RETURNED (committed units given back on cancellation).
- `payments`: one row per **attempt**. `provider_order_id` is *not* unique, because one Razorpay order can
  have several attempts; (`provider`, `provider_payment_id`) is unique. Provider values: RAZORPAY, MOCK.
  Added `authorized_at`, `failed_at`. `method` is the method type only.
- `payment_events`: `provider_payment_id`, `received_at`; only signature-verified events are stored.
- `refunds`: types CANCELLATION, DUPLICATE_PAYMENT, LATE_PAYMENT, RETURN, GOODWILL; `manual_reference`,
  `completed_by`, `completed_at`.
- `idempotency_keys`: primary key (`scope`, `idem_key`), `owner_ref` (account or hashed guest contact).
- `notification_outbox`: status HELD (queued but waiting, e.g. for the payment); `sent_at`.
- Sequences `order_number_seq` and `refund_number_seq` instead of `number_sequences` rows (see docs/03 §3).
- `coupon_redemptions.order_id` now has its foreign key to `orders`.
- Settings: `order.reservation_ttl_minutes` (15), `store.name` (placeholder).

### Shipping

| Table | Key columns | Constraints / indexes |
|---|---|---|
| `serviceable_pincodes` | `pincode varchar(6)`, `state_code`, `city`, `zone`, `cod_available`, `delivery_days_min`, `delivery_days_max`, `active` | PK `pincode`. Seeded from a CSV supplied by the owner/courier. |
| `delivery_rates` | `zone`, `min_order_value`, `fee`, `cod_fee` | Unique (`zone`, `min_order_value`). Fee = row with highest `min_order_value` ≤ subtotal. |
| `shipments` | `order_id`, `provider` (MANUAL, SHIPROCKET), `courier_name`, `awb_number`, `tracking_url`, `provider_shipment_id`, `status`, `weight_grams`, `shipped_at`, `delivered_at`, `label_key` | Unique (`provider`, `awb_number`) |
| `shipment_events` | `shipment_id`, `provider_event_id NULL`, `status`, `location`, `description`, `occurred_at`, `payload jsonb` | Unique (`shipment_id`, `provider_event_id`) |

### Invoices, content, reviews

| Table | Key columns | Constraints / indexes |
|---|---|---|
| `invoices` | `order_id`, `invoice_number` (gap-free per financial year, e.g. `INV/2026-27/000045`), `issued_at`, `seller_gstin`, `seller_name`, `seller_address`, `place_of_supply_state`, `taxable_total`, `cgst_total`, `sgst_total`, `igst_total`, `grand_total`, `pdf_key`, `status` (ISSUED, CANCELLED), `credit_note_of NULL` | Unique `invoice_number`; unique `order_id` where status = ISSUED |
| `number_sequences` | `name` (ORDER, INVOICE_2026_27, REFUND), `next_value` | Locked `FOR UPDATE` when issuing → gap-free invoice numbers |
| `reviews` | `product_id`, `user_id`, `order_item_id` (verified purchase), `rating smallint`, `title`, `body`, `status` (PENDING, APPROVED, REJECTED), `moderated_by`, `moderated_at` | Unique (`user_id`, `product_id`); `CHECK (rating BETWEEN 1 AND 5)`. Only buyers of delivered orders may review. |
| `banners` | `title`, `subtitle`, `image_key`, `mobile_image_key`, `link_url`, `placement` (HOME_HERO, HOME_STRIP, CATEGORY), `starts_at`, `ends_at`, `sort_order`, `active` | |
| `pages` | `slug` (about, contact, privacy, terms, shipping-policy, refund-policy, grievance), `title`, `body_html` (sanitized), `seo_title`, `seo_description`, `published` | Unique `slug` |
| `store_settings` | `key`, `value jsonb` | PK `key`. Store name, seller GSTIN/state, FSSAI no., support phone/WhatsApp, COD limits, reservation TTL, min shelf days, invoice prefix. |

### Operations

| Table | Key columns | Constraints / indexes |
|---|---|---|
| `notification_outbox` | `channel` (EMAIL, SMS, WHATSAPP), `template`, `recipient` (masked in logs), `payload jsonb`, `status` (PENDING, SENT, FAILED, DEAD), `attempts`, `next_attempt_at`, `last_error`, `dedupe_key` | Unique `dedupe_key`; index (`status`, `next_attempt_at`) |
| `audit_logs` | `actor_id`, `actor_role`, `action`, `entity_type`, `entity_id`, `before jsonb`, `after jsonb` (sensitive fields removed), `ip`, `request_id` | Append-only; index (`entity_type`, `entity_id`), (`actor_id`, `created_at`) |
| `shedlock` | standard ShedLock schema | |

## Migration plan

| Migration | Milestone | Tables |
|---|---|---|
| `V1__identity.sql` | M1 | users, roles, user_roles, refresh_tokens, otp_challenges, addresses, audit_logs, store_settings, number_sequences, shedlock |
| `V2__catalog.sql` | M2 | categories, products, product_variants, product_images |
| `V3__inventory.sql` | M2 | inventory_batches, inventory_movements |
| `V4__cart_wishlist_promotion.sql` | M3 | carts, cart_items, wishlists, wishlist_items, coupons, coupon_redemptions, serviceable_pincodes, delivery_rates |
| `V5__orders_payments.sql` ✅ | M4 | orders, order_items, stock_reservations, idempotency_keys, payments, payment_events, refunds, notification_outbox, order/refund number sequences |
| `V6__shipping_content.sql` | M5–M6 | shipments, shipment_events, banners, pages |
| `V7__invoices_reviews.sql` | Phase 2 | invoices, reviews |
| `R__dev_seed.sql` | M2+ | Synthetic seed data, loaded only by the `dev` profile (separate Flyway location) |
