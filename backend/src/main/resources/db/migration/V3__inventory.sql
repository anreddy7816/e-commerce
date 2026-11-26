-- M2: inventory — batches with manufacture/expiry dates, append-only movement ledger, sellable-stock view.

CREATE TABLE inventory_batches (
    id              uuid PRIMARY KEY,
    variant_id      uuid           NOT NULL REFERENCES product_variants (id),
    batch_code      varchar(40)    NOT NULL,
    manufactured_on date,
    best_before     date,
    received_on     date           NOT NULL,
    cost_price      numeric(12, 2),
    qty_received    integer        NOT NULL,
    qty_on_hand     integer        NOT NULL,
    qty_reserved    integer        NOT NULL DEFAULT 0,
    status          varchar(20)    NOT NULL DEFAULT 'ACTIVE',
    version         bigint         NOT NULL DEFAULT 0,
    created_at      timestamptz    NOT NULL DEFAULT now(),
    updated_at      timestamptz    NOT NULL DEFAULT now(),
    CONSTRAINT inventory_batches_code_uq UNIQUE (variant_id, batch_code),
    CONSTRAINT inventory_batches_qty_chk CHECK (qty_on_hand >= 0 AND qty_reserved >= 0 AND qty_reserved <= qty_on_hand),
    CONSTRAINT inventory_batches_received_chk CHECK (qty_received > 0),
    CONSTRAINT inventory_batches_dates_chk CHECK (best_before IS NULL OR manufactured_on IS NULL OR best_before > manufactured_on),
    CONSTRAINT inventory_batches_status_chk CHECK (status IN ('ACTIVE', 'QUARANTINED', 'DEPLETED', 'EXPIRED'))
);
-- FEFO: earliest best-before first among active batches of a variant
CREATE INDEX inventory_batches_fefo_idx ON inventory_batches (variant_id, status, best_before NULLS LAST, received_on);

CREATE TABLE inventory_movements (
    id             uuid PRIMARY KEY,
    batch_id       uuid         NOT NULL REFERENCES inventory_batches (id),
    variant_id     uuid         NOT NULL REFERENCES product_variants (id),
    type           varchar(30)  NOT NULL,
    qty_delta      integer      NOT NULL DEFAULT 0,
    reserved_delta integer      NOT NULL DEFAULT 0,
    qty_after      integer      NOT NULL,
    reason         varchar(255),
    reference_type varchar(40),
    reference_id   varchar(64),
    actor_id       uuid,
    created_at     timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT inventory_movements_type_chk CHECK (type IN ('RECEIPT', 'RESERVE', 'RELEASE', 'COMMIT_SALE',
        'RETURN', 'ADJUSTMENT', 'DAMAGE', 'WRITE_OFF_EXPIRED', 'QUARANTINE', 'RELEASE_QUARANTINE'))
);
CREATE INDEX inventory_movements_batch_idx ON inventory_movements (batch_id, created_at);
CREATE INDEX inventory_movements_variant_idx ON inventory_movements (variant_id, created_at DESC);

-- Minimum remaining shelf life (days) a batch needs to be sold. Placeholder default, owner to confirm.
INSERT INTO store_settings (key, value) VALUES ('inventory.min_remaining_shelf_days', '30');

-- Read contract published by the inventory module: sellable units per variant.
-- Sellable = ACTIVE batches whose best-before is at least the minimum remaining shelf life away
-- (business date in Asia/Kolkata). Other modules (catalog search) read this view, never the batch table.
CREATE VIEW sellable_stock AS
SELECT b.variant_id,
       sum(b.qty_on_hand - b.qty_reserved)::integer AS qty_available
FROM inventory_batches b
WHERE b.status = 'ACTIVE'
  AND (b.best_before IS NULL
       OR b.best_before >= (now() AT TIME ZONE 'Asia/Kolkata')::date
            + coalesce((SELECT (s.value #>> '{}')::integer FROM store_settings s
                        WHERE s.key = 'inventory.min_remaining_shelf_days'), 30))
GROUP BY b.variant_id;
