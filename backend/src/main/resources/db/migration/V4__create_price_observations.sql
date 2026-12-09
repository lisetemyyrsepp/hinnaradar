-- Historical pricing, availability and product context.

CREATE TABLE price_observations (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    retailer_id BIGINT NOT NULL,
    retailer_product_id BIGINT NOT NULL,
    collection_run_id BIGINT NOT NULL,
    last_verified_collection_run_id BIGINT NOT NULL,

    product_id_at_observation BIGINT,
    quantity_at_observation NUMERIC(12,4),
    quantity_unit_at_observation VARCHAR(20),
    pack_count_at_observation INTEGER,

    price_basis VARCHAR(20) NOT NULL,
    selling_price NUMERIC(12,4),
    regular_price NUMERIC(12,4),
    loyalty_price NUMERIC(12,4),
    currency CHAR(3) NOT NULL DEFAULT 'EUR',
    unit_price NUMERIC(12,4),
    unit_price_unit VARCHAR(20),
    deposit_amount NUMERIC(12,4),

    availability_status VARCHAR(30) NOT NULL DEFAULT 'UNKNOWN',
    promotion_description TEXT,
    promotion_start_at TIMESTAMPTZ,
    promotion_end_at TIMESTAMPTZ,

    observed_at TIMESTAMPTZ NOT NULL,
    last_verified_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_price_observations_retailer
        FOREIGN KEY (retailer_id)
        REFERENCES retailers (id) ON DELETE RESTRICT,

    CONSTRAINT fk_price_observations_retailer_product
        FOREIGN KEY (retailer_id, retailer_product_id)
        REFERENCES retailer_products (retailer_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_price_observations_collection_run
        FOREIGN KEY (retailer_id, collection_run_id)
        REFERENCES collection_runs (retailer_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_price_observations_verification_run
        FOREIGN KEY (retailer_id, last_verified_collection_run_id)
        REFERENCES collection_runs (retailer_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_price_observations_historical_product
        FOREIGN KEY (product_id_at_observation)
        REFERENCES products (id) ON DELETE RESTRICT,

    CONSTRAINT uq_price_observations_product_run
        UNIQUE (retailer_product_id, collection_run_id),

    CONSTRAINT chk_price_observations_historical_quantity
        CHECK (
            quantity_at_observation > 0
            AND quantity_at_observation <> 'NaN'::NUMERIC
        ),

    CONSTRAINT chk_price_observations_historical_unit
        CHECK (quantity_unit_at_observation IN ('KG', 'L', 'PCS')),

    CONSTRAINT chk_price_observations_historical_quantity_pair
        CHECK (
            (quantity_at_observation IS NULL
                AND quantity_unit_at_observation IS NULL)
            OR
            (quantity_at_observation IS NOT NULL
                AND quantity_unit_at_observation IS NOT NULL)
        ),

    CONSTRAINT chk_price_observations_historical_pack_count
        CHECK (pack_count_at_observation > 0),

    CONSTRAINT chk_price_observations_price_basis
        CHECK (price_basis IN (
            'PACKAGE', 'KG', 'L', 'PCS', 'UNKNOWN'
        )),

    CONSTRAINT chk_price_observations_selling_price
        CHECK (
            selling_price >= 0
            AND selling_price <> 'NaN'::NUMERIC
        ),

    CONSTRAINT chk_price_observations_regular_price
        CHECK (
            regular_price >= 0
            AND regular_price <> 'NaN'::NUMERIC
        ),

    CONSTRAINT chk_price_observations_loyalty_price
        CHECK (
            loyalty_price >= 0
            AND loyalty_price <> 'NaN'::NUMERIC
        ),

    CONSTRAINT chk_price_observations_unit_price
        CHECK (
            unit_price >= 0
            AND unit_price <> 'NaN'::NUMERIC
        ),

    CONSTRAINT chk_price_observations_deposit
        CHECK (
            deposit_amount >= 0
            AND deposit_amount <> 'NaN'::NUMERIC
        ),

    CONSTRAINT chk_price_observations_currency
        CHECK (currency = 'EUR'),

    CONSTRAINT chk_price_observations_unit_price_unit
        CHECK (unit_price_unit IN ('KG', 'L', 'PCS')),

    CONSTRAINT chk_price_observations_unit_price_pair
        CHECK (
            (unit_price IS NULL AND unit_price_unit IS NULL)
            OR
            (unit_price IS NOT NULL AND unit_price_unit IS NOT NULL)
        ),

    CONSTRAINT chk_price_observations_availability
        CHECK (availability_status IN (
            'IN_STOCK', 'OUT_OF_STOCK', 'UNAVAILABLE', 'UNKNOWN'
        )),

    CONSTRAINT chk_price_observations_promotion_period
        CHECK (promotion_end_at > promotion_start_at),

    CONSTRAINT chk_price_observations_verification_time
        CHECK (last_verified_at >= observed_at)
);
