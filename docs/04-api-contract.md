# 04 — API contract outline (`/api/v1`)

Status: **Draft for owner review** (2026-11-26). This document gives the endpoint inventory and the most
important payloads. Exact DTOs are written as Java records at the start of each milestone, reviewed, and
published as `docs/openapi.json` (ADR-13). Swagger UI is available at `/api/swagger-ui` in dev only.

## Conventions

- JSON, camelCase. Money as **strings** with 2 decimals (`"499.00"`) so no client loses precision.
  Dates `YYYY-MM-DD`; timestamps ISO-8601 with offset (UTC).
- Pagination: `?page=0&size=20&sort=price,asc` → `{ "items": [...], "page": 0, "size": 20, "totalItems": 134, "totalPages": 7 }`. `size` ≤ 100.
- Errors (RFC 9457):
  ```json
  { "type": "https://errors.foodstore.local/out-of-stock", "title": "Out of stock", "status": 409,
    "code": "OUT_OF_STOCK", "detail": "Only 2 left of Ghee 500 ml", "instance": "/api/v1/orders",
    "requestId": "8f2c…", "errors": [ { "field": "items[0].qty", "message": "max 2" } ] }
  ```
- Auth: cookies `access_token` (path `/api`) and `refresh_token` (path `/api/v1/auth`), both HttpOnly.
  Unsafe methods need the `X-XSRF-TOKEN` header. Legend below: 🌐 public, 👤 customer, 🎟 customer or guest token, 🛠 admin (permission).
- Idempotency: `POST /orders` requires an `Idempotency-Key` (UUID). As built in M4, `POST /payments/razorpay/order`
  and refund completion are idempotent by design (they reuse the existing provider order, and a refund can only
  be completed once), so they don't take the header.

## Public / auth

| Method & path | | Notes |
|---|---|---|
| `POST /auth/register` | 🌐 | `{ fullName, email, phone?, password }` → 201, sets cookies, returns `MeResponse` |
| `POST /auth/login` | 🌐 | `{ identifier (email or phone), password }` |
| `POST /auth/otp/request` | 🌐 | `{ phone, purpose }` → 202 (same response whether or not the phone exists) |
| `POST /auth/otp/verify` | 🌐 | `{ phone, code }` → logs in (creates the account if new, purpose LOGIN) |
| `POST /auth/refresh` | 🌐 (cookie) | Rotates the refresh token |
| `POST /auth/logout` | 👤 | Revokes the token family, clears cookies |
| `GET /auth/csrf` | 🌐 | Issues the `XSRF-TOKEN` cookie |
| `POST /admin/auth/login`, `/admin/auth/refresh`, `/admin/auth/logout` | 🌐 | Admin audience; separate cookie names |

## Catalog and content (public)

| Method & path | Notes |
|---|---|
| `GET /categories` | Tree: `[{ id, name, slug, imageUrl, children: [...] }]` |
| `GET /products` | Query: `q`, `category` (slug), `minPrice`, `maxPrice`, `inStock`, `sort` (`relevance`, `price_asc`, `price_desc`, `newest`, `rating`), paging → `ProductSummary[]` `{ id, slug, name, imageUrl, priceFrom, mrpFrom, inStock, avgRating, reviewCount, variants: [{id,name}] }` |
| `GET /products/{slug}` | `ProductDetail`: summary + description, images, variants `[{ id, sku, name, netQuantity, mrp, price, inStock, lowStock }]`, food info (ingredients, allergens, nutrition, storage, vegMark, manufacturer, packer, fssaiLicenseNo, countryOfOrigin, shelfLifeDays), seo |
| `GET /products/{id}/reviews` | Approved reviews, paginated |
| `GET /banners?placement=HOME_HERO` | Active banners |
| `GET /pages/{slug}` | Static content pages |
| `GET /shipping/pincodes/{pincode}` | `{ serviceable, codAvailable, deliveryDaysMin, deliveryDaysMax }` |
| `GET /store/info` | Public settings: name, support phone, WhatsApp link, FSSAI number |

## Customer

| Method & path | | Notes |
|---|---|---|
| `GET /me`, `PATCH /me` | 👤 | `{ id, fullName, email, phone, emailVerified, phoneVerified }` |
| `POST /me/password` | 👤 | Change password (revokes other sessions) |
| `GET/POST /addresses`, `PUT/DELETE /addresses/{id}`, `POST /addresses/{id}/default` | 👤 | DELETE archives |
| `GET /cart` | 👤 or guest (`fs_cart` HttpOnly cookie, created on first add) | `{ items: [{ variantId, productId, productName, productSlug, variantName, sku, thumbUrl, mrp, unitPrice, qty, lineTotal, maxQty, problem: null|UNAVAILABLE|OUT_OF_STOCK|NOT_ENOUGH_STOCK }], itemCount, itemsSubtotal, hasProblems }`. A guest cart is merged into the account cart on the first cart call after sign-in. |
| `PUT /cart/items/{variantId}` `{ qty }`, `DELETE /cart/items/{variantId}`, `DELETE /cart` | 👤/guest | Cart is merged into the user's cart at login |
| `GET /wishlist`, `PUT /wishlist/items/{productId}`, `DELETE /wishlist/items/{productId}` | 👤 | |
| `POST /checkout/quote` | 🎟 | See below |
| `POST /orders` | 🎟 | See below |
| `GET /orders` | 👤 | Order history (summary) |
| `GET /orders/{id}` | 🎟 | Full order with items, statuses, shipment timeline, refunds |
| `POST /orders/{id}/cancel` | 🎟 | `{ reason }`; only while UNFULFILLED |
| `POST /orders/{id}/refund-requests` | 👤 | `{ reason, comment, items?: [{ orderItemId, qty }], imageIds? }` (Phase 2 for returns) |
| `POST /products/{id}/reviews` | 👤 | Verified purchase only; created as PENDING (Phase 2) |

### `POST /checkout/quote` and `POST /orders`

Request (same body for both; `POST /orders` adds the `Idempotency-Key` header):

```json
{
  "items": [ { "variantId": "0193…", "qty": 2 } ],
  "shippingAddressId": "0193…",
  "shippingAddress": null,
  "guest": null,
  "couponCode": "WELCOME10",
  "paymentMethod": "ONLINE",
  "customerNote": "Please call before delivery"
}
```

- Logged-in customers send `shippingAddressId`; guests send `shippingAddress` (full object) plus
  `guest: { email, phone }`. Items are taken from the request (the storefront sends the current cart),
  so the quote is reproducible.

Quote response:

```json
{
  "lines": [ { "variantId": "…", "name": "A2 Cow Ghee – 500 ml", "qty": 2, "unitPrice": "699.00",
               "lineTotal": "1398.00", "discount": "139.80", "taxableValue": "1198.29",
               "gstRate": "5.00", "tax": "59.91" } ],
  "itemsSubtotal": "1398.00", "discountTotal": "139.80", "shippingFee": "0.00", "codFee": "0.00",
  "taxTotal": "59.91", "grandTotal": "1258.20",
  "coupon": { "code": "WELCOME10", "applied": true, "message": null },
  "codAvailable": true, "estimatedDelivery": { "minDays": 3, "maxDays": 6 },
  "warnings": []
}
```
(Figures are illustrative, not real prices or tax rates.)

Order response (201): `{ orderId, orderNumber, status, paymentMethod, grandTotal, guestAccessToken? (only once, for guests), payment: { required: true } }`.

**As built in M4** (exact schemas in `docs/openapi.json`):
- `POST /orders` body: `{ items, shippingAddressId | shippingAddress{fullName, phone, line1, line2?, landmark?,
  city, stateCode, pincode}, guest?{email, phone}, couponCode?, paymentMethod, customerNote? }`. A guest must
  send `shippingAddress` and `guest`. The `Idempotency-Key` header is **required** (`400 IDEMPOTENCY_KEY_REQUIRED`;
  same key + different body → `422 IDEMPOTENCY_KEY_REUSED`). Response 201 `OrderPlaced { orderId, orderNumber,
  status, paymentMethod, paymentStatus, grandTotal, paymentRequired, paymentDueAt, guestAccessToken }`, header
  `Idempotent-Replayed: true|false`. Errors: `OUT_OF_STOCK` (409, `items[]`), `PRODUCT_UNAVAILABLE` (409),
  `COUPON_INVALID` (422, `rejection`), `COD_NOT_AVAILABLE`, `PINCODE_NOT_SERVICEABLE` (422), `RATE_LIMITED`.
- `GET /orders` 👤 → `PageResponse<OrderSummary>`; `GET /orders/{id}` 🎟 → `OrderDetail` (items with tax
  split, amounts, `statuses{status, paymentStatus, codStatus, fulfillmentStatus}`, `paymentDueAt`,
  `canCancel`, `canPay`, address, cancellation, payments, refunds). Another customer's order, or a guest order
  without the right token, is a 404.
- `POST /orders/{id}/cancel` 🎟 `{ reason? }` → `OrderDetail`; `409 ORDER_NOT_CANCELLABLE` once it is being
  prepared or already cancelled.
- Guests authenticate order details, cancellation and payment calls with the `X-Guest-Token` header (no
  cookie). Order history is for signed-in customers only.

## Payments and webhooks

| Method & path | | Notes |
|---|---|---|
| `POST /payments/razorpay/order` | 🎟 | `{ orderId }` → `{ keyId, razorpayOrderId, amountPaise, currency, prefill: { name, email, contact } }` |
| `POST /payments/razorpay/verify` | 🎟 | `{ orderId, razorpayOrderId, razorpayPaymentId, razorpaySignature }` → `{ orderStatus, paymentStatus }` |
| `POST /webhooks/razorpay` | signature | Raw body, `X-Razorpay-Signature`, `x-razorpay-event-id` → `{ status: PROCESSED, DUPLICATE, IGNORED or FAILED }` (200), bad signature 400 |
| `POST /dev/mock-checkout/{razorpayOrderId}` | dev/test only | `{ outcome?: captured, authorized or failed }` → `{ razorpayOrderId, razorpayPaymentId, razorpaySignature, status }`. Plays the Checkout popup with the mock provider; doesn't exist in prod. |

**As built in M4:** `POST /payments/razorpay/order` returns `{ keyId, razorpayOrderId, amountPaise, currency,
orderNumber, prefill }` and is idempotent without a header (it reuses the order's provider order). Errors:
`409 ORDER_NOT_PAYABLE` (COD, already paid, cancelled, window closed), `502 PAYMENT_PROVIDER_ERROR`.
`POST /payments/razorpay/verify` returns the updated `OrderDetail`; `400 PAYMENT_VERIFICATION_FAILED` on a
bad signature or a provider order that isn't this order's. Guests send `X-Guest-Token` on both.
| `POST /webhooks/shiprocket` | token | Phase 2 |

## Admin (`/api/v1/admin/**`, all 🛠)

| Resource | Endpoints | Permission |
|---|---|---|
| Dashboard | `GET /admin/dashboard` (today/7d/30d sales, orders by status, low stock, pending refunds) | any admin role |
| Categories | `GET/POST /admin/categories`, `GET/PUT/DELETE /admin/categories/{id}` (PUT body `{version, category}`; DELETE only when empty) | CATALOG |
| Products | `GET/POST /admin/products` (POST may include initial variants), `GET/PUT /admin/products/{id}` (PUT body `{version, product}`), `POST /admin/products/{id}/status` (ACTIVE/DRAFT/ARCHIVED), `POST /admin/products/{id}/variants`, `PUT /admin/variants/{id}`, `POST /admin/products/{id}/images` (multipart), `PUT /admin/products/{id}/images/order`, `PATCH/DELETE /admin/images/{id}` | CATALOG |
| Inventory | `GET /admin/inventory` (per variant: on hand, reserved, sellable, short-dated, quarantined; `?lowStock=true`), `GET /admin/inventory/variants/{id}/batches`, `POST /admin/inventory/batches` (receive), `POST /admin/inventory/batches/{id}/adjust` `{qtyDelta, type, reason}`, `POST /admin/inventory/batches/{id}/status` (QUARANTINE/RELEASE), `GET /admin/inventory/movements` | INVENTORY (write), INVENTORY or INVENTORY_READ (read) |
| Orders | `GET /admin/orders` (filters: status dimensions, date, payment method, q), `GET /admin/orders/{id}`, `POST /admin/orders/{id}/pack`, `/cancel`, `/cod-collected`, `GET /admin/orders/{id}/packing-slip`. **M4 built:** list (`status`, `paymentStatus`, `paymentMethod`, `fulfillmentStatus`, `from`, `to`, `q` = exact order number / +91 phone / email), detail (`AdminOrderDetail`: order + `userId`, `guest`, stock `reservations`), `cancel {reason?, note?}` (audited). Pack, ship and COD-collected come with shipments in M5. | ORDERS (write), ORDERS or ORDERS_READ (read) |
| Shipments | `POST /admin/orders/{id}/shipments` (manual: courier, awb, trackingUrl), `POST /admin/shipments/{id}/events`, (Phase 2: `/shiprocket`) | ORDERS |
| Refunds | `GET /admin/refunds`, `POST /admin/refunds/{id}/approve`, `/reject`, `/mark-completed`. **M4 built:** `GET /admin/refunds?status=`, `POST /admin/refunds/{id}/mark-completed {reference}` (refunds are created APPROVED automatically; approve/reject arrive with customer refund requests in Phase 2). | REFUNDS |
| Customers | `GET /admin/customers`, `GET /admin/customers/{id}` (orders, addresses), `POST /admin/customers/{id}/disable`, `/cod-block` | SUPPORT |
| Coupons | `GET/POST /admin/coupons`, `GET/PUT /admin/coupons/{id}` (PUT body `{version, coupon}`; code is immutable; `status: DISABLED` switches it off) | MARKETING |
| Shipping config | `GET/PUT /admin/shipping/rates` (replace all tiers), `GET /admin/shipping/pincodes`, `POST /admin/shipping/pincodes/import` (`text/csv`: pincode,state_code,city,zone,cod_available,days_min,days_max,active) | SETTINGS |
| Banners / pages | `GET/POST/PUT /admin/banners`, `GET/PUT /admin/pages/{slug}` | MARKETING |
| Reviews | `GET /admin/reviews?status=PENDING`, `POST /admin/reviews/{id}/approve`, `/reject` (Phase 2) | SUPPORT |
| Reports | `GET /admin/reports/sales?from&to&groupBy=day`, `/products`, `/gst` (Phase 2), CSV export | REPORTS |
| Settings | `GET/PUT /admin/settings` | ADMIN |
| Users | `GET/POST /admin/users`, `PUT /admin/users/{id}/roles` | ADMIN |
| Audit | `GET /admin/audit-logs` | ADMIN |

Role → permission mapping: `ADMIN` = all; `CATALOG_MANAGER` = CATALOG, INVENTORY; `ORDER_MANAGER` =
ORDERS, REFUNDS, INVENTORY (read); `SUPPORT` = SUPPORT, ORDERS (read); `MARKETING` is part of ADMIN for now.
