-- Search, matching, historical retrieval and collection indexes.

CREATE INDEX idx_categories_parent
    ON categories (parent_id);

CREATE INDEX idx_products_brand
    ON products (brand_id);

CREATE INDEX idx_products_category
    ON products (category_id);

CREATE INDEX idx_products_normalized_name
    ON products (normalized_name);

CREATE INDEX idx_product_identifiers_product
    ON product_identifiers (product_id);

CREATE INDEX idx_retailer_products_product
    ON retailer_products (product_id);

CREATE INDEX idx_retailer_products_matching_status
    ON retailer_products (matching_status);

CREATE INDEX idx_price_observations_latest
    ON price_observations (
        retailer_product_id,
        observed_at DESC,
        id DESC
    );

CREATE INDEX idx_price_observations_collection_run
    ON price_observations (collection_run_id);

CREATE INDEX idx_price_observations_verification_run
    ON price_observations (last_verified_collection_run_id);

CREATE INDEX idx_price_observations_product_history
    ON price_observations (
        product_id_at_observation,
        observed_at DESC
    )
    WHERE product_id_at_observation IS NOT NULL;

CREATE INDEX idx_collection_runs_retailer_history
    ON collection_runs (retailer_id, started_at DESC);

CREATE UNIQUE INDEX uq_collection_runs_active
    ON collection_runs (retailer_id)
    WHERE status = 'RUNNING';
