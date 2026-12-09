-- Retailer-specific listings and collection execution.

CREATE TABLE retailer_products (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    retailer_id BIGINT NOT NULL,
    product_id BIGINT,
    external_product_id VARCHAR(255) NOT NULL,
    original_name TEXT NOT NULL,
    original_description TEXT,
    original_brand VARCHAR(255),
    original_category TEXT,
    original_quantity VARCHAR(100),
    original_barcode VARCHAR(100),
    product_url TEXT,
    image_url TEXT,
    matching_status VARCHAR(30) NOT NULL DEFAULT 'UNMATCHED',
    matching_method VARCHAR(30),
    matching_confidence NUMERIC(5,4),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    first_seen_at TIMESTAMPTZ NOT NULL,
    last_seen_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_retailer_products_retailer
        FOREIGN KEY (retailer_id)
        REFERENCES retailers (id) ON DELETE RESTRICT,

    CONSTRAINT fk_retailer_products_product
        FOREIGN KEY (product_id)
        REFERENCES products (id) ON DELETE RESTRICT,

    CONSTRAINT uq_retailer_products_external_id
        UNIQUE (retailer_id, external_product_id),

    CONSTRAINT uq_retailer_products_retailer_id
        UNIQUE (retailer_id, id),

    CONSTRAINT chk_retailer_products_external_id
        CHECK (btrim(external_product_id) <> ''),

    CONSTRAINT chk_retailer_products_original_name
        CHECK (btrim(original_name) <> ''),

    CONSTRAINT chk_retailer_products_matching_status
        CHECK (matching_status IN (
            'UNMATCHED', 'MATCHED', 'AMBIGUOUS', 'REJECTED'
        )),

    CONSTRAINT chk_retailer_products_matching_confidence
        CHECK (matching_confidence BETWEEN 0 AND 1),

    CONSTRAINT chk_retailer_products_matching_association
        CHECK (
            (matching_status = 'MATCHED' AND product_id IS NOT NULL)
            OR
            (matching_status <> 'MATCHED' AND product_id IS NULL)
        ),

    CONSTRAINT chk_retailer_products_seen_at
        CHECK (last_seen_at >= first_seen_at)
);

CREATE TABLE collection_runs (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    retailer_id BIGINT NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'RUNNING',
    trigger_type VARCHAR(30) NOT NULL,
    started_at TIMESTAMPTZ NOT NULL,
    finished_at TIMESTAMPTZ,
    last_heartbeat_at TIMESTAMPTZ NOT NULL,
    lease_expires_at TIMESTAMPTZ NOT NULL,
    products_discovered INTEGER NOT NULL DEFAULT 0,
    products_created INTEGER NOT NULL DEFAULT 0,
    products_updated INTEGER NOT NULL DEFAULT 0,
    observations_created INTEGER NOT NULL DEFAULT 0,
    error_count INTEGER NOT NULL DEFAULT 0,
    error_message TEXT,

    CONSTRAINT fk_collection_runs_retailer
        FOREIGN KEY (retailer_id)
        REFERENCES retailers (id) ON DELETE RESTRICT,

    CONSTRAINT uq_collection_runs_retailer_id
        UNIQUE (retailer_id, id),

    CONSTRAINT chk_collection_runs_status
        CHECK (status IN (
            'RUNNING', 'SUCCESS', 'PARTIAL_SUCCESS',
            'FAILED', 'CANCELLED'
        )),

    CONSTRAINT chk_collection_runs_trigger_type
        CHECK (trigger_type IN (
            'SCHEDULED', 'MANUAL', 'RETRY'
        )),

    CONSTRAINT chk_collection_runs_counters
        CHECK (
            products_discovered >= 0
            AND products_created >= 0
            AND products_updated >= 0
            AND observations_created >= 0
            AND error_count >= 0
        ),

    CONSTRAINT chk_collection_runs_completion
        CHECK (
            (status = 'RUNNING' AND finished_at IS NULL)
            OR
            (status <> 'RUNNING' AND finished_at IS NOT NULL)
        ),

    CONSTRAINT chk_collection_runs_finished_at
        CHECK (finished_at >= started_at),

    CONSTRAINT chk_collection_runs_heartbeat
        CHECK (last_heartbeat_at >= started_at),

    CONSTRAINT chk_collection_runs_lease
        CHECK (lease_expires_at > last_heartbeat_at),

    CONSTRAINT chk_collection_runs_finished_heartbeat
        CHECK (finished_at >= last_heartbeat_at)
);
