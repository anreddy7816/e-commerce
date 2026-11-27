-- M4: orders, stock reservations, idempotency keys, payments, payment events, refunds, notification outbox.
-- Order state is four independent dimensions (docs/03 §1); every one has its own CHECK.

-- ---------------------------------------------------------------- orders
CREATE TABLE orders (
    id                      uuid PRIMARY KEY,
    order_number            varchar(20)    NOT NULL,
    user_id                 uuid REFERENCES users (id),
    contact_name            varchar(120)   NOT NULL,
    contact_email           citext,
    contact_phone           varchar(15)    NOT NULL,
    guest_access_token_hash varchar(64),
    status                  varchar(20)    NOT NULL,
    payment_method          varchar(10)    NOT NULL,
    payment_status          varchar(20)    NOT NULL,
    cod_status              varchar(20)    NOT NULL,
    fulfillment_status      varchar(20)    NOT NULL DEFAULT 'UNFULFILLED',
    -- shipping address snapshot (never changes after placement)
    ship_name               varchar(120)   NOT NULL,
    ship_phone              varchar(15)    NOT NULL,
    ship_line1              varchar(200)   NOT NULL,
    ship_line2              varchar(200),
    ship_landmark           varchar(120),
    ship_city               varchar(80)    NOT NULL,
    ship_state_code         varchar(2)     NOT NULL,
    ship_pincode            varchar(6)     NOT NULL,
    -- amounts (GST-inclusive prices; tax_total includes GST on fees)
    items_subtotal          numeric(12, 2) NOT NULL,
    discount_total          numeric(12, 2) NOT NULL DEFAULT 0,
    shipping_fee            numeric(12, 2) NOT NULL DEFAULT 0,
    cod_fee                 numeric(12, 2) NOT NULL DEFAULT 0,
    taxable_total           numeric(12, 2) NOT NULL,
    cgst_total              numeric(12, 2) NOT NULL DEFAULT 0,
    sgst_total              numeric(12, 2) NOT NULL DEFAULT 0,
    igst_total              numeric(12, 2) NOT NULL DEFAULT 0,
    tax_total               numeric(12, 2) NOT NULL DEFAULT 0,
    grand_total             numeric(12, 2) NOT NULL,
    coupon_code             citext,
    intra_state             boolean        NOT NULL,
    customer_note           varchar(500),
    paid_payment_id         uuid,
    payment_due_at          timestamptz,
    placed_at               timestamptz    NOT NULL,
    confirmed_at            timestamptz,
    paid_at                 timestamptz,
    cancelled_at            timestamptz,
    cancel_reason           varchar(30),
    cancel_note             varchar(500),
    cancelled_by            varchar(10),
    version                 bigint         NOT NULL DEFAULT 0,
    created_at              timestamptz    NOT NULL DEFAULT now(),
    updated_at              timestamptz    NOT NULL DEFAULT now(),
    CONSTRAINT orders_number_uq UNIQUE (order_number),
    CONSTRAINT orders_status_chk CHECK (status IN ('PENDING_PAYMENT', 'CONFIRMED', 'CANCELLED', 'COMPLETED')),
    CONSTRAINT orders_method_chk CHECK (payment_method IN ('ONLINE', 'COD')),
    CONSTRAINT orders_payment_status_chk CHECK (payment_status IN
        ('NOT_REQUIRED', 'PENDING', 'PAID', 'FAILED', 'PARTIALLY_REFUNDED', 'REFUNDED')),
    CONSTRAINT orders_cod_status_chk CHECK (cod_status IN
        ('NOT_APPLICABLE', 'PENDING_COLLECTION', 'COLLECTED', 'REMITTED', 'NOT_COLLECTED')),
    CONSTRAINT orders_fulfillment_chk CHECK (fulfillment_status IN ('UNFULFILLED', 'PACKED', 'SHIPPED',
        'OUT_FOR_DELIVERY', 'DELIVERED', 'DELIVERY_FAILED', 'RTO_IN_TRANSIT', 'RETURNED_TO_ORIGIN')),
    CONSTRAINT orders_cancel_reason_chk CHECK (cancel_reason IS NULL OR cancel_reason IN
        ('CUSTOMER_REQUEST', 'PAYMENT_TIMEOUT', 'ADMIN', 'OUT_OF_STOCK', 'FRAUD_SUSPECTED', 'OTHER')),
    CONSTRAINT orders_owner_chk CHECK (user_id IS NOT NULL OR guest_access_token_hash IS NOT NULL),
    CONSTRAINT orders_method_status_chk CHECK (
        (payment_method = 'COD' AND payment_status IN ('NOT_REQUIRED', 'PARTIALLY_REFUNDED', 'REFUNDED'))
        OR (payment_method = 'ONLINE' AND cod_status = 'NOT_APPLICABLE')),
    CONSTRAINT orders_amounts_chk CHECK (items_subtotal >= 0 AND discount_total >= 0 AND shipping_fee >= 0
        AND cod_fee >= 0 AND grand_total >= 0 AND grand_total = items_subtotal - discount_total + shipping_fee + cod_fee),
    CONSTRAINT orders_ship_pincode_chk CHECK (ship_pincode ~ '^[1-9][0-9]{5}$')
);
CREATE INDEX orders_user_placed_idx ON orders (user_id, placed_at DESC) WHERE user_id IS NOT NULL;
CREATE INDEX orders_status_placed_idx ON orders (status, placed_at DESC);
CREATE INDEX orders_pending_due_idx ON orders (payment_due_at) WHERE status = 'PENDING_PAYMENT';
CREATE INDEX orders_contact_phone_idx ON orders (contact_phone);

CREATE TABLE order_items (
    id            uuid PRIMARY KEY,
    order_id      uuid           NOT NULL REFERENCES orders (id),
    line_no       integer        NOT NULL,
    variant_id    uuid           NOT NULL REFERENCES product_variants (id),
    product_id    uuid           NOT NULL REFERENCES products (id),
    -- snapshot at placement
    product_name  varchar(200)   NOT NULL,
    variant_name  varchar(100)   NOT NULL,
    sku           varchar(64)    NOT NULL,
    hsn_code      varchar(8),
    image_url     varchar(500),
    mrp           numeric(12, 2) NOT NULL,
    unit_price    numeric(12, 2) NOT NULL,
    qty           integer        NOT NULL,
    line_subtotal numeric(12, 2) NOT NULL,
    line_discount numeric(12, 2) NOT NULL DEFAULT 0,
    taxable_value numeric(12, 2) NOT NULL,
    gst_rate      numeric(5, 2)  NOT NULL,
    cgst          numeric(12, 2) NOT NULL DEFAULT 0,
    sgst          numeric(12, 2) NOT NULL DEFAULT 0,
    igst          numeric(12, 2) NOT NULL DEFAULT 0,
    line_total    numeric(12, 2) NOT NULL,
    created_at    timestamptz    NOT NULL DEFAULT now(),
    CONSTRAINT order_items_line_uq UNIQUE (order_id, line_no),
    CONSTRAINT order_items_qty_chk CHECK (qty > 0),
    CONSTRAINT order_items_amounts_chk CHECK (unit_price >= 0 AND line_discount >= 0
        AND line_total = line_subtotal - line_discount)
);
CREATE INDEX order_items_order_idx ON order_items (order_id);

-- coupon_redemptions (M3) now point at real orders
ALTER TABLE coupon_redemptions
    ADD CONSTRAINT coupon_redemptions_order_fk FOREIGN KEY (order_id) REFERENCES orders (id);

-- ---------------------------------------------------------------- stock reservations (inventory module)
CREATE TABLE stock_reservations (
    id            uuid PRIMARY KEY,
    order_id      uuid        NOT NULL REFERENCES orders (id),
    order_item_id uuid        NOT NULL REFERENCES order_items (id),
    batch_id      uuid        NOT NULL REFERENCES inventory_batches (id),
    variant_id    uuid        NOT NULL REFERENCES product_variants (id),
    qty           integer     NOT NULL,
    status        varchar(20) NOT NULL DEFAULT 'ACTIVE',
    expires_at    timestamptz,
    version       bigint      NOT NULL DEFAULT 0,
    created_at    timestamptz NOT NULL DEFAULT now(),
    updated_at    timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT stock_reservations_qty_chk CHECK (qty > 0),
    CONSTRAINT stock_reservations_status_chk CHECK (status IN ('ACTIVE', 'COMMITTED', 'RELEASED', 'EXPIRED', 'RETURNED'))
);
CREATE INDEX stock_reservations_order_idx ON stock_reservations (order_id);
CREATE INDEX stock_reservations_active_idx ON stock_reservations (expires_at) WHERE status = 'ACTIVE';

-- ---------------------------------------------------------------- idempotency
CREATE TABLE idempotency_keys (
    scope           varchar(40)  NOT NULL,
    idem_key        varchar(100) NOT NULL,
    owner_ref       varchar(80)  NOT NULL,
    request_hash    varchar(64)  NOT NULL,
    response_status integer,
    response_body   jsonb,
    expires_at      timestamptz  NOT NULL,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    PRIMARY KEY (scope, idem_key)
);
CREATE INDEX idempotency_keys_expiry_idx ON idempotency_keys (expires_at);

-- ---------------------------------------------------------------- payments
-- One row per payment attempt. A Razorpay order can see several attempts (retries inside Checkout), so
-- provider_order_id is not unique; provider_payment_id is.
CREATE TABLE payments (
    id                  uuid PRIMARY KEY,
    order_id            uuid           NOT NULL REFERENCES orders (id),
    provider            varchar(20)    NOT NULL,
    provider_order_id   varchar(64)    NOT NULL,
    provider_payment_id varchar(64),
    amount              numeric(12, 2) NOT NULL,
    currency            varchar(3)     NOT NULL DEFAULT 'INR',
    status              varchar(20)    NOT NULL DEFAULT 'CREATED',
    method              varchar(20),
    failure_code        varchar(100),
    failure_reason      varchar(500),
    authorized_at       timestamptz,
    captured_at         timestamptz,
    failed_at           timestamptz,
    version             bigint         NOT NULL DEFAULT 0,
    created_at          timestamptz    NOT NULL DEFAULT now(),
    updated_at          timestamptz    NOT NULL DEFAULT now(),
    CONSTRAINT payments_provider_chk CHECK (provider IN ('RAZORPAY', 'MOCK')),
    CONSTRAINT payments_status_chk CHECK (status IN ('CREATED', 'AUTHORIZED', 'CAPTURED', 'FAILED')),
    CONSTRAINT payments_amount_chk CHECK (amount > 0)
);
CREATE UNIQUE INDEX payments_provider_payment_uq ON payments (provider, provider_payment_id)
    WHERE provider_payment_id IS NOT NULL;
CREATE INDEX payments_provider_order_idx ON payments (provider, provider_order_id);
CREATE INDEX payments_order_idx ON payments (order_id);

-- Every authenticated webhook delivery; the unique key makes duplicates harmless.
CREATE TABLE payment_events (
    id                uuid PRIMARY KEY,
    provider          varchar(20)  NOT NULL,
    provider_event_id varchar(100) NOT NULL,
    event_type        varchar(60)  NOT NULL,
    provider_payment_id varchar(64),
    payload           jsonb        NOT NULL,
    received_at       timestamptz  NOT NULL DEFAULT now(),
    processed_at      timestamptz,
    processing_error  varchar(1000),
    CONSTRAINT payment_events_uq UNIQUE (provider, provider_event_id)
);
CREATE INDEX payment_events_unprocessed_idx ON payment_events (received_at) WHERE processed_at IS NULL;

CREATE TABLE refunds (
    id                 uuid PRIMARY KEY,
    order_id           uuid           NOT NULL REFERENCES orders (id),
    payment_id         uuid REFERENCES payments (id),
    refund_number      varchar(20)    NOT NULL,
    type               varchar(20)    NOT NULL,
    amount             numeric(12, 2) NOT NULL,
    currency           varchar(3)     NOT NULL DEFAULT 'INR',
    reason             varchar(500)   NOT NULL,
    status             varchar(20)    NOT NULL,
    provider_refund_id varchar(64),
    manual_reference   varchar(100),
    requested_by       uuid,
    completed_by       uuid,
    completed_at       timestamptz,
    version            bigint         NOT NULL DEFAULT 0,
    created_at         timestamptz    NOT NULL DEFAULT now(),
    updated_at         timestamptz    NOT NULL DEFAULT now(),
    CONSTRAINT refunds_number_uq UNIQUE (refund_number),
    CONSTRAINT refunds_type_chk CHECK (type IN ('CANCELLATION', 'DUPLICATE_PAYMENT', 'LATE_PAYMENT', 'RETURN', 'GOODWILL')),
    CONSTRAINT refunds_status_chk CHECK (status IN ('REQUESTED', 'APPROVED', 'PROCESSING', 'COMPLETED', 'FAILED', 'REJECTED')),
    CONSTRAINT refunds_amount_chk CHECK (amount > 0)
);
CREATE UNIQUE INDEX refunds_provider_uq ON refunds (provider_refund_id) WHERE provider_refund_id IS NOT NULL;
CREATE INDEX refunds_order_idx ON refunds (order_id);
CREATE INDEX refunds_status_idx ON refunds (status, created_at);

-- ---------------------------------------------------------------- notification outbox (ADR-15)
CREATE TABLE notification_outbox (
    id              uuid PRIMARY KEY,
    channel         varchar(10)   NOT NULL,
    template        varchar(60)   NOT NULL,
    recipient       varchar(254)  NOT NULL,
    payload         jsonb         NOT NULL,
    status          varchar(10)   NOT NULL DEFAULT 'PENDING',
    attempts        integer       NOT NULL DEFAULT 0,
    next_attempt_at timestamptz   NOT NULL DEFAULT now(),
    last_error      varchar(1000),
    sent_at         timestamptz,
    dedupe_key      varchar(120)  NOT NULL,
    created_at      timestamptz   NOT NULL DEFAULT now(),
    updated_at      timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT notification_outbox_dedupe_uq UNIQUE (dedupe_key),
    CONSTRAINT notification_outbox_channel_chk CHECK (channel IN ('EMAIL', 'SMS', 'WHATSAPP')),
    CONSTRAINT notification_outbox_status_chk CHECK (status IN ('HELD', 'PENDING', 'SENT', 'FAILED', 'DEAD'))
);
CREATE INDEX notification_outbox_due_idx ON notification_outbox (next_attempt_at) WHERE status IN ('PENDING', 'FAILED');

-- ---------------------------------------------------------------- settings (placeholders, owner to confirm)
INSERT INTO store_settings (key, value) VALUES
    ('order.reservation_ttl_minutes', '15'),
    ('store.name', '"Desi Pantry"')
ON CONFLICT (key) DO NOTHING;

-- ---------------------------------------------------------------- running numbers
-- Order and refund numbers come from sequences: no lock is held during checkout. A rolled-back checkout
-- leaves a gap, which is fine for these numbers (GST invoices, which must be gap-free, use number_sequences).
CREATE SEQUENCE order_number_seq START 1001;
CREATE SEQUENCE refund_number_seq START 1;
