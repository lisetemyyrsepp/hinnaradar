# Product price comparison API

## Issue #43

### Scope and endpoint

```http
GET /api/products/{id}/prices
```

This read-only endpoint compares stored ordinary package selling prices
for one active canonical product. It never contacts a retailer, starts
a collection run, executes matching, changes a listing, refreshes price
verification, or modifies historical observations.

The existing product discovery endpoints remain unchanged. No database
migration or production collection configuration change is introduced.

An ID must be a positive signed 64-bit integer expressed in decimal
digits. The endpoint accepts no query parameters. Freshness and maximum
comparison size are server policies, not caller-controlled filters.

For example, when the backend is running locally, replace 1 with a
canonical product ID returned by the discovery API:

```powershell
Invoke-RestMethod -Method Get -Uri 'http://localhost:8080/api/products/1/prices'
```

| Outcome | HTTP status |
| --- | --- |
| Active canonical product, including one without listings or comparable prices | 200 |
| Malformed ID or any query parameter | 400 (INVALID_REQUEST) |
| Missing or inactive canonical product | 404 (PRODUCT_NOT_FOUND) |
| More than 500 active matched listings | 409 (COMPARISON_TOO_LARGE) |
| Unsupported write method | 405 |

Deliberate validation errors use the existing safe code/message envelope.
Successful responses include Cache-Control: no-store. There is no
client-controlled pagination for this endpoint: it either returns the
complete bounded listing set or refuses to calculate a partial minimum.

### Selecting the latest observation

RetailerProductRepository.findLatestComparisonRows returns one scalar
projection for each active listing currently matched to the requested
active canonical product, at an active retailer. Retailers with
collection disabled may have historical observations, so collection
enablement itself is not a selection filter.

The latest observation is selected by observedAt descending and
observation ID descending, before testing price eligibility, freshness,
availability, or historical identity. Listings without observations
remain in the result. The latest row can have a null or mismatched
historical product ID.

The query does not search older rows for an eligible price. Otherwise a
more recent unavailable, incomplete, unverified or incompatible listing
state could incorrectly resurrect a previous price. A later sighting
of a listing without successful price verification is also considered
by the eligibility policy.

The separate count query counts listings rather than observations.
The service reads the active product and bounded listing projection in
a read-only repeatable-read transaction. It uses one database-clock
instant for all offers. More than 500 listings, or an incomplete page,
cannot produce a global lowest-price result.

### Comparison eligibility

An eligible price satisfies all of the following:

- The latest observation's historical product ID matches the requested
  canonical product.
- The canonical product is not marked variable-weight.
- Canonical and historical total package quantity, quantity unit and
  package count are known, positive and equal. Quantity values compare
  numerically without rounding and are not multiplied by package count.
- The observed price basis is PACKAGE, the currency is EUR, and an
  explicit non-negative selling price is present. Unit prices and other
  monetary fields are not substitutes.
- Observed availability is IN_STOCK.
- Observation and verification timestamps are present and consistent,
  not in the future, and the verification remains fresh.
- Listing lastSeenAt is present and not after lastVerifiedAt.
- The latest verification run status is SUCCESS or PARTIAL_SUCCESS.
- There is no nonblank free-form promotion description or promotional
  date range. The current schema cannot establish unconditional
  eligibility for those terms, even within the stated date window.

The freshness setting is:

```properties
hinnaradar.product.price-comparison.max-age-minutes=1440
```

The service defaults to 1440 minutes (24 hours) and accepts values from
1 through 43200 minutes (30 days). It uses lastVerifiedAt, not
observedAt. An unchanged historical state verified recently can still
be fresh. A price exactly the configured maximum age old is stale.

Partial observation coverage is not an exclusion by itself, provided
all required evidence is known and compatible. Optional unobserved
values remain null. A null historical package count is not assumed to be
one, including when a collector knows an ordinary selling price.
A canonical pack count of one is the stored value, not independent
verification of package identity.

Regular, loyalty, unit and deposit amounts remain separate. A missing
selling price is never replaced with any of them. An explicitly
observed zero selling price is different from a missing price. Prices
with unconfirmed promotion terms are not ranked.

### Public response contract

Top-level fields:

| Field | Meaning |
| --- | --- |
| productId | Requested canonical product ID |
| asOf | Database-clock instant used for this comparison |
| maxAgeSeconds | Effective maximum age in seconds |
| currency | EUR, the comparison currency |
| totalListings | Number of active matched listings included |
| comparableOfferCount | Number of eligible listings, not number of distinct retailers |
| lowestComparableSellingPrice | Minimum eligible package selling price, or null |
| offers | Complete list of listing-level results |

An offer contains listingId; retailer (id, code and name); productUrl;
listingLastSeenAt; observedAt; lastVerifiedAt; freshness (FRESH, STALE or
UNKNOWN); comparable; comparableSellingPrice; reasons; and observedPrice.

The observedPrice object, when present, contains quantity, quantityUnit,
packCount, priceBasis, sellingPrice, regularPrice, loyaltyPrice,
currency, unitPrice, unitPriceUnit, depositAmount, availability,
promotionDescription, promotionStartAt, promotionEndAt and
partialCoverage. It is the stored state, not an assertion of a live
checkout price, current stock or eligibility for a conditional promotion.

Instant timestamps are serialized as ISO-8601 UTC strings. Optional
values can be null. JSON money values preserve decimal amounts.

For listings without an observation or with an unconfirmed/mismatched
historical canonical identity, observedPrice, observedAt and
lastVerifiedAt are null; freshness is UNKNOWN; there is no comparable
amount. Only the relevant no-observation or identity exclusion reason
is supplied. This deliberately suppresses price and availability context
belonging to a different or unconfirmed product.

The following is an illustrative empty comparison, not live data:

```json
{
  "productId": 1,
  "asOf": "2026-12-22T12:00:00Z",
  "maxAgeSeconds": 86400,
  "currency": "EUR",
  "totalListings": 0,
  "comparableOfferCount": 0,
  "lowestComparableSellingPrice": null,
  "offers": []
}
```

### Exclusion reasons

| Reason | Interpretation |
| --- | --- |
| NO_OBSERVATION | No stored observation for the listing |
| IDENTITY_UNCONFIRMED | No historical canonical identity |
| IDENTITY_MISMATCH | Historical identity differs from requested canonical product |
| VARIABLE_WEIGHT | Canonical product is variable-weight |
| PACKAGE_CONTEXT_UNKNOWN | Required quantity, unit or package count missing/invalid |
| PACKAGE_CONTEXT_MISMATCH | Historical and canonical package details differ |
| UNSUPPORTED_PRICE_BASIS | Not an explicit package price |
| UNSUPPORTED_CURRENCY | Not EUR |
| MISSING_SELLING_PRICE | No observed ordinary selling amount |
| INVALID_SELLING_PRICE | Negative selling amount |
| UNAVAILABLE | Observed unavailable or out of stock |
| AVAILABILITY_UNKNOWN | No confirmed in-stock status |
| INVALID_TIMESTAMPS | Missing, inconsistent or future timing evidence |
| STALE | Verification too old |
| LATER_SEEN_WITHOUT_PRICE_VERIFICATION | Listing seen again without price verification |
| VERIFICATION_RUN_NOT_SUCCESSFUL | Verification run not SUCCESS or PARTIAL_SUCCESS |
| PROMOTION_TERMS_UNCONFIRMED | Free-form promotional terms or dates present |

More than one reason may apply. Freshness is temporal only: a fresh
observation can still be ineligible for comparison.

### Sorting and consumer guidance

Comparable offers appear first, ordered by exact selling amount
ascending, retailer code ascending, then listing ID ascending.
Non-comparable offers follow, ordered by retailer code and listing ID.
Distinct listings from one retailer are not collapsed. A tie is not
evidence of a unique cheapest retailer.

Consumers must use comparableSellingPrice and comparable for price
ranking. They must not rank observedPrice.sellingPrice when comparable
is false, or infer a price when comparableSellingPrice is null. A
non-comparable observed amount can be displayed only as historical
context with its reasons and freshness clearly visible.

The lowest price refers to the eligible stored package selling prices
in the result, excluding deposit, delivery charges, loyalty and other
unconfirmed conditions. It is not a checkout total or claim about the
cheapest product in Estonia. Unknown deposits are not assumed absent.

Product URLs are returned only if they pass a basic absolute HTTPS
syntax guard (no credentials or nonstandard port). This neither
verifies destination ownership nor fetches the link.

### Implementation

- PriceComparisonPolicy: pure eligibility and freshness decisions.
- LatestPriceComparisonRow and RetailerProductRepository: bounded
  latest-state retrieval with historical and verification context.
- ProductPriceComparisonService: mapping, ordering, minimum, read-only
  transaction and a complete-result safety limit.
- ProductPriceComparison, RetailerPriceOffer and ObservedRetailerPrice:
  public DTOs with distinct observed and comparable amounts.
- ProductPriceComparisonController: route, request validation, existing
  API errors, no-store header and oversized-comparison response.

### Validation

The targeted suite passed on December 22, 2026:
146 tests, 0 failures, 0 errors, 0 skips. It includes 90 new tests
and 56 existing repository/discovery API regression tests.

| New test class | Tests |
| --- | ---: |
| PriceComparisonPolicyTests | 31 |
| PriceComparisonRepositoryTests | 14 |
| ProductPriceComparisonServiceTests | 20 |
| ProductPriceComparisonControllerTests | 11 |
| ProductPriceComparisonIntegrationTests | 14 |
| Total new tests | 90 |

The full-context integration tests exercise real Spring MVC controllers,
services and repositories with PostgreSQL 18 Testcontainers. Synthetic
fixtures cover deterministic rankings, no fallback after unavailable
or incompatible observations, relinking and identity suppression,
verification-time freshness, partial coverage, missing selling prices,
promotions, later unverified sightings, inactive products/listings,
HTTP errors and the 500/501 listing boundary. Database snapshots verify
that reads and rejected writes leave all eight domain tables unchanged
in the tested scenarios.

Clean full backend regression: 715 tests, 0 failures, 0 errors, 4 expected optional skips (Rimi live/saved sample and Barbora saved-sample tests).

### Limitations and follow-up

- Stored matched listings, not the entire market, define coverage.
  Product identity is based on existing canonical associations and
  historic IDs; this API does not independently verify real GTINs or
  reassess established matches.
- The freshness threshold is an MVP policy, not a guarantee of
  current price or physical availability. Unobserved source changes
  cannot be ruled out. Later-seen detection relies on stored timestamps.
- Incomplete package evidence, common in current partial collectors,
  can prevent real observed prices from being ranked until stronger
  evidence is collected. Do not silently relax the requirement.
- Unit-based or variable-weight comparisons, typed promotion
  eligibility, actual checkout totals, retailer deduplication,
  price alerts and historical charts are out of scope.
- Query performance on a large historical catalogue is not benchmarked;
  the 500-listing cap limits the returned comparison, not all database
  work. Further query optimization may be needed.
- Product price history is a separate API milestone.
- Synthetic data establishes technical behavior only. Production
  retailer data access and reuse eligibility remain unresolved.

The API is validated for the tested cases. Production retailer
collection remains disabled by default.
