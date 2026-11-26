-- M2: catalog — categories, products (with food label fields), variants, images.

CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE TABLE categories (
    id              uuid PRIMARY KEY,
    parent_id       uuid REFERENCES categories (id),
    name            varchar(80)  NOT NULL,
    slug            varchar(100) NOT NULL,
    description     text,
    image_key       varchar(255),
    sort_order      integer      NOT NULL DEFAULT 0,
    status          varchar(20)  NOT NULL DEFAULT 'ACTIVE',
    seo_title       varchar(70),
    seo_description varchar(170),
    version         bigint       NOT NULL DEFAULT 0,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT categories_slug_uq UNIQUE (slug),
    CONSTRAINT categories_status_chk CHECK (status IN ('ACTIVE', 'HIDDEN')),
    CONSTRAINT categories_slug_chk CHECK (slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    CONSTRAINT categories_not_own_parent_chk CHECK (parent_id IS NULL OR parent_id <> id)
);
CREATE INDEX categories_parent_idx ON categories (parent_id);

CREATE TABLE products (
    id                   uuid PRIMARY KEY,
    category_id          uuid          NOT NULL REFERENCES categories (id),
    name                 varchar(150)  NOT NULL,
    slug                 varchar(170)  NOT NULL,
    short_description    varchar(300),
    description          text,
    status               varchar(20)   NOT NULL DEFAULT 'DRAFT',
    featured             boolean       NOT NULL DEFAULT false,
    hsn_code             varchar(8),
    gst_rate             numeric(5, 2),
    -- food label information (which fields are legally mandatory must be confirmed by the owner's adviser)
    ingredients          text,
    allergens            text[]        NOT NULL DEFAULT '{}',
    nutrition            jsonb,
    storage_instructions text,
    shelf_life_days      integer,
    veg_mark             varchar(10),
    manufacturer_name    varchar(150),
    manufacturer_address text,
    packer_name          varchar(150),
    packer_address       text,
    fssai_license_no     varchar(20),
    country_of_origin    varchar(60)   NOT NULL DEFAULT 'India',
    attributes           jsonb         NOT NULL DEFAULT '{}',
    seo_title            varchar(70),
    seo_description      varchar(170),
    avg_rating           numeric(2, 1),
    review_count         integer       NOT NULL DEFAULT 0,
    published_at         timestamptz,
    search_vector        tsvector GENERATED ALWAYS AS (
        setweight(to_tsvector('english', coalesce(name, '')), 'A') ||
        setweight(to_tsvector('english', coalesce(short_description, '')), 'B') ||
        setweight(to_tsvector('english', coalesce(ingredients, '')), 'C') ||
        setweight(to_tsvector('english', coalesce(description, '')), 'D')
    ) STORED,
    version              bigint        NOT NULL DEFAULT 0,
    created_at           timestamptz   NOT NULL DEFAULT now(),
    updated_at           timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT products_slug_uq UNIQUE (slug),
    CONSTRAINT products_slug_chk CHECK (slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    CONSTRAINT products_status_chk CHECK (status IN ('DRAFT', 'ACTIVE', 'ARCHIVED')),
    CONSTRAINT products_veg_chk CHECK (veg_mark IS NULL OR veg_mark IN ('VEG', 'NON_VEG')),
    CONSTRAINT products_gst_chk CHECK (gst_rate IS NULL OR (gst_rate >= 0 AND gst_rate <= 50)),
    CONSTRAINT products_hsn_chk CHECK (hsn_code IS NULL OR hsn_code ~ '^[0-9]{4,8}$'),
    CONSTRAINT products_shelf_chk CHECK (shelf_life_days IS NULL OR shelf_life_days > 0)
);
CREATE INDEX products_category_status_idx ON products (category_id, status);
CREATE INDEX products_search_idx ON products USING gin (search_vector);
CREATE INDEX products_name_trgm_idx ON products USING gin (name gin_trgm_ops);

CREATE TABLE product_variants (
    id                  uuid PRIMARY KEY,
    product_id          uuid          NOT NULL REFERENCES products (id),
    sku                 varchar(40)   NOT NULL,
    name                varchar(60)   NOT NULL,
    net_quantity_value  numeric(10, 3) NOT NULL,
    net_quantity_unit   varchar(5)    NOT NULL,
    mrp                 numeric(12, 2) NOT NULL,
    price               numeric(12, 2) NOT NULL,
    weight_grams        integer       NOT NULL,
    length_cm           numeric(6, 1),
    width_cm            numeric(6, 1),
    height_cm           numeric(6, 1),
    low_stock_threshold integer       NOT NULL DEFAULT 5,
    status              varchar(20)   NOT NULL DEFAULT 'ACTIVE',
    sort_order          integer       NOT NULL DEFAULT 0,
    version             bigint        NOT NULL DEFAULT 0,
    created_at          timestamptz   NOT NULL DEFAULT now(),
    updated_at          timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT product_variants_sku_uq UNIQUE (sku),
    CONSTRAINT product_variants_price_chk CHECK (price > 0 AND price <= mrp),
    CONSTRAINT product_variants_unit_chk CHECK (net_quantity_unit IN ('G', 'KG', 'ML', 'L', 'PCS')),
    CONSTRAINT product_variants_qty_chk CHECK (net_quantity_value > 0),
    CONSTRAINT product_variants_weight_chk CHECK (weight_grams > 0),
    CONSTRAINT product_variants_status_chk CHECK (status IN ('ACTIVE', 'INACTIVE')),
    CONSTRAINT product_variants_threshold_chk CHECK (low_stock_threshold >= 0)
);
CREATE INDEX product_variants_product_idx ON product_variants (product_id);

CREATE TABLE product_images (
    id          uuid PRIMARY KEY,
    product_id  uuid         NOT NULL REFERENCES products (id),
    variant_id  uuid REFERENCES product_variants (id),
    storage_key varchar(255) NOT NULL,
    thumb_key   varchar(255) NOT NULL,
    alt_text    varchar(200),
    width       integer      NOT NULL,
    height      integer      NOT NULL,
    sort_order  integer      NOT NULL DEFAULT 0,
    version     bigint       NOT NULL DEFAULT 0,
    created_at  timestamptz  NOT NULL DEFAULT now(),
    updated_at  timestamptz  NOT NULL DEFAULT now()
);
CREATE INDEX product_images_product_idx ON product_images (product_id, sort_order);
