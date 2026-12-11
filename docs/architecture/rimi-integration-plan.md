# Rimi retailer integration plan

## 1. Document information

- Project: HinnaRadar
- Roadmap phase: 3.5
- Source decision: Issue #25
- Status: Proposed implementation plan
- Retailer code: rimi
- Production collection: Disabled

## 2. Objective

Prepare the first retailer-specific collection implementation
using the existing HinnaRadar collection and persistence
infrastructure.

Rimi is the conditional primary candidate.

The implementation must distinguish fixture-based development
from verified live retailer integration.

## 3. Preconditions

Before live automated collection:

1. Identify an appropriate authorized data source.
2. Establish applicable collection and republication conditions.
3. Record current terms and robots.txt directives.
4. Establish the permitted request frequency and collection scope.
5. Verify the source response format.
6. Verify stable retailer product identifiers.
7. Verify catalogue discovery and termination behaviour.
8. Establish geographic and sales-channel pricing semantics.
9. Review any required source-specific dependencies.
10. Explicitly approve production activation.

Until these conditions are satisfied, development must use
synthetic or appropriately authorized fixtures.

## 4. Proposed package structure

    ee.hinnaradar.backend.collection.retailer.rimi
        RimiCollector
        RimiCatalogueParser
        RimiProductParser
        RimiProductMapper

These class names are provisional.

The final structure depends on the verified data source format.

An authorized JSON API or product feed may require a different
parser structure from an HTML catalogue.

## 5. Component responsibilities

### 5.1. RimiCollector

Responsibilities:

- Implement the RetailerCollector contract.
- Return the stable retailer code rimi.
- Coordinate catalogue discovery.
- Coordinate product extraction.
- Deduplicate source product identifiers within a run.
- Submit valid collected products to CollectedProductSink.
- Propagate unrecoverable collection failures.
- Respect interruption and execution ownership constraints.

The collector must not retain the product sink after collection
execution returns.

The collector must not directly manage database transactions
or persistence repositories.

### 5.2. RimiCatalogueParser

Proposed responsibilities:

- Parse category or catalogue responses.
- Extract candidate product identifiers.
- Extract product URLs and available listing data.
- Identify pagination information.
- Detect invalid or unexpected catalogue responses.

Parsing must be independently testable without network access.

### 5.3. RimiProductParser

Proposed responsibilities:

- Parse product-specific source data when required.
- Extract descriptive product information.
- Extract source pricing information.
- Extract package quantities and units.
- Extract availability and promotion information.
- Preserve unknown fields.

Individual product requests should be minimized when catalogue
responses already provide sufficient information.

### 5.4. RimiProductMapper

Responsibilities:

- Convert source data into CollectedProduct.
- Convert pricing information into CollectedPriceState.
- Normalize supported package quantities.
- Parse decimal prices without floating-point arithmetic.
- Preserve source price and quantity semantics.
- Distinguish incomplete data from confirmed absence.
- Reject invalid mandatory product identifiers and names.

The mapper must not perform network requests or database writes.

## 6. Existing infrastructure integration

Proposed execution flow:

    CollectionExecutionService
        -> RetailerCollectorRegistry
        -> RimiCollector
        -> CollectionHttpClient
        -> Source parser
        -> RimiProductMapper
        -> CollectedProductSink
        -> CollectionIngestionService
        -> PostgreSQL

CollectionExecutionService remains responsible for:

- Collection ownership acquisition.
- Heartbeat lifecycle.
- Collection execution.
- Error accounting.
- Terminal collection status.

CollectionHttpClient remains responsible for:

- Connection and request deadlines.
- Overall logical request deadline.
- Per-retailer rate limiting.
- Retry classification and backoff.
- Retry-After handling.
- Redirect validation.
- Response size limits.
- Interruption handling.

CollectionIngestionService remains responsible for:

- Transactional ownership fencing.
- Retailer product creation and updates.
- Preservation of canonical product associations.
- Price observation creation.
- Unchanged price verification.
- Ingestion counter updates.

## 7. Source field mapping

| Source field | Target field | Rule |
|---|---|---|
| Retailer product ID | externalProductId | Required; verify stability |
| Product name | originalName | Required |
| Product description | originalDescription | Optional |
| Brand | originalBrand | Preserve source value |
| Category | originalCategory | Preserve source hierarchy |
| Package label | originalQuantity | Preserve source text |
| Barcode | originalBarcode | Null if unknown |
| Product URL | productUrl | Verified source URL |
| Product image | imageUrl | Null if unknown |
| Package quantity | quantity | Normalize supported units |
| Package unit | quantityUnit | KG, L or PCS |
| Pack count | packCount | Preserve known count |
| Price basis | priceBasis | Do not assume package pricing |
| Selling price | sellingPrice | Decimal EUR amount |
| Regular price | regularPrice | Null if unknown |
| Loyalty price | loyaltyPrice | Separate from ordinary price |
| Unit price | unitPrice | Preserve source amount |
| Unit price unit | unitPriceUnit | Preserve source unit |
| Deposit | depositAmount | Null if unknown |
| Availability | availabilityStatus | UNKNOWN if unresolved |
| Promotion text | promotionDescription | Optional |
| Promotion start | promotionStartAt | Verified timestamp semantics |
| Promotion end | promotionEndAt | Verified timestamp semantics |

Exact Java record component names must be checked against the
existing ingestion implementation before writing production code.

## 8. Illustrative synthetic fixture

The following values are synthetic examples for mapper tests.
They do not represent a verified current retailer product.

    externalProductId: fixture-001
    originalName: Test milk 2.5% 1.5l
    originalBrand: Test brand
    originalQuantity: 1.5l
    quantity: 1.5000
    quantityUnit: L
    packCount: 1
    priceBasis: PACKAGE
    sellingPrice: 1.2900
    regularPrice: 1.5900
    loyaltyPrice: null
    unitPrice: 0.8600
    unitPriceUnit: L
    depositAmount: null
    availabilityStatus: UNKNOWN

Synthetic fixtures must not be presented as real retailer data.

## 9. Data normalization rules

### 9.1. Decimal prices

Use BigDecimal.

Convert supported decimal comma representations into decimal
point representations before parsing.

Reject invalid, negative or ambiguous monetary values.

Do not use float or double for monetary calculations.

### 9.2. Package quantities

Supported conversions include:

| Source quantity | Normalized quantity | Unit |
|---|---:|---|
| 250 g | 0.2500 | KG |
| 500 g | 0.5000 | KG |
| 1 kg | 1.0000 | KG |
| 330 ml | 0.3300 | L |
| 500 ml | 0.5000 | L |
| 1.5 l | 1.5000 | L |
| 10 pcs | 10.0000 | PCS |

Multipacks require explicit quantity and pack-count semantics.

Ambiguous package quantities must not be guessed.

### 9.3. Price basis

Distinguish:

- PACKAGE
- KG
- L
- PCS
- UNKNOWN

A price per kilogram must not be represented as the price
of a complete package unless that interpretation is established.

### 9.4. Unit prices

Preserve the retailer-reported unit-price measurement unit.

Do not automatically convert kilograms to litres or litres
to kilograms.

### 9.5. Product identification

Use a verified retailer-specific product identifier.

Do not use a product name as a permanent identity.

Do not assume that a numeric retailer identifier is a GTIN.

Preserve source barcode information only when actually available.

Canonical product matching remains part of Phase 4.

### 9.6. Promotions

Keep ordinary selling prices, regular prices and loyalty prices
semantically separate.

Do not treat a loyalty-only price as the unconditional
selling price.

Promotion timestamps require verified timezone and date-boundary
semantics.

Use Europe/Tallinn only where source-local time semantics
have been established.

### 9.7. Availability

Map explicit availability information to the existing
AvailabilityStatus enumeration.

Unknown availability remains UNKNOWN.

Retrieval failures and parsing failures must not become
OUT_OF_STOCK observations.

### 9.8. Deposit amounts

Unknown deposit information remains null.

Do not assume a zero deposit.

Verify whether source prices include or exclude deposits
before mapping applicable products.

## 10. Catalogue discovery strategy

Prefer a verified authorized catalogue listing or product feed.

Potential discovery mechanisms identified during preliminary
research include category codes, pagination and sitemap entries.

These mechanisms remain unverified.

The eventual implementation must provide:

- Bounded catalogue traversal.
- Bounded pagination.
- Duplicate product detection.
- Repeated-page detection.
- Clear termination conditions.
- Explicit handling of incomplete pages.
- Interruption support.
- Collection error reporting.

Do not enumerate guessed product identifiers.

Do not automatically deactivate products missing from an
incomplete or failed collection run.

## 11. Request volume considerations

Illustrative assumptions:

- 10,000 products.
- 24 products per catalogue page.
- Two-second minimum request spacing.

Catalogue-only collection:

- Approximately 417 catalogue requests.
- Approximately 832 seconds of minimum request spacing.

Catalogue plus individual product details:

- Approximately 10,417 requests.
- Approximately 20,832 seconds of minimum request spacing.

These estimates exclude network latency, retries and processing.

They are not measured Rimi catalogue sizes or approved request rates.

The eventual collector should minimize request volume while
preserving data correctness.

The existing default request interval must not be interpreted
as an approved retailer-specific rate.

## 12. Dependency strategy

Existing Java HTTP infrastructure is sufficient for transport.

Potential parser choices:

- Jsoup for authorized HTML source documents.
- Existing JSON parsing support for authorized JSON sources.
- A format-specific parser for an authorized product feed.

Do not introduce a dependency before verifying the source format.

Do not introduce browser automation, proxy rotation or access
restriction bypass mechanisms as part of this implementation.

## 13. Error handling

| Failure | Expected handling |
|---|---|
| HTTP request failure | Existing bounded HTTP failure handling |
| HTTP 403 | Do not bypass or repeatedly retry |
| HTTP 429 | Respect Retry-After and retailer cooldown |
| Invalid catalogue response | Record failure; do not treat as empty catalogue |
| Missing mandatory product ID | Reject invalid product |
| Missing mandatory product name | Reject invalid product |
| Incomplete price state | Submit only according to ingestion contract |
| Missing optional field | Preserve null or UNKNOWN |
| Duplicate source product ID | Deduplicate within run |
| Conflicting duplicate data | Record or surface inconsistency |
| Interrupted collection | Propagate interruption |
| Lost collection ownership | Stop persistence through existing fencing |

The collector must not silently swallow infrastructure failures.

## 14. Testing strategy

### 14.1. Parser unit tests

Use synthetic or appropriately authorized fixtures covering:

- Valid catalogue responses.
- Valid product detail responses.
- Missing optional fields.
- Missing mandatory fields.
- Malformed monetary values.
- Unsupported quantity formats.
- Promotional pricing.
- Loyalty pricing.
- Deposit information.
- Availability states.
- Duplicate product identifiers.
- Pagination termination.
- Unexpected response structures.

### 14.2. Mapper unit tests

Verify:

- Exact decimal price parsing.
- Quantity normalization.
- Price basis mapping.
- Independent quantity and unit-price units.
- Null handling.
- Availability semantics.
- Promotion semantics.
- Incomplete price state handling.
- Preservation of source identifiers.

### 14.3. Collector integration tests

Use local simulated HTTP responses or another controlled
fixture-based source.

Verify:

- Collector registration.
- Bounded catalogue traversal.
- Product sink submissions.
- Duplicate prevention.
- Failure propagation.
- Interruption handling.
- No external retailer network dependency.

### 14.4. Persistence integration tests

Use existing PostgreSQL Testcontainers infrastructure.

Verify:

- Retailer product creation.
- Repeated collection of unchanged data.
- Historical price observation creation after a price change.
- Preservation of matching information.
- Correct collection execution status and counters.
- Ownership fencing.

### 14.5. Regression testing

Run the complete backend test suite before merging
production implementation changes.

## 15. Implementation milestones

### Milestone A: Source contract

- Establish approved source or synthetic fixture scope.
- Verify source response format where authorized.
- Document expected source fields.
- Establish identity and pricing semantics.

### Milestone B: Parsing and mapping

- Implement source-specific parsing.
- Implement domain mapping.
- Add fixture-based unit tests.

### Milestone C: Collector orchestration

- Implement the RetailerCollector contract.
- Integrate shared HTTP infrastructure where applicable.
- Implement bounded discovery and deduplication.
- Add local integration tests.

### Milestone D: Persistence integration

- Validate end-to-end fixture-based collection.
- Verify price history and execution counters.
- Run the full regression suite.

### Milestone E: Production readiness review

- Review access and republication conditions.
- Verify source-specific rate limits.
- Verify pricing context.
- Validate live technical compatibility only when authorized.
- Record explicit activation decision.

Production activation is not automatic after fixture-based tests pass.

## 16. Acceptance criteria

For fixture-based implementation:

- Collector structure is compatible with existing infrastructure.
- Source parsing is independently testable.
- Mapping preserves product and pricing semantics.
- Catalogue traversal is bounded.
- Duplicate products are handled.
- Errors and interruptions are propagated appropriately.
- No direct persistence bypass exists.
- Integration tests do not require external retailer access.
- Existing backend regression tests pass.
- Production collection remains disabled.

For live integration readiness:

- An appropriate authorized source is established.
- Applicable access and republication conditions are documented.
- Stable product identifiers are verified.
- Catalogue completeness is assessed.
- Pricing and availability semantics are verified.
- Geographic and sales-channel scope is documented.
- Request frequency is reviewed.
- A separate explicit production activation decision is recorded.

Fixture-based completion does not satisfy live integration
readiness criteria.

## 17. Out of scope

- Canonical product matching.
- Automated collection scheduling.
- Store-specific price comparison.
- Basket optimization.
- Additional retailer implementations.
- Production collection activation without approval.
- Circumvention of access restrictions.

## 18. Open questions

- Is an official API or licensed feed available?
- What collection and republication conditions apply?
- What source response format is available?
- Are product identifiers stable?
- Are GTIN barcodes available?
- Is complete catalogue traversal possible?
- How are unavailable products represented?
- How are loyalty prices represented?
- Are deposits included in displayed prices?
- Do prices vary by location or sales channel?
- What request frequency and collection scope are acceptable?

These questions must remain visible until resolved.

## 19. Final implementation constraint

The first retailer collector must not be represented as a
verified live integration merely because synthetic fixture
tests succeed.

Production collection remains disabled until the mandatory
eligibility and technical verification requirements are met.
