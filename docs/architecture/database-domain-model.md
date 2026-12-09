
# HinnaRadar — Database Domain Model

## 1. Purpose

This document defines the initial database domain model for HinnaRadar,
an automated grocery price comparison platform.

The database is designed to support:

- Automated retailer data collection.
- Retailer-independent product identification.
- Cross-retailer price comparison.
- Product normalisation and matching.
- Regular, promotional and loyalty pricing.
- Unit price comparison.
- Historical price tracking.
- Price freshness and availability monitoring.
- Collection execution monitoring and traceability.
- Future functional and architectural extensions.

The domain model uses PostgreSQL as the relational database,
Flyway for schema migrations and Spring Data JPA with Hibernate
for application-level persistence.

## 2. Scope

### 2.1. Initial domain entities

The initial domain model consists of eight entities:

| Entity | Database table | Responsibility |
| --- | --- | --- |
| Retailer | retailers | Retailer identity and collection configuration |
| Brand | brands | Normalised product brands |
| Category | categories | Hierarchical product classification |
| Product | products | Retailer-independent product identity |
| ProductIdentifier | product_identifiers | Standardised product identifiers |
| RetailerProduct | retailer_products | Retailer-specific product listings |
| PriceObservation | price_observations | Historical prices, promotions and availability |
| CollectionRun | collection_runs | Automated collection execution and monitoring |

### 2.2. Out of scope

The initial domain model does not include dedicated entities for:

- User accounts and authentication.
- Shopping lists and shopping baskets.
- Basket optimisation.
- Personalised recommendations.
- Notification subscriptions.
- Physical store locations.
- Loyalty programme management.
- Complex multi-product promotions.

These capabilities may be introduced through future schema migrations.

## 3. Entity Relationship Diagram

The following diagram represents the initial logical database model.

```mermaid
erDiagram
    retailers ||--o{ retailer_products : contains
    retailers ||--o{ collection_runs : executes
    retailers ||--o{ price_observations : identifies_source
    brands o|--o{ products : identifies
    categories o|--o{ products : classifies
    categories o|--o{ categories : contains
    products ||--o{ product_identifiers : has
    products o|--o{ retailer_products : matches
    products o|--o{ price_observations : identifies_historical_product
    retailer_products ||--o{ price_observations : records
    collection_runs ||--o{ price_observations : discovers
    collection_runs ||--o{ price_observations : verifies

    retailers {
        BIGINT id PK
        VARCHAR(150) name
        VARCHAR(50) code UK
        TEXT website_url
        BOOLEAN active
        BOOLEAN collection_enabled
        INTEGER collection_interval_minutes
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }

    brands {
        BIGINT id PK
        VARCHAR(200) name
        VARCHAR(200) normalized_name UK
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }

    categories {
        BIGINT id PK
        BIGINT parent_id FK
        VARCHAR(150) name
        VARCHAR(200) slug UK
        TEXT description
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }

    products {
        BIGINT id PK
        BIGINT brand_id FK
        BIGINT category_id FK
        VARCHAR(300) name
        VARCHAR(300) normalized_name
        TEXT description
        NUMERIC quantity "Precision 12, scale 4"
        VARCHAR(20) quantity_unit
        INTEGER pack_count
        BOOLEAN variable_weight
        TEXT image_url
        BOOLEAN active
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }

    product_identifiers {
        BIGINT id PK
        BIGINT product_id FK
        VARCHAR(30) identifier_type
        VARCHAR(100) identifier_value
        TIMESTAMPTZ created_at
    }

    retailer_products {
        BIGINT id PK
        BIGINT retailer_id FK
        BIGINT product_id FK
        VARCHAR(255) external_product_id
        TEXT original_name
        TEXT original_description
        VARCHAR(255) original_brand
        TEXT original_category
        VARCHAR(100) original_quantity
        VARCHAR(100) original_barcode
        TEXT product_url
        TEXT image_url
        VARCHAR(30) matching_status
        VARCHAR(30) matching_method
        NUMERIC matching_confidence "Precision 5, scale 4"
        BOOLEAN active
        TIMESTAMPTZ first_seen_at
        TIMESTAMPTZ last_seen_at
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }

    price_observations {
        BIGINT id PK
        BIGINT retailer_id FK
        BIGINT retailer_product_id FK
        BIGINT collection_run_id FK
        BIGINT last_verified_collection_run_id FK
        BIGINT product_id_at_observation FK
        NUMERIC quantity_at_observation "Precision 12, scale 4"
        VARCHAR(20) quantity_unit_at_observation
        INTEGER pack_count_at_observation
        VARCHAR(20) price_basis
        NUMERIC selling_price "Precision 12, scale 4"
        NUMERIC regular_price "Precision 12, scale 4"
        NUMERIC loyalty_price "Precision 12, scale 4"
        CHAR(3) currency
        NUMERIC unit_price "Precision 12, scale 4"
        VARCHAR(20) unit_price_unit
        NUMERIC deposit_amount "Precision 12, scale 4"
        VARCHAR(30) availability_status
        TEXT promotion_description
        TIMESTAMPTZ promotion_start_at
        TIMESTAMPTZ promotion_end_at
        TIMESTAMPTZ observed_at
        TIMESTAMPTZ last_verified_at
        TIMESTAMPTZ created_at
    }

    collection_runs {
        BIGINT id PK
        BIGINT retailer_id FK
        VARCHAR(30) status
        VARCHAR(30) trigger_type
        TIMESTAMPTZ started_at
        TIMESTAMPTZ finished_at
        TIMESTAMPTZ last_heartbeat_at
        TIMESTAMPTZ lease_expires_at
        INTEGER products_discovered
        INTEGER products_created
        INTEGER products_updated
        INTEGER observations_created
        INTEGER error_count
        TEXT error_message
    }
```

### 3.1. Cardinality notation

| Notation | Meaning |
| --- | --- |
| `\|\|` | Exactly one |
| `o\|` | Zero or one |
| `o{` | Zero or many |
| `\|{` | One or many |

### 3.2. Diagram conventions

- PK represents a primary key.
- FK represents a foreign key or a component of a composite foreign key.
- UK represents a single-column unique key.
- Composite uniqueness constraints are documented separately.
- Optional relationships permit nullable foreign keys.
- All entities use database-generated BIGINT primary keys.
- The diagram represents the intended logical model, not an implemented schema.

### 3.3. Core architectural separation

The domain model separates three fundamental concepts:

- Product represents a normalised, retailer-independent product.
- RetailerProduct represents a retailer-specific product listing.
- PriceObservation represents pricing and availability information
  observed at a particular point in time.

A retailer product may exist without an associated normalised product.

This allows automated data collection to continue independently
of product matching and normalisation.

Price observations preserve historical changes and record the
most recent successful verification of the observed price state.

Collection runs provide traceability for both initial observations
and subsequent price verifications.

Composite foreign keys will ensure that retailer products,
price observations and their associated collection runs
belong to the same retailer.


## 4. Database Design Conventions

### 4.1. Naming conventions

| Element | Convention |
| --- | --- |
| Database tables | Plural snake_case |
| Database columns | snake_case |
| Java entities | Singular PascalCase |
| Java attributes | camelCase |
| Primary key columns | `id` |
| Foreign key columns | Referenced entity followed by `_id` |
| Unique constraints | `uq_<table>_<columns>` |
| Check constraints | `chk_<table>_<purpose>` |
| Foreign key constraints | `fk_<table>_<reference>` |
| Non-unique indexes | `idx_<table>_<purpose>` |

### 4.2. Data type conventions

| Data category | PostgreSQL type | Java type |
| --- | --- | --- |
| Primary keys | BIGINT | Long |
| Foreign keys | BIGINT | Long or entity association |
| Monetary values | NUMERIC(12,4) | BigDecimal |
| Product quantities | NUMERIC(12,4) | BigDecimal |
| Matching confidence | NUMERIC(5,4) | BigDecimal |
| Timestamps | TIMESTAMPTZ | Instant |
| Boolean values | BOOLEAN | Boolean or boolean |
| Integer counters | INTEGER | Integer or int |
| Variable-length text | VARCHAR or TEXT | String |
| Enumerated values | VARCHAR | Java enum |

All primary keys use database-generated identity values:

```sql
id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY
```

Monetary values must not use floating-point data types.

Timestamps represent absolute points in time and are handled
consistently in UTC at the application level.

The database and application use UTF-8 character encoding.

Flyway is responsible for database schema creation and evolution.
Hibernate validates the database schema rather than modifying it.

## 5. Entity Definitions

The following definitions specify the intended attributes,
nullability and initial default values.

Generated identifiers and application-managed timestamps do not
require manually supplied values during normal operation.

### 5.1. Retailer

Table: `retailers`

Represents a supported grocery retailer and its automated
collection configuration.

| Column | Required | Default |
| --- | --- | --- |
| id | Yes | Generated |
| name | Yes | None |
| code | Yes | None |
| website_url | Yes | None |
| active | Yes | true |
| collection_enabled | Yes | false |
| collection_interval_minutes | Yes | 60 |
| created_at | Yes | Current timestamp |
| updated_at | Yes | Current timestamp |

Collection is disabled by default until the retailer integration
has been configured and validated.

The active flag controls whether the retailer is considered active
within HinnaRadar.

The collection_enabled flag controls whether automated collection
is permitted for the retailer.

### 5.2. Brand

Table: `brands`

Represents a normalised product brand.

| Column | Required | Default |
| --- | --- | --- |
| id | Yes | Generated |
| name | Yes | None |
| normalized_name | Yes | None |
| created_at | Yes | Current timestamp |
| updated_at | Yes | Current timestamp |

The normalised name supports consistent brand identification.

Products without a known brand remain valid.

### 5.3. Category

Table: `categories`

Represents a hierarchical product classification.

| Column | Required | Default |
| --- | --- | --- |
| id | Yes | Generated |
| parent_id | No | NULL |
| name | Yes | None |
| slug | Yes | None |
| description | No | NULL |
| created_at | Yes | Current timestamp |
| updated_at | Yes | Current timestamp |

A category without a parent represents a root category.

A category may contain multiple child categories.

Category slugs must be globally unique.

Circular category relationships are prohibited.

### 5.4. Product

Table: `products`

Represents a normalised, retailer-independent product identity.

| Column | Required | Default |
| --- | --- | --- |
| id | Yes | Generated |
| brand_id | No | NULL |
| category_id | No | NULL |
| name | Yes | None |
| normalized_name | Yes | None |
| description | No | NULL |
| quantity | No | NULL |
| quantity_unit | No | NULL |
| pack_count | Yes | 1 |
| variable_weight | Yes | false |
| image_url | No | NULL |
| active | Yes | true |
| created_at | Yes | Current timestamp |
| updated_at | Yes | Current timestamp |

Supported normalised quantity units:

- KG: kilograms.
- L: litres.
- PCS: pieces.

Quantity represents the total package quantity.

Pack count represents the number of individual packages
contained within the product.

Variable-weight products may exist without a fixed quantity.

Product names are not globally unique.

### 5.5. ProductIdentifier

Table: `product_identifiers`

Stores standardised product identifiers.

| Column | Required | Default |
| --- | --- | --- |
| id | Yes | Generated |
| product_id | Yes | None |
| identifier_type | Yes | None |
| identifier_value | Yes | None |
| created_at | Yes | Current timestamp |

The initial supported identifier type is GTIN.

GTIN-8, GTIN-12, GTIN-13 and GTIN-14 identifiers are normalised
to a canonical 14-digit ASCII numeric string before storage by
left-padding valid shorter GTINs with zeros. Validate the original
length and check digit before padding; reject invalid or non-global
identifiers. The database enforces 14 digits for GTIN values.

Identifiers are stored as text to preserve significant leading zeros.

Checksum validation is performed at the application level.

Retailer-specific identifiers and variable-weight barcodes must
not automatically be treated as globally unique identifiers.

### 5.6. RetailerProduct

Table: `retailer_products`

Represents a retailer-specific product listing.

| Column | Required | Default |
| --- | --- | --- |
| id | Yes | Generated |
| retailer_id | Yes | None |
| product_id | No | NULL |
| external_product_id | Yes | None |
| original_name | Yes | None |
| original_description | No | NULL |
| original_brand | No | NULL |
| original_category | No | NULL |
| original_quantity | No | NULL |
| original_barcode | No | NULL |
| product_url | No | NULL |
| image_url | No | NULL |
| matching_status | Yes | UNMATCHED |
| matching_method | No | NULL |
| matching_confidence | No | NULL |
| active | Yes | true |
| first_seen_at | Yes | None |
| last_seen_at | Yes | None |
| created_at | Yes | Current timestamp |
| updated_at | Yes | Current timestamp |

Supported matching statuses:

| Status | Description |
| --- | --- |
| UNMATCHED | No reliable product association exists |
| MATCHED | A reliable product association exists |
| AMBIGUOUS | Multiple potential product matches exist |
| REJECTED | A proposed product match was rejected |

A retailer product may exist without a normalised product
association.

The original retailer information is preserved to support
traceability, normalisation and future matching improvements.

The external product identifier must be stable within the
retailer integration.

### 5.7. PriceObservation

Table: `price_observations`

Represents a historical price and availability state.

| Column | Required | Default |
| --- | --- | --- |
| id | Yes | Generated |
| retailer_id | Yes | None |
| retailer_product_id | Yes | None |
| collection_run_id | Yes | None |
| last_verified_collection_run_id | Yes | None |
| product_id_at_observation | No | NULL |
| quantity_at_observation | No | NULL |
| quantity_unit_at_observation | No | NULL |
| pack_count_at_observation | No | NULL |
| price_basis | Yes | None |
| selling_price | No | NULL |
| regular_price | No | NULL |
| loyalty_price | No | NULL |
| currency | Yes | EUR |
| unit_price | No | NULL |
| unit_price_unit | No | NULL |
| deposit_amount | No | NULL |
| availability_status | Yes | UNKNOWN |
| promotion_description | No | NULL |
| promotion_start_at | No | NULL |
| promotion_end_at | No | NULL |
| observed_at | Yes | None |
| last_verified_at | Yes | None |
| created_at | Yes | Current timestamp |


Supported pricing bases:

| Value | Description |
| --- | --- |
| PACKAGE | Price for an entire product package |
| KG | Price per kilogram |
| L | Price per litre |
| PCS | Price per individual piece |
| UNKNOWN | Pricing basis could not be reliably determined |

The pricing basis must be explicitly determined during
retailer data collection.

Selling prices, regular prices and loyalty prices within
the same observation must use a consistent pricing basis.

If a retailer provides prices using different pricing bases,
the integration must reliably normalise them before storage
or omit the incompatible price fields.

Products with an unknown pricing basis must not participate
in confirmed price comparisons until the basis is established.

A variable-weight product must not automatically be treated
as a fixed-price package.


Pricing semantics:

- selling_price represents the publicly available selling price.
- regular_price represents the known regular or reference price.
- loyalty_price represents a price requiring loyalty eligibility.
- unit_price represents the publicly available price per unit,
  excluding refundable deposits; unit_price_unit uses KG, L or PCS.
- deposit_amount represents the refundable deposit for the same
  pricing basis as selling_price, when reliably known.
- NULL represents missing or unknown pricing information.

Conditional prices must not be presented as universally available.
Public, regular and loyalty prices exclude refundable deposits.
A known deposit of zero means no deposit; NULL means unknown.
Only normalise deposit-inclusive source prices when the deposit
can be reliably separated. Otherwise omit the affected comparable
price. A payable total may be calculated only when the deposit
and applicable selling price are both known and share a basis.
Loyalty prices are stored only for reliably understood loyalty-only
eligibility; unsupported conditions must not populate public or
loyalty price fields as if those prices were generally applicable.
Promotion descriptions may preserve unsupported offer information.

Supported availability statuses:

| Status | Description |
| --- | --- |
| IN_STOCK | Product is reported as available |
| OUT_OF_STOCK | Product is temporarily unavailable |
| UNAVAILABLE | Product is explicitly reported as unavailable |
| UNKNOWN | Availability could not be determined |

The observed_at timestamp represents when the price state
was first observed.

The last_verified_at timestamp represents when the same
price state was most recently successfully verified.

On creation, both timestamps refer to the initial observation,
and both collection run references identify the originating run.

#### Historical product context

Each price observation preserves the product identity
and quantity information known at the time of observation.

The historical product context consists of:

- product_id_at_observation
- quantity_at_observation
- quantity_unit_at_observation
- pack_count_at_observation

The product_id_at_observation attribute references
the normalised product associated with the retailer
listing at observation time.

This association is independent of the current
product association stored in RetailerProduct.

An unmatched retailer listing may produce a price
observation without a normalised product reference.

Validated quantity information may be preserved
even when a normalised product match is unavailable.

Unknown historical context attributes must remain NULL
rather than being populated with assumed values.

Quantity and measurement unit information must be
interpreted consistently with the normalised Product
quantity conventions.

Historical snapshot attributes must not be overwritten
when current product information or retailer product
matching associations change.

Subsequent verification of an existing observation
must not modify its historical product context.

A confirmed change in product identity or quantity
context must be treated as a change in the observed
state, even when monetary prices remain unchanged.

Historical unit prices must not be recalculated
using subsequently modified product quantities.

### 5.8. CollectionRun

Table: `collection_runs`

Represents an execution of an automated or manually triggered
retailer collection job.

| Column | Required | Default |
| --- | --- | --- |
| id | Yes | Generated |
| retailer_id | Yes | None |
| status | Yes | RUNNING |
| trigger_type | Yes | None |
| started_at | Yes | None |
| finished_at | No | NULL |
| last_heartbeat_at | Yes | None |
| lease_expires_at | Yes | None |
| products_discovered | Yes | 0 |
| products_created | Yes | 0 |
| products_updated | Yes | 0 |
| observations_created | Yes | 0 |
| error_count | Yes | 0 |
| error_message | No | NULL |

Supported collection statuses:

- RUNNING
- SUCCESS
- PARTIAL_SUCCESS
- FAILED
- CANCELLED

Supported trigger types:

- SCHEDULED
- MANUAL
- RETRY

Normal production collection is automatically scheduled.

Manual execution is intended for development, maintenance
and troubleshooting.

## 6. Entity Relationships

### 6.1. Relationship cardinalities

| Parent entity | Child entity | Parent per child | Children per parent |
| --- | --- | --- | --- |
| Retailer | RetailerProduct | 1 | 0..* |
| Retailer | CollectionRun | 1 | 0..* |
| Retailer | PriceObservation | 1 | 0..* |
| Brand | Product | 0..1 | 0..* |
| Category | Product | 0..1 | 0..* |
| Category | Category | 0..1 | 0..* |
| Product | ProductIdentifier | 1 | 0..* |
| Product | RetailerProduct | 0..1 | 0..* |
| Product | PriceObservation (historical) | 0..1 | 0..* |
| RetailerProduct | PriceObservation | 1 | 0..* |
| CollectionRun | PriceObservation (origin) | 1 | 0..* |
| CollectionRun | PriceObservation (verification) | 1 | 0..* |

### 6.2. Foreign key deletion rules

| Referencing column | Referenced table | On delete |
| --- | --- | --- |
| retailer_products.retailer_id | retailers | RESTRICT |
| collection_runs.retailer_id | retailers | RESTRICT |
| price_observations.retailer_id | retailers | RESTRICT |
| products.brand_id | brands | SET NULL |
| products.category_id | categories | SET NULL |
| categories.parent_id | categories | RESTRICT |
| product_identifiers.product_id | products | RESTRICT |
| retailer_products.product_id | products | RESTRICT |
| price_observations.product_id_at_observation | products | RESTRICT |
| price_observations.retailer_product_id | retailer_products | RESTRICT |
| price_observations.collection_run_id | collection_runs | RESTRICT |
| price_observations.last_verified_collection_run_id | collection_runs | RESTRICT |

The price observation relationships to retailer products and
collection runs are enforced through composite foreign keys
that include retailer_id.

Historical pricing information must be protected against
accidental cascading deletion.

Retailers, products and retailer listings should normally be
deactivated instead of physically deleted.

### Historical Product to PriceObservation relationship

Cardinality: optional many-to-one from PriceObservation
to Product.

A Product may be referenced by zero or many historical
price observations.

A PriceObservation may reference zero or one Product
through product_id_at_observation.

This relationship preserves the normalised product
identity known at observation time.

The historical product reference is independent of
the current product_id association in RetailerProduct.

A subsequent change to retailer product matching must
not modify existing historical product references.

An unmatched retailer product may have price
observations without an associated historical Product.

Products referenced by historical price observations
must not be physically deleted while those references
exist.

Material changes to product identity must be represented
by distinct normalised product records rather than
overwriting identity-defining historical information.

The historical product reference does not require the
referenced Product to remain active.

## 7. Database Integrity Constraints

### 7.1. Primary key constraints

Every table has a database-generated BIGINT primary key.

Primary keys are unique and non-nullable.

Primary key values must not be modified after creation.

### 7.2. Unique constraints

| Table | Unique column combination |
| --- | --- |
| retailers | code |
| brands | normalized_name |
| categories | slug |
| product_identifiers | identifier_type, identifier_value |
| retailer_products | retailer_id, external_product_id |
| retailer_products | retailer_id, id |
| collection_runs | retailer_id, id |
| price_observations | retailer_product_id, collection_run_id |

The composite unique constraints on retailer_products and
collection_runs support cross-retailer integrity enforcement.

A retailer may not contain duplicate external product identifiers.

Different retailers may use identical external product identifiers.

Each collection run may create at most one consolidated
price observation per retailer product.

Product names are deliberately excluded from uniqueness constraints.

### 7.3. Retailer constraints

- Retailer codes must not be empty.
- Retailer names must not be empty.
- Collection intervals must be positive integers.
- Automated collection requires an active retailer and enabled
  collection configuration.

### 7.4. Brand and category constraints

- Brand names must not be empty.
- Normalised brand names must not be empty.
- Category names and slugs must not be empty.
- A category must not reference itself as its parent.
- Circular category hierarchies are prohibited.

Direct self-reference is prevented by a database check constraint.

Indirect category cycles require additional validation.

### 7.5. Product constraints

- Product names must not be empty.
- Normalised product names must not be empty.
- Quantity must be positive when provided.
- Quantity units must belong to the supported unit set.
- Quantity and quantity_unit must both be present or both be absent.
- Pack count must be greater than or equal to one.

### 7.6. Product identifier constraints

- Identifier types must belong to the supported identifier set.
- Identifier values must not be empty.
- Identifier values must be normalised before storage.
- GTIN identifiers must pass checksum validation.
- Globally unique identifiers must not reference multiple products.

Identifier checksum and semantic validation are performed
at the application level.

### 7.7. Retailer product constraints

- External product identifiers must not be empty.
- Original product names must not be empty.
- Matching status must belong to the supported status set.
- Matching confidence must be between zero and one when provided.
- MATCHED listings must reference a normalised product.
- UNMATCHED, AMBIGUOUS and REJECTED listings must not
  reference a normalised product.
- last_seen_at must not precede first_seen_at.

Uncertain product matches must not be forced into the
normalised product catalogue.

### 7.8. Price observation constraints

- Selling prices must be non-negative when provided.
- Regular prices must be non-negative when provided.
- Loyalty prices must be non-negative when provided.
- Unit prices must be non-negative when provided.
- Deposit amounts must be non-negative when provided.
- Currency must be EUR within the initial MVP.
- Availability status must belong to the supported status set.
- Unit price units must belong to the supported unit set.
- Unit price and unit price unit must both be present or both be absent.
- Promotion end must be later than promotion start when both are known.
- last_verified_at must not precede observed_at.
- Price basis must belong to the supported pricing basis set.
- Price basis must not be NULL.
- Prices within the same observation must use a consistent
  pricing basis.
- Observations with an UNKNOWN pricing basis must be excluded
  from confirmed price comparisons.

Missing prices must be represented by NULL rather than zero.

Explicit zero prices require application-level verification.

Unusual price changes require validation but must not be
automatically rejected solely because of their magnitude.

### 7.9. Collection run constraints

- Collection status must belong to the supported status set.
- Trigger type must belong to the supported trigger set.
- All collection counters must be non-negative.
- A running collection must not have a completion timestamp.
- A terminal collection status requires a completion timestamp.
- finished_at must not precede started_at.
- Only one running collection is permitted per retailer.

Concurrent collection execution is prevented through a
partial unique index on retailer_id for RUNNING records.

Interrupted collection runs require timeout and recovery handling.

- last_heartbeat_at must not precede started_at.
- lease_expires_at must be later than last_heartbeat_at.
- For terminal runs, finished_at must not precede last_heartbeat_at.
- Heartbeat and lease timestamps are retained for terminal runs.
- An expired lease does not itself change the run status.

### 7.10. Cross-retailer integrity

A price observation must reference a retailer product and
collection runs belonging to the same retailer.

This requirement is enforced through the following composite
foreign key relationships:

| Referencing columns | Referenced columns |
| --- | --- |
| retailer_id, retailer_product_id | retailer_products(retailer_id, id) |
| retailer_id, collection_run_id | collection_runs(retailer_id, id) |
| retailer_id, last_verified_collection_run_id | collection_runs(retailer_id, id) |

The retailer_id attribute in price_observations is intentionally
redundant to support database-level integrity enforcement.

Cross-retailer price observation associations are prohibited.

### 7.11. Application-level validation

The following rules require application-level validation
or additional transactional enforcement:

- Product matching accuracy.
- GTIN checksum validation.
- Indirect category cycle prevention.
- Suspicious or inconsistent retailer pricing.
- Explicit zero-price verification.
- Retailer URL and identifier validation.
- Promotion eligibility interpretation.
- Collection timeout and recovery handling.
- Chronological consistency between observations and collection runs.
- Prevention of outdated observations overwriting newer price states.

Database constraints and application validation complement
each other to protect the integrity of automatically collected data.

### 7.12. Timestamp maintenance

The created_at timestamp records when a database record was created.

The updated_at timestamp records the most recent record modification.

The initial timestamp defaults apply only when records are inserted.

Subsequent updates must explicitly maintain updated_at through
the application persistence layer.

All collection and verification timestamps must represent actual
collection events rather than arbitrary database insertion times.

### 7.13. Historical product context integrity

The price_observations table must enforce the
referential and structural integrity of historical
product context attributes.

The product_id_at_observation attribute must reference
products.id through a nullable foreign key.

The foreign key must use ON DELETE RESTRICT.

Historical product references must not be removed
through cascading deletion or automatic nullification.

The referenced Product is not required to remain active.

The following quantity constraints must apply:

- quantity_at_observation must be greater than zero
  when provided.
- pack_count_at_observation must be greater than zero
  when provided.
- quantity_unit_at_observation must use a supported
  normalised measurement unit when provided.
- quantity_at_observation and quantity_unit_at_observation
  must either both be provided or both be NULL.

The historical measurement unit conventions must
remain consistent with those defined for Product.

Unknown quantity information must not be represented
by zero or an assumed package quantity.

Historical quantity information may exist independently
of product_id_at_observation.

A historical product reference must not be required
to equal the current product_id of RetailerProduct.

Historical product context attributes must remain
unchanged after observation creation during normal
application operation.

Subsequent verification may update the permitted
verification metadata but must not overwrite
historical product context.

The application persistence layer must enforce
historical context immutability.

Database foreign keys and check constraints complement
application-level validation but do not independently
enforce historical attribute immutability.

Confirmed changes to historical product context
must result in a new price observation rather than
modification of an existing observation.

## 8. Database Indexing Strategy

### 8.1. Indexing principles

Database indexes are introduced to support efficient product
searches, retailer comparisons, historical price retrieval
and automated collection monitoring.

Primary keys and unique constraints automatically create
supporting indexes in PostgreSQL.

Additional indexes must not unnecessarily duplicate existing
primary key or unique constraint indexes.

Index selection should be driven by expected query patterns
and verified through realistic performance measurements.

### 8.2. Initial indexes

| Table | Indexed columns | Purpose |
| --- | --- | --- |
| categories | parent_id | Hierarchical category navigation |
| products | brand_id | Brand filtering |
| products | category_id | Category filtering |
| products | normalized_name | Exact normalised name lookup |
| product_identifiers | product_id | Product identifier retrieval |
| retailer_products | product_id | Cross-retailer price comparison |
| retailer_products | matching_status | Product matching work queues |
| price_observations | retailer_product_id, observed_at DESC, id DESC | Latest price and historical price retrieval |
| price_observations | collection_run_id | Observation provenance |
| price_observations | last_verified_collection_run_id | Verification provenance |
| collection_runs | retailer_id, started_at DESC | Retailer collection history |

Foreign key indexes should be evaluated against expected
query patterns and referential integrity operations.

The final physical index definitions will be established
during database schema implementation.

### 8.3. Latest price retrieval

The latest price observation for a retailer product is
determined using observed_at in descending order.

The observation identifier provides deterministic ordering
when multiple observations have identical timestamps.

An example supporting index is:

```sql
CREATE INDEX idx_price_observations_latest
ON price_observations (
    retailer_product_id,
    observed_at DESC,
    id DESC
);
```

The latest observation represents the most recently observed
price state, not necessarily a currently valid or fresh offer.

Price freshness, availability and promotion validity must
also be evaluated before presenting the observation to users.

An older available price must not replace a newer observation
that explicitly reports the product as unavailable.

### 8.4. Collection concurrency

Only one running collection is permitted per retailer.

A partial unique index supports this requirement:

```sql
CREATE UNIQUE INDEX uq_collection_runs_active
ON collection_runs (retailer_id)
WHERE status = 'RUNNING';
```

Collection execution must also include timeout and recovery
mechanisms to prevent interrupted jobs from permanently
blocking subsequent collection attempts.

The run ID acts as the execution ownership token. Create the run
with an initial heartbeat and lease expiry using database time.
Renew the lease only while the run is RUNNING and its lease has
not expired. Recovery locks the expired run row, rechecks expiry
using database time and marks it FAILED with a completion timestamp
and diagnostic reason before a replacement run can be acquired.

Every collection write transaction must first lock its run row
and verify RUNNING status and an unexpired lease. Keep transactions
short and perform network requests outside them. Recovery and
completion use the same locking protocol. A superseded worker
must stop and cannot renew, persist results or finalize its run.
The partial unique index remains the final acquisition safeguard.
Heartbeat frequency and lease duration are implementation settings;
heartbeat frequency must be shorter than the lease duration.

### 8.5. Product search

The initial search implementation will use PostgreSQL.

Potential search capabilities include:

- Normalised product name searches.
- Partial product name matching.
- Brand and category filtering.
- Case-insensitive searches.
- Typographical error tolerance.
- Product name similarity matching.

The PostgreSQL pg_trgm extension may be introduced during
the search and comparison API implementation phase.

Appropriate trigram indexes will be evaluated for substring
searches and similarity-based queries.

A separate search engine is not required for the initial MVP.

### 8.6. Performance validation

Database query performance should be evaluated using:

- Representative retailer catalogue sizes.
- Realistic historical price observation volumes.
- Common product search patterns.
- Cross-retailer comparison queries.
- Collection and product matching workloads.
- PostgreSQL EXPLAIN and EXPLAIN ANALYZE.

Additional indexes should be introduced only when justified
by query performance and operational requirements.

### Historical product context indexing

A composite B-tree index must support historical
price observation retrieval by normalised product
identity and observation timestamp.

The proposed index is:

    CREATE INDEX idx_price_observations_product_history
        ON price_observations
        (product_id_at_observation, observed_at DESC)
        WHERE product_id_at_observation IS NOT NULL;

This partial index supports:

- Historical price retrieval by normalised product.
- Chronological product price analysis.
- Historical cross-retailer price comparison.
- Historical unit price analysis.
- Retrieval of recent observations for a product.

Observations without a historical product reference
remain accessible through retailer product indexes.

The index excludes observations without an associated
historical normalised product.

Historical product queries must use
product_id_at_observation rather than relying solely
on the current RetailerProduct product association.

Additional indexes must be introduced only when
supported by measured query performance requirements.

## 9. Automated Retailer Data Collection

### 9.1. Collection objectives

HinnaRadar is designed to operate as an automated grocery
price comparison platform.

Routine product discovery, price updates, discount detection
and availability updates must not require manual data entry.

The platform aims to provide near-real-time pricing
information through automated retailer integrations.

Instantaneous price updates are not guaranteed.

Actual data freshness depends on retailer data availability,
permitted access methods, collection frequency, collection
duration and successful data processing.

### 9.2. Retailer integration strategy

Each retailer will have an independently implemented
integration responsible for retrieving its product catalogue
and pricing information.

Potential integration methods include:

- Official retailer APIs.
- Authorised product data feeds.
- Retailer-supported data export mechanisms.
- Permitted automated website data collection.

Official and authorised data access methods are preferred.

Retailer access permissions, technical restrictions,
applicable terms and request limits must be evaluated
before enabling production collection.

The initial domain model does not assume that any specific
retailer provides an accessible public API.

### 9.3. Collection scheduling

Each retailer has independently configurable collection
settings.

Collection is permitted only when:

- The retailer is active.
- Collection is explicitly enabled.
- A supported retailer integration is available.
- The configured collection interval has elapsed.
- No conflicting collection run is active.

The initial default collection interval is 60 minutes.

The interval may be adjusted independently for each retailer
according to data access restrictions, catalogue size,
collection performance and freshness requirements.

Collection is disabled by default until the corresponding
integration has been validated.

### 9.4. Collection execution workflow

The intended collection workflow is:

1. The scheduler identifies a retailer eligible for collection.
2. Expired runs are recovered and a new RUNNING run is acquired
   atomically subject to the concurrency and lease rules in 8.4.
3. The retailer integration retrieves available product data.
4. Retrieved information is validated and normalised.
5. Existing retailer listings are identified.
6. New retailer listings are created where necessary.
7. Existing retailer listing information is updated.
8. Valid pricing and availability information is processed.
9. Changed price states are recorded as new observations.
10. Unchanged price states are marked as successfully verified.
11. Collection statistics and errors are recorded.
12. The collection run receives its final execution status.

Product matching may execute independently of collection.

Unmatched or ambiguous retailer products must not prevent
valid pricing information from being collected and stored.

### 9.5. Idempotent product collection

Repeated collection of the same retailer listing must not
create duplicate retailer product records.

Retailer listings are identified by the combination of:

- retailer_id
- external_product_id

Existing records are updated when the same listing is
encountered during subsequent collection runs.

Database uniqueness constraints and transactional persistence
operations support idempotent collection behaviour.

Repeated processing of the same collection run must not
create duplicate price observations.

Consolidate duplicate source listings into one validated state per
listing per run. Conflicting duplicates must be resolved reliably
or recorded as data quality errors. Within a short transaction,
validate run ownership, upsert the listing by its unique key, lock
the listing row and compare the latest observation. A replay of
an already-created observation for the same run is a no-op;
a replay of an already-verified state must not advance timestamps
or increment counters again. Use the original retrieval timestamp,
not the replay time. Reject conflicting replays and stale results.
Update counters only for committed, non-duplicate operations.

Retries after terminal failure acquire a new run ID. This design
provides idempotent listing and observation effects, not a durable
ledger of every processed item or exactly-once execution. If a
run requires durable per-item accounting, introduce a processing
ledger in a subsequent migration.

### 9.6. Automated product discovery

When a retailer introduces a new product, HinnaRadar should
automatically discover and store the retailer listing during
a successful collection.

The original retailer information must be preserved.

The product matching process may subsequently associate
the listing with an existing normalised product or establish
a new normalised product identity when sufficiently reliable.

Uncertain matches remain unresolved until sufficient
information becomes available.

Routine product discovery must not depend on manual
catalogue maintenance.

### 9.7. Automated discount detection

Retailer integrations should retrieve regular prices,
public selling prices, loyalty prices and promotional
information where available.

When a retailer changes a discount, the next successful
collection should detect the changed price state.

A new price observation is created when relevant pricing,
promotion or availability information changes.

Previous observations remain available for historical analysis.

Promotional eligibility must be preserved and interpreted
before presenting discounts to consumers.

Loyalty prices and other conditional offers must not be
presented as universally available prices.

Unsupported promotional conditions must not be interpreted
as unconditional discounts.

Retailer integrations must determine the pricing basis of
collected prices.

Fixed-package prices, weight-based prices, volume-based
prices and individual-piece prices must be distinguished.

If the pricing basis cannot be reliably determined,
the observation must use UNKNOWN and must not be
presented as a confirmed comparable price.

Pricing basis determination must operate automatically
during routine retailer data collection.

### 9.8. Collection failure handling

Retailer collection may fail due to:

- Temporary network failures.
- Retailer service unavailability.
- Request rate restrictions.
- Unexpected response formats.
- Retailer integration changes.
- Invalid or incomplete product information.
- Database persistence failures.

Collection failures must be recorded with appropriate
execution status and diagnostic information.

Temporary failures should support automatic retries with
bounded retry attempts and backoff delays.

Retry behaviour must respect retailer access restrictions
and must not generate excessive requests.

A failed collection must not:

- Delete previously collected products.
- Overwrite valid prices with invalid values.
- Mark all products as unavailable.
- Update price verification timestamps without valid data.
- Permanently block future collection runs.

Previously collected information remains stored but may
become stale.

### 9.9. Partial collection success

A collection run may successfully retrieve some products
while failing to retrieve others.

Valid collected information may be persisted independently
of unrelated invalid records.

A partially successful collection must receive an appropriate
PARTIAL_SUCCESS status.

Only successfully retrieved and validated price states
may receive updated verification timestamps.

A missing product in an incomplete collection must not
automatically be interpreted as unavailable or discontinued.

Product disappearance and deactivation policies require
reliable catalogue completeness information.

### 9.10. Collection monitoring

Collection monitoring should provide visibility into:

- Last successful collection per retailer.
- Collection execution duration.
- Collection execution status.
- Discovered product counts.
- Created and updated product counts.
- Created price observation counts.
- Collection errors and repeated failures.
- Stale retailer pricing information.

Operational alerts should identify persistent collection
failures and unexpected changes in collected data volumes.

Routine operation should be automated, while exceptional
integration failures may require developer investigation.

Diagnostic information must not expose credentials,
authentication tokens or other sensitive configuration.

### 9.11. Production execution environment

Automated collection requires an available execution
environment capable of running scheduled background jobs.

Production deployment should allow HinnaRadar to continue
collecting retailer information independently of a
developer's personal computer.

The exact hosting environment, scheduling implementation
and operational monitoring infrastructure will be established
during subsequent development phases.

### Automated product identity and quantity change detection

Retailer integrations must not assume that a previously
discovered external product identifier always represents
an unchanged commercial product.

Each collection execution must evaluate available
product information for material identity changes.

Material changes may include:

- Product barcode changes.
- Confirmed package quantity changes.
- Measurement unit changes affecting product identity.
- Package count changes.
- Product variant changes.
- Other identity-defining attribute changes.

Equivalent measurement representations must be
normalised before change detection.

For example, 1000 ml and 1 L represent equivalent
quantities and must not independently trigger
a product identity change.

When a material product identity change is confirmed,
the application must reassess the existing normalised
product association.

A distinct normalised Product must be identified or
created when sufficient validated information exists.

When a reliable product match cannot be established,
the retailer listing may remain unmatched until
subsequent automated matching succeeds.

Previously recorded price observations must retain
their original historical product references and
quantity snapshots.

A confirmed change in historical product context
must trigger a new price observation even when
monetary prices remain unchanged.

Missing or ambiguous source information must not
automatically be interpreted as a confirmed product
identity or quantity change.

Routine identity change detection and matching
reassessment must operate automatically without
requiring manual approval.

Uncertain product associations must be excluded
from confirmed product comparisons.

## 10. Historical Pricing and Data Freshness

### 10.1. Change-based price history

HinnaRadar uses change-based historical price storage.

A new price observation is created when the collected
price state differs from the latest stored price state.

The tracked price state includes:

- Pricing basis.
- Public selling price.
- Regular or reference price.
- Loyalty price.
- Currency.
- Unit price and unit price unit.
- Refundable deposit amount.
- Availability status.
- Promotion description and known validity period.

Comparison must use consistently normalised values.

Missing or incomplete source fields must be interpreted
carefully and must not automatically replace valid
information with unknown values.

When the collected price state is unchanged, the existing
latest observation is verified instead of creating an
identical historical record.

#### 10.1.1. Incomplete price state verification

Retailer integrations must distinguish between confirmed absence
of a pricing attribute and missing or unavailable source information.

A missing source field must not automatically be interpreted
as evidence that a previously observed price or promotion
is no longer applicable.

Verification of an existing price observation requires sufficient
validated information to establish that the tracked price state
remains unchanged.

When the collected information is incomplete or ambiguous:

- Previously recorded historical price information must be preserved.
- Unverified attributes must not be treated as newly confirmed.
- The complete price state verification timestamp must not be refreshed.
- The collection outcome must reflect relevant data quality issues.
- Previously collected information remains subject to freshness rules.

When a complete and valid price state confirms a change,
a new price observation must be created.

A confirmed absence of an optional pricing attribute may
be represented by NULL in a new observation.

The distinction between confirmed absence and missing source
information must be established by the retailer integration
before persistence.

Partial verification of individual pricing attributes is outside
the initial domain model and may be introduced in the future
if justified by functional requirements.

### 10.2. Observation and verification timestamps

The observed_at timestamp records when a particular price
state was first observed.

The last_verified_at timestamp records when the same price
state was most recently successfully verified.

The collection_run_id identifies the originating collection.

The last_verified_collection_run_id identifies the most
recent successful verification.

The original observation timestamp and originating collection
reference must remain unchanged during subsequent verification.

Only the latest applicable observation may be verified
during normal collection processing.

Verification timestamps must not move backwards.

### 10.3. Illustrative price history

| Collection time | Selling price | Database operation |
| --- | --- | --- |
| 08:00 | EUR 1.19 | Create observation |
| 08:30 | EUR 1.19 | Verify existing observation |
| 09:00 | EUR 1.19 | Verify existing observation |
| 09:30 | EUR 0.89 | Create observation |
| 10:00 | EUR 0.89 | Verify existing observation |
| 10:30 | EUR 0.89 | Verify existing observation |

This example produces two historical observations from
six successful collection cycles.

The original price observation remains available for
historical analysis.

The latest price observation reflects both the detected
price change and its most recent successful verification.

The example collection interval is illustrative and does
not represent a fixed production schedule.

### 10.4. Price freshness

Price freshness is determined using the most recent
successful verification of the relevant price state.

Freshness evaluation should consider:

- The configured retailer collection interval.
- The time elapsed since successful verification.
- Collection failures and interruptions.
- Retailer-specific data availability.
- Known promotion validity periods.

A failed collection does not refresh existing pricing data.

Stale prices must not be presented as confirmed current
prices without an appropriate freshness indication.

Freshness thresholds will be configurable and established
during collection and comparison API implementation.

### 10.5. Promotion validity

Promotion start and end timestamps are stored when
provided by the retailer.

A promotion with a known future start must not be
presented as an active offer before that start.

A promotion with a known end must not be presented as
a confirmed active offer after its expiry.

An expired promotional price must not automatically be
replaced with an assumed regular price unless the
replacement price has been reliably established.

If the current selling price cannot be confirmed after
promotion expiry, it must be treated as unverified.

Date-only promotion information must be interpreted
according to retailer semantics and the relevant
local time zone.

### 10.6. Availability and missing data

Availability information must distinguish confirmed
availability from unknown availability.

Missing information does not automatically imply that
a product is out of stock.

Collection failures must not invalidate previously
collected availability information without evidence.

Unavailable products and stale prices must be handled
appropriately by the comparison API.

### 10.7. Historical data integrity

Historical price states must not be overwritten when
retailers change their prices.

The following operations must be performed consistently
within transactional persistence boundaries:

- Identify the latest applicable price observation.
- Compare the collected price state.
- Create a new observation when necessary.
- Update verification information when appropriate.
- Maintain retailer listing collection timestamps.

Out-of-order collection results must not overwrite
newer price states or move verification timestamps backwards.

Historical price observations represent detected changes,
not necessarily the exact time at which a retailer
changed its price.

### 10.8. Unit price consistency

Unit prices support meaningful comparisons between
different product package sizes.

Where sufficient information is available, unit prices
may be calculated using normalised product quantities.

Supported comparison units include:

- EUR per kilogram.
- EUR per litre.
- EUR per piece.

Unit prices must correspond to the applicable public
selling price and comparable product quantity.

Refundable deposits and conditional pricing must be
handled consistently and must not distort comparisons.

Variable-weight products require appropriate interpretation
of the retailer's pricing basis.

The application must not invent unit prices when the
required quantity or pricing information is unavailable.


Unit price calculation must account for the pricing basis.

For PACKAGE pricing, the selling price may be divided
by the total normalised package quantity.

For KG, L or PCS pricing, the selling price already
represents a price per corresponding measurement unit.

An existing per-unit selling price must not be divided
by the product quantity a second time.

Prices with incompatible measurement dimensions must
not be directly compared.

The pricing basis must be known before calculating
or presenting a confirmed comparable unit price.

For PACKAGE pricing, use quantity_at_observation and its unit;
quantity is already the total package quantity, so do not multiply
by pack_count again. For KG, L or PCS pricing, use selling_price
and the corresponding unit directly. Store unit_price and its unit
as a pair, or both NULL when a reliable result is unavailable.
Use BigDecimal arithmetic and round calculated unit prices to four
decimal places using HALF_UP as the initial implementation policy.
Retailer-supplied unit prices may be used only when their public
price, deposit treatment and measurement basis are validated;
when calculation is possible, prefer the consistent calculated value.

### 10.9. Historical product context change detection

Change-based historical price storage must consider
both monetary pricing information and historical
product context.

The historical product context attributes included
in observation state comparison are:

- product_id_at_observation
- quantity_at_observation
- quantity_unit_at_observation
- pack_count_at_observation

Historical context comparisons must use normalised
values and null-safe comparison semantics.

A new price observation must be created when a
validated change occurs in any historical product
context attribute, even when all monetary pricing
attributes remain unchanged.

Newly established reliable product matches or
newly validated quantity information may also
constitute a change in the observed state.

Missing or ambiguous source information must not
be treated as a confirmed historical context change.

An existing observation may only be verified as
unchanged when sufficient validated information
establishes that the tracked state remains unchanged.

Historical product context must not be modified
during subsequent observation verification.

Historical unit prices must remain associated
with the quantity and pricing information available
at observation time.

Historical product analysis must use the historical
product reference and quantity snapshots rather
than assuming that the current retailer product
association applies to all previous observations.

The initial domain model preserves information
necessary to support future shrinkflation analysis.

Reliable identification of successive commercial
product versions may require additional matching
logic and supporting evidence.

The initial domain model does not guarantee
automatic identification of every shrinkflation event.

## 11. Database Scalability Strategy

### 11.1. Initial architecture

The initial implementation uses a single PostgreSQL
database with:

- Relational integrity constraints.
- Targeted database indexes.
- Change-based historical price storage.
- Transactional persistence operations.
- Automated collection monitoring.

The architecture should remain simple until measured
operational requirements justify additional complexity.

### 11.2. Historical data growth

Frequent retailer collection can generate substantial
historical data volumes.

For example, six retailers with 15,000 listings each,
collected every 30 minutes, could generate up to
4,320,000 observations per day if every collection
stored every listing regardless of changes.

This example is hypothetical.

Change-based storage reduces unnecessary duplication
by creating new observations only when relevant
price state information changes.

Actual database growth will depend on catalogue sizes,
collection frequencies and observed price change rates.
For the illustrative 4,320,000 daily listing checks, a hypothetical
1% change rate yields 43,200 new observations per day (excluding
initial catalogue ingestion). Unchanged-state verification still
creates database update and WAL activity. Monitor table and index
size, dead tuples, autovacuum, WAL and query latency.

Time partitioning is deferred: PostgreSQL partitioned unique and
primary key constraints must include the partition key. Existing
observation identity and per-run uniqueness would therefore need
explicit redesign before partitioning by observed_at. Do not weaken
those guarantees merely to introduce partitioning.

### 11.3. Future performance improvements

Potential future improvements include:

- Additional query-specific indexes.
- PostgreSQL trigram search indexes.
- Query and transaction optimisation.
- Application-level caching.
- Historical price table partitioning.
- Data retention and archival policies.
- Read replicas.
- Dedicated search infrastructure.

These improvements should be introduced only when
supported by measured performance, storage or
operational requirements.

Historical data retention policies must preserve the
information required by supported product features.

### 11.4. Architectural extensibility

The initial relational model is intended to support
additional retailers without retailer-specific tables.

Future schema changes will be managed through
version-controlled Flyway migrations.

Existing historical information and referential integrity
must be considered when extending the database model.


## 12. Architectural Decision Records

The following architectural decisions establish the initial
technical direction of HinnaRadar.

These decisions describe the approved architecture rather
than the current implementation status.

Future architectural changes must be documented together
with their rationale, consequences and migration requirements.

### 12.1. ADR-001: PostgreSQL relational database

Status: Accepted

Decision:

Use PostgreSQL as the primary database for HinnaRadar.

Rationale:

- Strong relational integrity.
- Transactional consistency.
- Support for precise monetary data types.
- Mature indexing and query optimisation capabilities.
- Support for historical pricing data.
- Compatibility with Spring Data JPA and Flyway.

Consequences:

The application must maintain a consistent relational schema
and manage database operations transactionally.

### 12.2. ADR-002: Flyway-managed database migrations

Status: Accepted

Decision:

Manage database schema creation and evolution through
version-controlled Flyway migrations.

Hibernate validates the database schema rather than
automatically modifying it.

Rationale:

- Reproducible database environments.
- Explicit schema evolution.
- Reliable deployment processes.
- Traceable database changes.

Consequences:

Database schema changes require reviewed migration scripts.
Previously applied versioned migrations must not be modified.

### 12.3. ADR-003: Eight initial domain entities

Status: Accepted

Decision:

Use the following initial domain entities:

- Retailer
- Brand
- Category
- Product
- ProductIdentifier
- RetailerProduct
- PriceObservation
- CollectionRun

Rationale:

Separate product identity, retailer-specific information,
historical pricing and collection execution responsibilities.

Consequences:

The model requires relational associations but avoids
unnecessary duplication and retailer-specific database tables.

### 12.4. ADR-004: Retailer-independent product identities

Status: Accepted

Decision:

Separate normalised products from retailer-specific listings.

Rationale:

Different retailers may use different names, identifiers
and descriptions for the same physical product.

A shared product identity enables reliable cross-retailer
price comparisons.

Consequences:

Product normalisation and matching become explicit
application responsibilities.

### 12.5. ADR-005: Optional product matching

Status: Accepted

Decision:

Allow retailer products to exist without an associated
normalised product.

Rationale:

Automated collection must continue even when product
matching is uncertain or incomplete.

Consequences:

Unmatched listings may retain valid pricing information
without participating in confirmed cross-retailer matches.

Matching may be performed independently of collection.

### 12.6. ADR-006: Preservation of original retailer information

Status: Accepted

Decision:

Preserve relevant original retailer product information
alongside normalised product information.

Rationale:

- Traceability.
- Improved product matching.
- Troubleshooting.
- Future normalisation improvements.
- Reduced loss of source information.

Consequences:

Some information is intentionally duplicated between
retailer listings and normalised products.

Original retailer information must not be treated as
automatically equivalent to verified normalised information.

### 12.7. ADR-007: Standardised product identifiers

Status: Accepted

Decision:

Support canonical GTIN identifiers through a separate
product identifier entity.

Rationale:

Standardised identifiers provide a reliable foundation
for identifying equivalent products across retailers.

Consequences:

Identifiers require normalisation and checksum validation.

Missing identifiers must not prevent product collection.

Retailer-specific and variable-weight identifiers must not
automatically be treated as globally unique identifiers.

### 12.8. ADR-008: Change-based historical price storage

Status: Accepted

Decision:

Create an initial price observation, then create a new observation
only when relevant pricing, promotion, availability or validated
historical product context changes.

Rationale:

Repeatedly storing identical price states would create
unnecessary historical records and increase storage costs.

Consequences:

Unchanged price states require verification updates.

Price state comparison must be deterministic and consistent.

Historical observations represent detected changes rather
than the exact time at which retailer prices changed.

### 12.9. ADR-009: Separate observation and verification timestamps

Status: Accepted

Decision:

Maintain separate timestamps and collection references
for initial observation and subsequent verification.

Rationale:

An unchanged price may remain valid for an extended period.

The original observation time alone cannot establish
whether that price has recently been verified.

Consequences:

Verification information must be maintained independently
of the original historical observation.

Failed collections must not refresh verification timestamps.

### 12.10. ADR-010: Automated retailer-specific scheduling

Status: Accepted

Decision:

Use independently configurable automated collection
schedules for supported retailers.

Rationale:

Retailers may differ in catalogue size, data availability,
request restrictions and update frequency.

Routine price updates must not depend on manual intervention.

Consequences:

Collection intervals must be configurable.

Production collection requires validated retailer
integrations and appropriate access permissions.

Near-real-time pricing is an objective rather than a
guarantee of instantaneous updates.

### 12.11. ADR-011: Composite foreign key integrity

Status: Accepted

Decision:

Use composite foreign keys to ensure price observations
reference retailer products and collection runs belonging
to the same retailer.

Rationale:

Independent foreign keys would not sufficiently prevent
cross-retailer associations.

Consequences:

The retailer identifier is intentionally stored in
price observations.

Supporting composite unique constraints are required.

### 12.12. ADR-012: Precise decimal monetary data types

Status: Accepted

Decision:

Use PostgreSQL NUMERIC and Java BigDecimal for monetary
values and normalised product quantities.

Rationale:

Binary floating-point representations may introduce
rounding inaccuracies in monetary calculations.

Consequences:

Monetary calculations require consistent precision,
scale and rounding policies.

Floating-point types must not be used for monetary values.

### 12.13. ADR-013: Normalised measurement units

Status: Accepted

Decision:

Use kilograms, litres and pieces as the initial
normalised measurement units.

Rationale:

Retailers may express equivalent quantities using
different measurement units and package formats.

Normalised quantities enable meaningful unit price
comparisons.

Consequences:

Source quantities require reliable conversion and validation.

Incompatible measurement dimensions must not be compared.

### 12.14. ADR-014: Protection of historical pricing data

Status: Accepted

Decision:

Restrict deletion of records referenced by historical
price observations.

Prefer deactivation over physical deletion for retailers,
products and retailer listings.

Rationale:

Historical pricing information must remain available
when products disappear or retailer integrations change.

Consequences:

Deletion and archival operations require explicit
referential integrity considerations.

Historical observations must not be accidentally removed
through cascading deletion.

### 12.15. ADR-015: PostgreSQL-native product search

Status: Accepted

Decision:

Use PostgreSQL as the initial product search infrastructure.

Evaluate PostgreSQL trigram search capabilities when
implementing product search.

Rationale:

A separate search engine would introduce additional
infrastructure and operational complexity before its
necessity has been established.

Consequences:

Search performance must be measured using realistic
catalogue sizes and query patterns.

Dedicated search infrastructure may be introduced later
if PostgreSQL no longer satisfies measured requirements.

### 12.16. ADR-016: Automated collection failure recovery

Status: Accepted

Decision:

Support bounded retries, collection timeout handling,
partial collection success and operational monitoring. Use renewable
leases and run-row locking to prevent expired workers from writing
after recovery, as specified in 8.4.

Rationale:

External retailer integrations may experience temporary
failures, incomplete responses or unexpected changes.

Routine temporary failures should not require manual
intervention.

Consequences:

Collection execution must maintain reliable status
information and diagnostic records.

Persistent failures may require developer investigation.

Retry behaviour must respect retailer access restrictions.

### 12.17. ADR-017: Independent production execution

Status: Accepted

Decision:

Deploy automated collection into an execution environment
that operates independently of a developer's personal
computer.

Rationale:

HinnaRadar must continue collecting retailer prices when
a developer is offline or their computer is switched off.

Consequences:

Production deployment requires an available execution
environment, persistent database storage and operational
monitoring.

The exact hosting infrastructure will be selected during
the deployment phase.

### 12.18. ADR-018: Incremental architectural scalability

Status: Accepted

Decision:

Begin with a single PostgreSQL database and introduce
additional infrastructure only when justified by measured
requirements.

Rationale:

Premature architectural complexity increases development,
maintenance and operational costs.

Consequences:

Performance and storage growth must be monitored.

Partitioning, caching, read replicas and dedicated search
infrastructure remain potential future improvements.

### 12.19. ADR-019: Explicit pricing basis

Status: Accepted

Decision:

Store an explicit pricing basis for every price observation.

Supported pricing bases are:

- PACKAGE
- KG
- L
- PCS
- UNKNOWN

Rationale:

Retailer selling prices may represent complete packages,
individual pieces, weight-based prices or volume-based prices.

A numerical price alone does not provide sufficient
information for reliable price comparison.

Consequences:

Retailer integrations must determine pricing basis
automatically where sufficient information is available.

Observations with an unknown pricing basis must not
participate in confirmed price comparisons.

Pricing basis changes must be included in historical
price state comparison.

Existing per-unit prices must not be divided by product
quantity a second time.

### 12.20. ADR-020: Historical product context preservation

Status: Accepted

Decision:

Each PriceObservation must preserve the normalised
product identity and quantity information known
at the time of observation.

The historical product context consists of:

- product_id_at_observation
- quantity_at_observation
- quantity_unit_at_observation
- pack_count_at_observation

Historical product references and quantity snapshots
must remain unchanged after observation creation
during normal application operation.

The historical product association must remain
independent of the current product association
stored in RetailerProduct.

Unknown historical context attributes must remain
NULL rather than being populated with assumed values.

Confirmed changes in historical product context
must trigger new price observations even when
monetary prices remain unchanged.

Rationale:

Retailer product listings and normalised product
associations may change over time.

Retailers may reuse external product identifiers,
modify package quantities or replace commercial
product variants.

Product matching may also improve as additional
validated information becomes available.

Relying exclusively on current retailer product
associations would allow subsequent changes to
alter the interpretation of historical pricing data.

Historical context preservation protects the
accuracy and traceability of previously collected
price information.

Alternatives considered:

- Resolve all historical observations through
  the current RetailerProduct association.
- Maintain a separate versioned product entity.
- Maintain a complete retailer product revision
  history.
- Preserve essential historical product context
  directly within PriceObservation.

The first alternative does not adequately protect
historical product interpretation.

Complete product versioning and retailer listing
revision histories introduce additional complexity
that is not currently required by the initial
functional scope.

Preserving essential historical context directly
within PriceObservation provides an appropriate
balance between historical integrity and
implementation complexity.

Consequences:

Price observations require additional nullable
historical context attributes.

Historical product references require foreign key
protection against physical deletion.

Historical product context must participate in
change-based observation state comparison.

Retailer integrations and product matching services
must reassess confirmed material identity changes
automatically.

Historical price analysis must use observation-time
product references and quantity snapshots.

Historical unit prices must not be recalculated
using subsequently modified product quantities.

The application persistence layer must protect
historical context attributes against unintended
modification.

The database must support efficient historical
observation retrieval by normalised product identity.

This decision introduces limited additional
storage and validation requirements.

The preserved information supports future
historical price analysis and shrinkflation
detection.

Complete product version histories and automatic
identification of successive commercial product
versions remain outside the initial domain model.

## 13. Requirements Traceability

### 13.1. Purpose

Requirements traceability establishes the relationship
between HinnaRadar's domain requirements and the
architectural solutions defined in this document.

Architectural coverage does not imply that a requirement
has already been implemented or tested.

Implementation verification will be performed during
subsequent development phases.

### 13.2. Domain requirement coverage

| Requirement | Architectural solution | Reference |
| --- | --- | --- |
| Support multiple retailers | Retailer entity and independent integrations | 5.1, 9.2 |
| Retailer-independent product identities | Product entity | 5.4, ADR-004 |
| Retailer-specific product information | RetailerProduct entity | 5.6 |
| Preserve original retailer product names | Original listing attributes | 5.6, ADR-006 |
| Support external identifiers and product URLs | RetailerProduct attributes | 5.6 |
| Support standardised product identifiers | ProductIdentifier entity | 5.5, ADR-007 |
| Support product quantities and measurement units | Normalised product attributes | 5.4, ADR-013 |
| Store precise monetary values | NUMERIC and BigDecimal | 4.2, ADR-012 |
| Support unit price comparisons | Unit price attributes and calculation rules | 5.7, 10.8 |
| Record collection timestamps | Collection and observation timestamps | 5.7, 5.8 |
| Preserve historical price information | Change-based price observations | 10.1, ADR-008 |
| Support unmatched retailer listings | Optional product association | 5.6, ADR-005 |
| Track product availability | Availability status | 5.7, 10.6 |
| Prevent duplicate retailer listings | Composite unique constraints | 7.2, 9.5 |
| Support future architectural extensions | Relational model and Flyway migrations | 11.4 |
| Support automated retailer collection | Independent retailer scheduling | 9.3, ADR-010 |
| Detect retailer price and discount changes | Automated price state comparison | 9.7, 10.1 |
| Distinguish public and conditional prices | Separate price attributes | 5.7, 9.7 |
| Track promotion validity | Promotion timestamps and expiry rules | 10.5 |
| Determine price freshness | Verification timestamps | 10.2, 10.4 |
| Track collection execution | CollectionRun entity | 5.8, 9.10 |
| Recover from collection failures | Retry and recovery mechanisms | 9.8, ADR-016 |
| Prevent conflicting collection runs | Partial unique index | 7.9, 8.4 |
| Support unattended production operation | Independent execution environment | 9.11, ADR-017 |
| Distinguish package and per-unit prices | Explicit pricing basis | 5.7, ADR-019 |
| Preserve historical product context | Nullable immutable observation snapshots | 5.7, 7.13, 10.9, ADR-020 |
| Prevent stale worker writes | Renewable leases and transactional ownership checks | 7.9, 8.4, ADR-016 |
| Prevent duplicate observation effects | Unique constraints and idempotent processing | 7.2, 9.5, 10.7 |
| Preserve incomplete price states | Complete-state verification rules | 10.1.1 |
| Distinguish refundable deposits | Deposit-exclusive price semantics | 5.7, 10.8 |
| Support measured scalability | Change-based storage and operational measurements | 11.2, ADR-018 |

The table describes functional architectural coverage.

Original requirement identifiers and wording must be
reconciled with the approved domain requirements before
formal implementation acceptance.

### 13.3. Implementation verification

The following verification activities are required during
subsequent development phases:

- Database migration execution.
- Database constraint testing.
- Entity mapping validation.
- Repository integration testing.
- Automated collection testing.
- Product normalisation testing.
- Product matching accuracy testing.
- Price change detection testing.
- Historical price retrieval testing.
- Promotion validity testing.
- Price freshness testing.
- Collection failure and recovery testing.
- Concurrent collection prevention testing.
- Search and comparison performance testing.
- Production deployment verification.

Requirements must not be considered implemented solely
because they are represented in the architecture.

## 14. Known Limitations and Open Decisions

### 14.1. Retailer data access

The availability of suitable retailer data sources has
not yet been established.

Each potential retailer integration requires an
independent feasibility assessment.

The assessment must consider:

- Available APIs and authorised data feeds.
- Retailer access permissions and applicable terms.
- Technical accessibility.
- Catalogue completeness.
- Product identifier stability.
- Price and promotion information availability.
- Request restrictions.
- Integration maintenance requirements.

The architecture does not guarantee that every intended
retailer can be supported.

### 14.2. Price update latency

HinnaRadar is intended to provide near-real-time
pricing information.

Retailer price changes become visible after successful
collection, validation and persistence.

Actual update latency depends on:

- Retailer data publication delays.
- Collection scheduling intervals.
- Collection execution duration.
- Data processing duration.
- Temporary integration failures.

Instantaneous synchronisation with retailer systems
is not guaranteed.

The initial 60-minute collection interval is a
configurable starting point rather than a production
freshness guarantee.

### 14.3. Product matching accuracy

Retailers may provide incomplete or inconsistent
product information.

Product matching may be affected by:

- Missing standardised identifiers.
- Different product naming conventions.
- Inconsistent brand information.
- Different package descriptions.
- Product variants.
- Variable-weight products.
- Retailer-specific identifiers.

The initial architecture supports uncertain and
unmatched product listings.

Matching algorithms, confidence thresholds and
validation strategies will be established during
the product normalisation and matching phase.

Incorrect product associations must be avoided even
when this reduces comparison coverage.

### 14.4. Promotional pricing limitations

The initial domain model supports regular prices,
public selling prices, loyalty prices and basic
promotion validity information.

Complex promotional mechanisms may require
additional modelling.

Examples include:

- Buy-one-get-one offers.
- Multi-product discounts.
- Minimum purchase quantity requirements.
- Personalised loyalty discounts.
- Coupon-dependent prices.
- Basket-level discounts.
- Payment-method-specific discounts.

Unsupported promotional conditions must not be
presented as unconditional consumer prices.

### 14.5. Retailer location-specific pricing

The initial domain model does not distinguish
individual physical store locations.

Retailer prices may differ between online stores,
physical stores, delivery regions and locations.

Each retailer integration must define the catalogue
and pricing context represented by its collected data.

Location-specific price comparison may require
additional entities and relationships in the future.

### 14.6. Historical pricing limitations

Historical observations represent price states
successfully detected by HinnaRadar.

They do not necessarily represent every price change
that occurred within retailer systems.

Price changes occurring between collection cycles
may remain undetected.

The exact time of a retailer price change may be
unknown.

Change-based storage preserves detected price states
and their latest verification information rather
than every individual verification event.

### 14.7. Operational maintenance

Routine collection and price updates are intended
to operate without manual intervention.

However, exceptional circumstances may require
developer maintenance.

Examples include:

- Retailer API changes.
- Website structure changes.
- Authentication changes.
- Persistent collection failures.
- Unexpected data formats.
- Database infrastructure failures.
- Incorrect product matching behaviour.
- Changes to retailer access permissions.

Automation reduces routine operational work but
does not eliminate software maintenance.

### 14.8. Performance and scalability

The initial database architecture has not yet been
validated against production-scale data volumes.

Actual performance will depend on:

- Supported retailer count.
- Retailer catalogue sizes.
- Collection frequency.
- Historical price change frequency.
- Search query patterns.
- Concurrent user activity.
- Available infrastructure resources.

Performance optimisation must be guided by
measurements rather than hypothetical requirements.

### 14.9. Outstanding technical decisions

The following decisions remain open:

| Decision | Planned development phase |
| --- | --- |
| Initial supported retailer integrations | Data collection |
| Retailer-specific collection methods | Data collection |
| Production collection intervals | Data collection |
| Retry limits and backoff policies | Data collection |
| Collection timeout and recovery thresholds | Data collection |
| Catalogue completeness policies | Data collection |
| Price freshness thresholds | Collection and comparison API |
| Product matching algorithms | Normalisation and matching |
| Matching confidence thresholds | Normalisation and matching |
| Monetary rounding beyond initial unit-price policy | Persistence and normalisation |
| Search similarity thresholds | Search and comparison API |
| Historical data retention policies | Scalability and operations |
| Production hosting infrastructure | Deployment |
| Monitoring and alerting infrastructure | Deployment |

These decisions must be resolved when sufficient
implementation evidence becomes available.

## 15. Future Architectural Extensions

### 15.1. Potential additional capabilities

The initial architecture may be extended to support:

- User accounts and authentication.
- Personal shopping lists.
- Shopping basket optimisation.
- Price change notifications.
- Historical pricing visualisations.
- Retailer loyalty programme management.
- Physical store locations.
- Region-specific pricing.
- Personalised product preferences.
- Advanced promotional conditions.
- Product recommendations.
- Additional retailer integrations.

These capabilities are outside the initial database
domain model unless explicitly introduced through
subsequent requirements.

### 15.2. Schema evolution principles

Future architectural extensions must:

- Preserve existing historical pricing information.
- Maintain database referential integrity.
- Use version-controlled Flyway migrations.
- Avoid unnecessary breaking changes.
- Include appropriate automated tests.
- Consider migration and deployment requirements.
- Update relevant architectural documentation.

New entities and infrastructure should be introduced
when supported by functional or operational needs.

## 16. Architecture Summary

The initial HinnaRadar database domain model consists
of eight core entities:

- Retailer
- Brand
- Category
- Product
- ProductIdentifier
- RetailerProduct
- PriceObservation
- CollectionRun

The architecture separates normalised product identities
from retailer-specific product listings and historical
pricing information.

It supports automated retailer collection, product
normalisation, product matching, discount detection,
price freshness monitoring and cross-retailer comparison.

The architecture is intended to enable unattended
routine operation while preserving data integrity,
traceability and future extensibility.

This document establishes the initial database design
baseline for subsequent implementation.

Database migrations, Java persistence entities,
repositories, automated tests and retailer integrations
will be implemented in subsequent development tasks.
