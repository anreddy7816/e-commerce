# 03 — Business rules and state machines

Status: **Draft for owner review** (2026-11-26). Values marked ⚙ are configurable in `store_settings`;
values marked ❓ need owner confirmation.

## 1. Order state is four separate dimensions

An order is described by four independent statuses, each with its own allowed transitions. Any transition
not shown below is rejected with `409 INVALID_STATE_TRANSITION`.

| Dimension | Column | Values |
|---|---|---|
| Order lifecycle | `orders.status` | PENDING_PAYMENT, CONFIRMED, CANCELLED, COMPLETED |
| Online payment | `orders.payment_status` (derived from `payments`) | NOT_REQUIRED (COD), PENDING, PAID, FAILED, PARTIALLY_REFUNDED, REFUNDED |
| COD collection | `orders.cod_status` | NOT_APPLICABLE, PENDING_COLLECTION, COLLECTED, REMITTED, NOT_COLLECTED |
| Fulfilment | `orders.fulfillment_status` | UNFULFILLED, PACKED, SHIPPED, OUT_FOR_DELIVERY, DELIVERED, DELIVERY_FAILED, RTO_IN_TRANSIT, RETURNED_TO_ORIGIN |

### 1.1 Order lifecycle

```mermaid
stateDiagram-v2
  [*] --> PENDING_PAYMENT: POST /orders (ONLINE)
  [*] --> CONFIRMED: POST /orders (COD)
  PENDING_PAYMENT --> CONFIRMED: payment captured (verify or webhook)
  PENDING_PAYMENT --> CANCELLED: reservation expired / payment failed and not retried / customer cancels
  CONFIRMED --> CANCELLED: customer (only while UNFULFILLED) / admin
  CONFIRMED --> COMPLETED: delivered and (paid or COD collected), after return window ⚙
  CANCELLED --> [*]
  COMPLETED --> [*]
```

### 1.2 Online payment (`payments.status` per attempt)

```mermaid
stateDiagram-v2
  [*] --> CREATED: Razorpay order created
  CREATED --> AUTHORIZED: payment.authorized
  CREATED --> CAPTURED: payment.captured (auto-capture)
  AUTHORIZED --> CAPTURED: payment.captured
  CREATED --> FAILED: payment.failed
  AUTHORIZED --> FAILED: authorization voided/expired
  FAILED --> [*]
  CAPTURED --> [*]
```

- Several attempts per order are allowed (customer retries). The order becomes PAID when **any** attempt
  is CAPTURED with `amount == orders.grand_total` and `currency == INR`.
- Statuses only move forward: a late `payment.authorized` arriving after `payment.captured` is recorded in
  `payment_events` but doesn't change anything.
- **Exception (M4):** `FAILED → CAPTURED` is allowed. Razorpay documents that a `payment.failed` can be
  followed by `payment.captured` for the same payment (e.g. UPI retries), so a capture always wins.
- If a capture arrives for an order that has already been CANCELLED (reservation expired), the system tries to
  re-reserve stock. If that succeeds, the order is reinstated as CONFIRMED; if not, it raises an automatic
  full refund and an admin alert.

### 1.3 COD collection

```mermaid
stateDiagram-v2
  [*] --> PENDING_COLLECTION: COD order confirmed
  PENDING_COLLECTION --> COLLECTED: delivered (courier webhook / admin marks)
  PENDING_COLLECTION --> NOT_COLLECTED: RTO / refused
  COLLECTED --> REMITTED: admin reconciles courier remittance
```

### 1.4 Fulfilment

```mermaid
stateDiagram-v2
  [*] --> UNFULFILLED
  UNFULFILLED --> PACKED: admin
  PACKED --> SHIPPED: shipment created with AWB (manual or Shiprocket)
  SHIPPED --> OUT_FOR_DELIVERY
  SHIPPED --> DELIVERED
  OUT_FOR_DELIVERY --> DELIVERED
  OUT_FOR_DELIVERY --> DELIVERY_FAILED
  DELIVERY_FAILED --> OUT_FOR_DELIVERY: re-attempt
  DELIVERY_FAILED --> RTO_IN_TRANSIT
  SHIPPED --> RTO_IN_TRANSIT
  RTO_IN_TRANSIT --> RETURNED_TO_ORIGIN
```

**Guard:** `UNFULFILLED → PACKED` requires `orders.status = CONFIRMED`. A PENDING_PAYMENT order can never
be packed or shipped.

### 1.5 Refunds

```mermaid
stateDiagram-v2
  [*] --> REQUESTED: customer refund request
  [*] --> APPROVED: auto (cancellation of paid order) / admin-initiated
  REQUESTED --> APPROVED: admin
  REQUESTED --> REJECTED: admin (reason required)
  APPROVED --> PROCESSING: sent to Razorpay / manual bank transfer started
  PROCESSING --> COMPLETED: refund.processed webhook / admin confirms manual
  PROCESSING --> FAILED: refund.failed
  FAILED --> PROCESSING: admin retries
```

Order `payment_status` becomes PARTIALLY_REFUNDED or REFUNDED from Σ completed refunds. COD orders that
are refunded after collection use manual bank/UPI refunds (`payment_id` null, admin records the reference).

## 2. Checkout and pricing (server is the only source of truth)

`POST /checkout/quote` and `POST /orders` share one `PricingService`. The client sends only variant IDs,
quantities, address/pincode, coupon code and payment method. **Totals sent by the client are ignored.**

1. Load variants; reject inactive/archived (`PRODUCT_UNAVAILABLE`) and qty > available (`OUT_OF_STOCK`,
   including how many are available).
2. `items_subtotal = Σ unit_price × qty` (prices include GST).
3. Coupon: validate status, dates, `min_order_value`, category eligibility, first-order rule, total limit and
   per-user limit (per phone for guests). Discount = PERCENT (capped at `max_discount`) / FLAT (≤ eligible
   subtotal) / FREE_SHIPPING. The discount is split across eligible lines in proportion to their value; the
   last line absorbs the rounding difference.
4. Shipping: pincode must exist in `serviceable_pincodes` and be active (`PINCODE_NOT_SERVICEABLE`). Fee
   comes from `delivery_rates` for the zone and the post-discount subtotal. Free-shipping threshold ⚙ ❓.
5. COD: allowed only if the pincode has `cod_available`, the order total is between ⚙ `cod_min` and
   `cod_max` ❓, and the customer is not COD-blocked. `cod_fee` ⚙ ❓.
6. Tax per line (prices include GST): `taxable = (line_total − line_discount) × 100 / (100 + rate)`;
   `tax = (line_total − line_discount) − taxable`. Intra-state (ship state = seller state ⚙) → CGST = SGST =
   tax / 2; otherwise IGST = tax. Tax on shipping/COD fees ❓ (configurable rate, default treated as included at 18%,
   **adviser to confirm**).
7. `grand_total = items_subtotal − discount_total + shipping_fee + cod_fee`. Rounded to paise at each line.

**As implemented in M3** (`QuoteService` + pure `PriceCalculator`):
- On a *quote*, a coupon that can't be applied doesn't fail the request: the response carries
  `coupon.applied = false` with a stable `rejection` (NOT_FOUND, NOT_ACTIVE, MIN_ORDER_NOT_MET,
  NO_ELIGIBLE_ITEMS, USAGE_LIMIT_REACHED, ALREADY_USED, FIRST_ORDER_ONLY, SIGN_IN_REQUIRED) and a message.
  Order placement (M4) will treat a rejected coupon as an error instead.
- `min_order_value` is compared with the undiscounted item subtotal. Category-limited coupons match the
  product's category **or any of its parent categories**.
- First-order coupons need an identified customer (signed in, or a guest phone number). Per-customer limits
  count RESERVED/CONFIRMED redemptions by account or phone.
- Delivery tier = the zone's tier with the highest minimum ≤ (subtotal − discount). A zone with no tiers is
  treated as not serviceable. FREE_SHIPPING zeroes the delivery fee but not the COD fee.
- COD limits are checked against the total **including** delivery and COD fees.
- Without a destination (cart page), delivery/COD are not calculated and tax is estimated as intra-state.
- A PIN code must belong to the state chosen in the address (otherwise `VALIDATION_FAILED`).
- CGST = tax / 2 rounded half-up, SGST = the remainder, so the two always add up to the tax.

## 3. Placing an order (`POST /orders`) — one database transaction

1. Require the `Idempotency-Key` header. If the key was seen with the same request hash, return the stored
   response; a different hash → `422 IDEMPOTENCY_KEY_REUSED`.
2. Re-run pricing (as above).
3. **Reserve stock, FEFO:** for each line, lock eligible batches with
   `SELECT … FROM inventory_batches WHERE variant_id = ? AND status = 'ACTIVE' AND (best_before IS NULL OR best_before >= :minDate) ORDER BY best_before NULLS LAST, received_on, id FOR UPDATE`.
   Allocate across batches in that order (`qty_reserved += n`), insert `stock_reservations` and
   `inventory_movements(RESERVE)`. Variants are always locked in sorted ID order so concurrent checkouts
   can't deadlock. Not enough stock → roll back, `409 OUT_OF_STOCK`.
4. **Coupon:** lock the coupon row (`FOR UPDATE`), re-check the limits, `used_count += 1`, insert
   `coupon_redemptions(RESERVED)`.
5. Insert the order and its items with full snapshots. Order number comes from `number_sequences`.
6. ONLINE → status PENDING_PAYMENT, reservations expire at `now + 15 min` ⚙. COD → status CONFIRMED,
   reservations COMMITTED immediately (`qty_on_hand −= n`, `qty_reserved −= n`, movement COMMIT_SALE),
   redemption CONFIRMED.
7. Outbox: "order placed" notification (COD) — online orders notify on payment capture.

**Expiry job** (every minute, ShedLock): ACTIVE reservations past `expires_at` on PENDING_PAYMENT orders
→ RELEASED (`qty_reserved −= n`, movement RELEASE). The order → CANCELLED (reason `PAYMENT_TIMEOUT`), the coupon
redemption → RELEASED (`used_count −= 1`). It first checks with Razorpay that no payment was captured.

**Payment capture:** reservations → COMMITTED (stock leaves `qty_on_hand`), coupon → CONFIRMED,
order → CONFIRMED.

**Cancellation:** committed stock is returned to the same batches (movement RETURN). Paid orders get an
APPROVED refund for the amount paid automatically.

**Expired stock:** a daily job marks batches past `best_before` as EXPIRED and writes them off
(movement WRITE_OFF_EXPIRED). Batches inside the minimum remaining shelf life are not sold but stay visible to admins.

**As implemented in M4:**
- *Idempotency:* the key row is inserted inside the order transaction. A parallel request with the same key
  waits for the first; it then gets the stored response (201, header `Idempotent-Replayed: true`) or, if the
  first failed (e.g. out of stock), runs normally. **Failed requests don't use up the key.** Keys are kept
  24 h and are scoped to the caller (account, or guest phone + email). Guest access tokens are stored only as
  hashes, so a replayed guest request returns a **new** token and the previous one stops working.
- *Lock order* is always: order row → stock batches (variants by id, batches FEFO) → coupon row. This is what
  keeps concurrent checkouts, cancellations and payment captures from deadlocking.
- *Stock reservation* is all-or-nothing: every line's batches are locked and allocated first; only if all
  lines fit is anything reserved. Otherwise `409 OUT_OF_STOCK` lists `{variantId, requested, available}`.
- *Coupon use* is an atomic `UPDATE coupons SET used_count = used_count + 1 WHERE used_count < limit`; the
  per-customer limit is re-counted while that row lock is held. A coupon that can't be applied fails the
  order with `422 COUPON_INVALID` and the same `rejection` values as the quote.
- *Order numbers* (`FS-2026-001001`) and refund numbers (`RF-2026-000001`) come from PostgreSQL sequences, so
  checkouts never wait on a shared counter. A rolled-back checkout leaves a gap, which is acceptable for these
  numbers. GST invoice numbers (Phase 2) must be gap-free and will use `number_sequences` instead.
- *Customer cancellation* is allowed while PENDING_PAYMENT, or CONFIRMED and UNFULFILLED. *Admin cancellation*
  is also allowed while PACKED. Cancelling a COD order sets `cod_status = NOT_COLLECTED`. The coupon use is
  given back on every cancellation.
- *Payment window:* the expiry job runs every minute. For each overdue order it first asks the provider for
  the order's payments. A capture found there confirms the order instead of cancelling it. If the provider
  can't be reached, the order is **left alone** until the next run, because it is never cancelled on a guess.
  Orders where Checkout was never opened are cancelled without asking the provider.
- *Late capture:* reinstating is attempted only for orders cancelled with reason PAYMENT_TIMEOUT. A payment
  for an order the customer or an admin cancelled is refunded (`LATE_PAYMENT`). A second captured payment
  for an already-paid order is refunded too (`DUPLICATE_PAYMENT`).
- *Amount mismatch:* a capture whose amount or currency differs from the order is recorded on the payment
  (`failureReason = AMOUNT_MISMATCH…`), logged as an error, and **not** applied. Someone has to review it.
- *Refunds (M4):* created APPROVED automatically (cancelled paid order, late or duplicate payment). An admin
  pays the money back outside the system (Razorpay dashboard or bank/UPI) and records it with
  `POST /admin/refunds/{id}/mark-completed {reference}`. The order then becomes REFUNDED or
  PARTIALLY_REFUNDED; refunds of duplicate payments don't count towards that. Calling the Razorpay refunds API
  is Phase 2.
- *Notifications:* COD confirmations are queued at placement. An online order's confirmation is queued at
  placement but **held**, and is only sent once the payment is captured. This lets a guest's one-time link
  token go into the email without being stored anywhere else. If the order is cancelled first, the held
  message is deleted. Tokens are removed from the outbox once a message is sent or given up on. Customers
  with no email address (OTP sign-ups) get an SMS instead.

## 4. Razorpay

- Create: backend creates the Razorpay order (`amount` in paise = `grand_total × 100`, `currency=INR`,
  `receipt=order_number`, `notes.order_id`), stores it in `payments(CREATED)` and returns `key_id`, the
  Razorpay order id and the amount to the client.
- Checkout callback (`/payments/razorpay/verify`): verify `HMAC_SHA256(razorpay_order_id + "|" + razorpay_payment_id, key_secret)`
  with a constant-time comparison, then **fetch the payment from the Razorpay API** to confirm status, amount,
  currency and order id before marking it captured. The browser callback alone is never trusted.
- Webhook (`/webhooks/razorpay`): verify `X-Razorpay-Signature = HMAC_SHA256(raw_body, webhook_secret)`; reject
  with 400 if it doesn't match. Dedupe on the `x-razorpay-event-id` header (unique in `payment_events`).
  Always return 2xx quickly once the event is stored, then process it in the same request (or async on failure,
  with retry). Events handled: `payment.authorized`, `payment.captured`, `payment.failed`, `order.paid`,
  `refund.processed`, `refund.failed`.
- Reconciliation job (every 15 min): for PENDING_PAYMENT orders older than 5 min and PROCESSING refunds,
  fetch status from the Razorpay API and apply the same handlers (this covers missed webhooks).
- No card data is ever received or stored; only Razorpay ids, method type and failure codes.
- Signature formats, API shapes and webhook behaviour were re-checked against Razorpay's docs on 2026-11-27.
  Razorpay's checkout guide signs `order_id + "|" + razorpay_payment_id` using **the order id our server
  created**, so we check the signature against our stored provider order and not just the id the browser
  sends. Webhooks must be answered with 2xx **within 5 s**; failed deliveries are retried for 24 h, then the
  webhook is disabled. Event order is not guaranteed and duplicates are expected.
- **As implemented in M4:**
  - `POST /payments/razorpay/order` reuses the newest provider order of the order (several attempts are fine
    until one is captured). It is idempotent by design, so no `Idempotency-Key` is needed.
  - The verify callback checks the signature *before* calling Razorpay, so random callers can't make us call
    the API. If the fetched payment is only `authorized`, the order stays pending until the capture arrives.
  - The webhook signature is checked before anything is stored; bad or missing signatures get 400 and leave
    no row. If processing fails, the event is stored with `processing_error` and still answered 200. A
    redelivery of a failed event is processed again, and reconciliation also picks it up.
  - Stored event payloads have personal and instrument fields removed (email, contact, vpa, card, bank
    account, notes…).
  - Reconciliation runs every 5 min for PENDING_PAYMENT orders older than 5 min. Every path (callback,
    webhook, reconciliation, expiry check) goes through the same `PaymentStateService.apply`.
  - `refund.*` events are stored but not acted on yet (refunds are manual in M4).
  - In dev/test, `MockPaymentGateway` replaces Razorpay, and `POST /api/v1/dev/mock-checkout/{razorpayOrderId}`
    plays the Checkout popup. Neither exists in the `prod` profile.

## 5. Shipping

- MVP: manual shipping. Admin enters courier, AWB and tracking URL and updates statuses by hand; customer sees
  the tracking timeline.
- Phase 2: Shiprocket adapter (create order, AWB, label, pickup; tracking webhook). Shiprocket's webhook
  authentication options will be checked at implementation (expected: a secret token header configured in
  their panel + IP allow-list if available). Duplicate tracking events are deduped. Manual fallback stays available.

## 6. Security rules per endpoint

| Area | Rule |
|---|---|
| Customer endpoints | Every query filters by `user_id = principal`; accessing another user's resource returns **404** (no existence leak). |
| Guest orders | `GET /orders/{id}` with `X-Guest-Token`: token is 32 random bytes, stored as SHA-256 and only valid for that order. Shown once on the confirmation page and in the email link (`/orders/{id}#token=…`: in the URL fragment, which browsers never send to servers). Account orders can't be opened with a token; guest orders can't be opened by signing in. |
| Admin endpoints | Audience `admin` + role/permission (`@PreAuthorize`). Every write is audited. |
| Login | Generic error messages; lockout after 5 failures for 15 min ⚙; rate limit by IP and identifier. |
| OTP | 6 digits, 5 min expiry, max 5 verify attempts, max 3 requests / 15 min per phone and 10 / hour per IP; codes stored hashed; mock SMS sender in dev (code written to the log in dev only). |
| Uploads | Admin only; JPEG/PNG/WebP only, magic bytes checked, ≤ 5 MB, re-encoded. |

## 7. Food compliance (data and display)

The product page shows ingredients, allergens, nutrition table, net quantity, MRP (inclusive of all taxes),
veg/non-veg mark, manufacturer/packer name and address, FSSAI licence number, storage instructions, country of
origin and best-before guidance. Batch and manufacture/expiry dates are tracked per batch and printed on the
invoice/packing slip. **The system doesn't decide which fields are legally required — the owner must confirm
this with a qualified adviser.** No health claims or reviews are invented in seed data or templates.

## 8. Open business questions (placeholders until confirmed) ❓

| Topic | Placeholder used |
|---|---|
| Brand name / logo | "Desi Pantry" (config only), text logo |
| Seller state / GSTIN | Telangana (`TS`), GSTIN `PLACEHOLDER` |
| GST rates per category | All configurable per product; seed uses an obviously labelled placeholder rate |
| Delivery regions | Seed: a few sample pincodes in each zone (synthetic) |
| Shipping fees / free threshold | ₹60 below ₹999, free above (placeholder) |
| COD | Allowed ₹199–₹3,000, fee ₹40 (placeholder) |
| Return / cancellation policy | Cancel until packed; no returns of opened food items except damage/wrong item within 48 h (placeholder text) |
| Reservation TTL | 15 min |
| Min remaining shelf life to sell | 30 days |
