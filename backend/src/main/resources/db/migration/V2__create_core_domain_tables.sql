-- Create the core HinnaRadar domain tables.

CREATE TABLE retailers (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name VARCHAR(150) NOT NULL,
    code VARCHAR(50) NOT NULL,
    website_url TEXT NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    collection_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    collection_interval_minutes INTEGER NOT NULL DEFAULT 60,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uq_retailers_code
        UNIQUE (code),

    CONSTRAINT chk_retailers_name
        CHECK (btrim(name) <> ''),

    CONSTRAINT chk_retailers_code
        CHECK (btrim(code) <> ''),

    CONSTRAINT chk_retailers_collection_interval
        CHECK (collection_interval_minutes > 0)
);

CREATE TABLE brands (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    normalized_name VARCHAR(200) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uq_brands_normalized_name
        UNIQUE (normalized_name),

    CONSTRAINT chk_brands_name
        CHECK (btrim(name) <> ''),

    CONSTRAINT chk_brands_normalized_name
        CHECK (btrim(normalized_name) <> '')
);

CREATE TABLE categories (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    parent_id BIGINT,
    name VARCHAR(150) NOT NULL,
    slug VARCHAR(200) NOT NULL,
    description TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uq_categories_slug
        UNIQUE (slug),

    CONSTRAINT fk_categories_parent
        FOREIGN KEY (parent_id)
        REFERENCES categories (id)
        ON DELETE RESTRICT,

    CONSTRAINT chk_categories_name
        CHECK (btrim(name) <> ''),

    CONSTRAINT chk_categories_slug
        CHECK (btrim(slug) <> ''),

    CONSTRAINT chk_categories_parent
        CHECK (parent_id <> id)
);

CREATE TABLE products (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    brand_id BIGINT,
    category_id BIGINT,
    name VARCHAR(300) NOT NULL,
    normalized_name VARCHAR(300) NOT NULL,
    description TEXT,
    quantity NUMERIC(12,4),
    quantity_unit VARCHAR(20),
    pack_count INTEGER NOT NULL DEFAULT 1,
    variable_weight BOOLEAN NOT NULL DEFAULT FALSE,
    image_url TEXT,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_products_brand
        FOREIGN KEY (brand_id)
        REFERENCES brands (id)
        ON DELETE SET NULL,

    CONSTRAINT fk_products_category
        FOREIGN KEY (category_id)
        REFERENCES categories (id)
        ON DELETE SET NULL,

    CONSTRAINT chk_products_name
        CHECK (btrim(name) <> ''),

    CONSTRAINT chk_products_normalized_name
        CHECK (btrim(normalized_name) <> ''),

    CONSTRAINT chk_products_quantity
        CHECK (quantity > 0 AND quantity <> 'NaN'::NUMERIC),

    CONSTRAINT chk_products_quantity_unit
        CHECK (quantity_unit IN ('KG', 'L', 'PCS')),

    CONSTRAINT chk_products_quantity_pair
        CHECK (
            (quantity IS NULL AND quantity_unit IS NULL)
            OR
            (quantity IS NOT NULL AND quantity_unit IS NOT NULL)
        ),

    CONSTRAINT chk_products_pack_count
        CHECK (pack_count >= 1)
);

CREATE TABLE product_identifiers (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    product_id BIGINT NOT NULL,
    identifier_type VARCHAR(30) NOT NULL,
    identifier_value VARCHAR(100) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_product_identifiers_product
        FOREIGN KEY (product_id)
        REFERENCES products (id)
        ON DELETE RESTRICT,

    CONSTRAINT uq_product_identifiers_type_value
        UNIQUE (identifier_type, identifier_value),

    CONSTRAINT chk_product_identifiers_type
        CHECK (identifier_type IN ('GTIN')),

    CONSTRAINT chk_product_identifiers_value
        CHECK (btrim(identifier_value) <> ''),

    CONSTRAINT chk_product_identifiers_gtin_format
        CHECK (identifier_value ~ '^[0-9]{14}$')
);
