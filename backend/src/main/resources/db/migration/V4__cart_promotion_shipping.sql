-- M3: carts, wishlists, coupons, delivery zones/rates.

-- ---------------------------------------------------------------- carts
CREATE TABLE carts (
    id               uuid PRIMARY KEY,
    user_id          uuid REFERENCES users (id),
    guest_token_hash varchar(64),
    expires_at       timestamptz,
    version          bigint      NOT NULL DEFAULT 0,
    created_at       timestamptz NOT NULL DEFAULT now(),
    updated_at       timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT carts_owner_chk CHECK ((user_id IS NULL) <> (guest_token_hash IS NULL))
);
CREATE UNIQUE INDEX carts_user_uq ON carts (user_id) WHERE user_id IS NOT NULL;
CREATE UNIQUE INDEX carts_guest_uq ON carts (guest_token_hash) WHERE guest_token_hash IS NOT NULL;
CREATE INDEX carts_expiry_idx ON carts (expires_at) WHERE guest_token_hash IS NOT NULL;

CREATE TABLE cart_items (
    id         uuid PRIMARY KEY,
    cart_id    uuid        NOT NULL REFERENCES carts (id) ON DELETE CASCADE,
    variant_id uuid        NOT NULL REFERENCES product_variants (id),
    qty        integer     NOT NULL,
    version    bigint      NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT cart_items_uq UNIQUE (cart_id, variant_id),
    CONSTRAINT cart_items_qty_chk CHECK (qty BETWEEN 1 AND 20)
);

-- ---------------------------------------------------------------- wishlists (product level)
CREATE TABLE wishlists (
    id         uuid PRIMARY KEY,
    user_id    uuid        NOT NULL REFERENCES users (id),
    version    bigint      NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT wishlists_user_uq UNIQUE (user_id)
);

CREATE TABLE wishlist_items (
    id          uuid PRIMARY KEY,
    wishlist_id uuid        NOT NULL REFERENCES wishlists (id) ON DELETE CASCADE,
    product_id  uuid        NOT NULL REFERENCES products (id),
    version     bigint      NOT NULL DEFAULT 0,
    created_at  timestamptz NOT NULL DEFAULT now(),
    updated_at  timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT wishlist_items_uq UNIQUE (wishlist_id, product_id)
);

-- ---------------------------------------------------------------- coupons
CREATE TABLE coupons (
    id                      uuid PRIMARY KEY,
    code                    citext        NOT NULL,
    description             varchar(200),
    type                    varchar(20)   NOT NULL,
    value                   numeric(12, 2) NOT NULL DEFAULT 0,
    max_discount            numeric(12, 2),
    min_order_value         numeric(12, 2) NOT NULL DEFAULT 0,
    starts_at               timestamptz   NOT NULL,
    ends_at                 timestamptz,
    usage_limit_total       integer,
    usage_limit_per_user    integer       NOT NULL DEFAULT 1,
    used_count              integer       NOT NULL DEFAULT 0,
    first_order_only        boolean       NOT NULL DEFAULT false,
    applicable_category_ids uuid[]        NOT NULL DEFAULT '{}',
    status                  varchar(20)   NOT NULL DEFAULT 'ACTIVE',
    version                 bigint        NOT NULL DEFAULT 0,
    created_at              timestamptz   NOT NULL DEFAULT now(),
    updated_at              timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT coupons_code_uq UNIQUE (code),
    CONSTRAINT coupons_code_chk CHECK (code ~ '^[A-Za-z0-9_-]{3,30}$'),
    CONSTRAINT coupons_type_chk CHECK (type IN ('PERCENT', 'FLAT', 'FREE_SHIPPING')),
    CONSTRAINT coupons_value_chk CHECK (value >= 0 AND (type <> 'PERCENT' OR (value > 0 AND value <= 100))),
    CONSTRAINT coupons_dates_chk CHECK (ends_at IS NULL OR ends_at > starts_at),
    CONSTRAINT coupons_limits_chk CHECK ((usage_limit_total IS NULL OR usage_limit_total > 0)
        AND usage_limit_per_user > 0 AND used_count >= 0),
    CONSTRAINT coupons_status_chk CHECK (status IN ('ACTIVE', 'DISABLED'))
);

-- order_id gets its foreign key to orders in M4
CREATE TABLE coupon_redemptions (
    id              uuid PRIMARY KEY,
    coupon_id       uuid          NOT NULL REFERENCES coupons (id),
    order_id        uuid          NOT NULL,
    user_id         uuid REFERENCES users (id),
    phone           varchar(15),
    discount_amount numeric(12, 2) NOT NULL,
    status          varchar(20)   NOT NULL DEFAULT 'RESERVED',
    version         bigint        NOT NULL DEFAULT 0,
    created_at      timestamptz   NOT NULL DEFAULT now(),
    updated_at      timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT coupon_redemptions_order_uq UNIQUE (order_id),
    CONSTRAINT coupon_redemptions_status_chk CHECK (status IN ('RESERVED', 'CONFIRMED', 'RELEASED'))
);
CREATE INDEX coupon_redemptions_user_idx ON coupon_redemptions (coupon_id, user_id);
CREATE INDEX coupon_redemptions_phone_idx ON coupon_redemptions (coupon_id, phone);

-- ---------------------------------------------------------------- delivery
CREATE TABLE serviceable_pincodes (
    pincode           varchar(6)  PRIMARY KEY,
    state_code        varchar(2)  NOT NULL,
    city              varchar(80),
    zone              varchar(20) NOT NULL,
    cod_available     boolean     NOT NULL DEFAULT true,
    delivery_days_min integer     NOT NULL DEFAULT 2,
    delivery_days_max integer     NOT NULL DEFAULT 7,
    active            boolean     NOT NULL DEFAULT true,
    created_at        timestamptz NOT NULL DEFAULT now(),
    updated_at        timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT serviceable_pincodes_chk CHECK (pincode ~ '^[1-9][0-9]{5}$'),
    CONSTRAINT serviceable_pincodes_days_chk CHECK (delivery_days_min > 0 AND delivery_days_max >= delivery_days_min),
    CONSTRAINT serviceable_pincodes_zone_chk CHECK (zone ~ '^[A-Z0-9_]{1,20}$')
);

-- Tiered fees: the row with the highest min_order_value <= order value applies.
CREATE TABLE delivery_rates (
    id              uuid PRIMARY KEY,
    zone            varchar(20)    NOT NULL,
    min_order_value numeric(12, 2) NOT NULL DEFAULT 0,
    fee             numeric(12, 2) NOT NULL,
    cod_fee         numeric(12, 2) NOT NULL DEFAULT 0,
    created_at      timestamptz    NOT NULL DEFAULT now(),
    updated_at      timestamptz    NOT NULL DEFAULT now(),
    CONSTRAINT delivery_rates_uq UNIQUE (zone, min_order_value),
    CONSTRAINT delivery_rates_chk CHECK (min_order_value >= 0 AND fee >= 0 AND cod_fee >= 0)
);

-- ---------------------------------------------------------------- settings (placeholders, owner to confirm)
INSERT INTO store_settings (key, value) VALUES
    ('seller.state_code', '"TS"'),
    ('cod.enabled', 'true'),
    ('cod.min_order_value', '199'),
    ('cod.max_order_value', '3000'),
    ('tax.shipping_gst_rate', '18')
ON CONFLICT (key) DO NOTHING;
