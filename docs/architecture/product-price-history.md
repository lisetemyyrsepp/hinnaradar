# Product price history API

## Issue #45

### Scope and endpoint

```http
GET /api/products/{id}/history
```

This read-only endpoint returns recorded price observations associated
with one active canonical product at the time of observation. It is the
data foundation for future price-history charts, not a chart, a live
checkout quote or an estimate of historical prices.

The endpoint does not contact retailers, execute collection or matching,
refresh verification, change product associations, or modify any
domain tables. The current price comparison and product discovery APIs
remain unchanged. No database migration or production configuration
change is introduced.

### Request contract

The path ID must be a positive signed 64-bit integer expressed in decimal
digits. The only supported query parameters are:

| Parameter | Meaning | Default and limits |
| --- | --- | --- |
| retailerId | Positive retailer ID | Omitted: all retailers |
| from | Inclusive observation timestamp | 30 elapsed days before the resolved end |
| to | Exclusive observation timestamp | Current database time |
| page | Zero-based page | 0; non-negative integer |
| size | Observations per page | 20; 1 through 100 |

The maximum date range is 366 elapsed days. The start must precede the
end, and the end cannot be later than the database time used for the
request. The page offset (page multiplied by size) must not exceed
100,000. Unknown or repeated parameters, including repetition of the
same value, are rejected. Empty values are not defaults.

Date boundaries accept complete ISO-8601 timestamps with seconds, a
mandatory uppercase Z or an explicit numeric offset, and at most six
fractional digits. For example, 2026-12-01T00:00:00Z and
2026-12-01T02:00:00+02:00 represent the same instant. Offset signs must
be URL-encoded when necessary (use %2B for a literal plus sign).
Date-only values, local times without offsets, invalid calendar dates,
24:00, leap seconds, and excess fractional precision are rejected.
Resolved UTC instants must be within years 0001 through 9999.
Boundaries use PostgreSQL microsecond precision, not silently rounded
client input. The database clock is truncated to that precision.

If only the end is supplied, the start is 30 elapsed days before that
end. If only the start is supplied, the end is current database time,
subject to the same range limit. These are elapsed UTC durations, not
calendar months or local daylight-saving time calculations. Adjacent
ranges can share a boundary without duplicating an observation.

Local example (replace product and retailer IDs with existing IDs, and
choose appropriate past timestamps):

```powershell
Invoke-RestMethod -Method Get -Uri 'http://localhost:8080/api/products/1/history'
Invoke-RestMethod -Method Get -Uri 'http://localhost:8080/api/products/1/history?retailerId=1&from=2026-12-01T00:00:00Z&to=2026-12-20T00:00:00Z&page=0&size=20'
```

| Outcome | HTTP status |
| --- | --- |
| Active product with matching observations | 200 |
| Active product without matching observations, including an unknown retailer filter or a page beyond the result | 200, empty items |
| Malformed ID, invalid or repeated parameters, or invalid date range | 400 (INVALID_REQUEST) |
| Missing or inactive canonical product | 404 (PRODUCT_NOT_FOUND) |
| Unsupported write method | 405 |

Known request-validation failures use the existing safe code/message
error envelope. Unexpected server or database failures are not
translated into validation errors. Successful responses include
Cache-Control: no-store because default time bounds and verification
metadata may change.

### Historical identity and repository selection

PriceObservationRepository.findHistoricalPriceRows selects observations
by product_id_at_observation, not by the listing's current canonical
product, current match status or its current package attributes.

- A historical observation remains associated with the product it
  identified when recorded, even if the listing is rematched, unlinked,
  rejected or inactive today.
- An observation with null historical identity is excluded. Its current
  listing association cannot be used to attribute an old price.
- History from inactive retailers or listings remains available for an
  active canonical product; a disabled collector does not erase
  historical evidence. Inactive canonical products are not exposed by
  the public service.
- A retailer filter selects observations using their stored retailer ID.
  The retailer code and name are current display metadata, not
  independently versioned historical snapshots.
- The bounds are applied to observedAt, with from inclusive and to
  exclusive. All selected rows are retained regardless of recorded
  availability, price basis, price presence, partial coverage or
  collection-run status.

The query projects one row per stored observation, not one row per
retailer, listing, day or verification. It orders by observedAt
descending, then observation ID descending. The count query applies the
same identity, retailer and timestamp conditions.

The service obtains one authoritative database time and resolves
criteria, checks active product visibility, and reads content and count
in a read-only repeatable-read transaction. It rejects unexpected
out-of-selection rows instead of exposing unrelated evidence or silently
dropping rows and returning misleading totals.

Each page is consistent within its own database transaction. To hold the
observation time window constant across requests, reuse the resolved
fromInclusive and toExclusive values from the first response as the next
request's from and to. Offset pagination is not a permanent snapshot
token: intervening imports, identity corrections or other changes can
alter subsequent pages. No cross-request consistency is promised.

### Public response contract

Top-level fields:

| Field | Meaning |
| --- | --- |
| productId | Requested canonical product ID |
| retailerId | Requested retailer filter, or null |
| fromInclusive | Resolved inclusive UTC observation boundary |
| toExclusive | Resolved exclusive UTC observation boundary |
| asOf | Database time used to resolve and validate this request |
| items | Ordered array of actual observations |
| page | Zero-based page number |
| size | Requested page size |
| totalElements | Number of matching stored observations |
| totalPages | Number of pages at the requested size |
| hasNext | More results according to the count |
| hasPrevious | Requested page is after page zero |

The normal pagination envelope is consistent with the product search
API. The offset limit applies even when hasNext is true: clients must
not request an offset exceeding 100,000. Narrow the date range or filter
by retailer instead.

Each element of items contains:

| Field | Meaning |
| --- | --- |
| observationId | Stored observation ID; tie-breaker within the database |
| productIdAtObservation | Historical canonical product ID; equals productId |
| listingId | Retailer-specific listing ID |
| retailer | Current retailer metadata: id, code, name |
| quantityAtObservation | Stored historical package quantity, if known |
| quantityUnitAtObservation | KG, L or PCS, if known |
| packCountAtObservation | Stored package count, if known |
| priceBasis | PACKAGE, KG, L, PCS or UNKNOWN |
| sellingPrice | Explicitly observed selling amount, if known |
| regularPrice | Recorded regular amount, if known |
| loyaltyPrice | Recorded loyalty amount, if known |
| currency | Stored currency (currently EUR) |
| unitPrice | Recorded unit amount, if known |
| unitPriceUnit | Unit corresponding to unitPrice, if known |
| depositAmount | Recorded deposit, if known |
| availability | IN_STOCK, OUT_OF_STOCK, UNAVAILABLE or UNKNOWN |
| promotionDescription | Recorded free-form promotion conditions, if known |
| promotionStartAt | Recorded promotion start, if known |
| promotionEndAt | Recorded promotion end, if known |
| observedAt | Time of the actual recorded observation |
| lastVerifiedAt | Latest stored verification time for that observation |
| observationRunStatus | Current status of the run that created the observation |
| verificationRunStatus | Current status of its latest verification run |
| partialCoverage | Stored observation-level partial coverage flag |

Amounts and quantities are decimal JSON numbers, not formatted currency
strings. All timestamps are UTC ISO-8601 instants. Unknown optional
values remain null; an explicitly observed zero is not null. The API
does not substitute regular, loyalty or unit amounts for sellingPrice,
add deposits, recalculate package quantities, or convert price bases.
Observation-run and verification-run states retain the original enum
values RUNNING, SUCCESS, PARTIAL_SUCCESS, FAILED and CANCELLED;
these are current stored run statuses, not necessarily the status at
the historical observation instant.

### Observation versus verification semantics

In change-oriented ingestion, a new observation can be created for a
changed recorded state (not necessarily a changed selling price).
Repeated unchanged evidence may update lastVerifiedAt instead of
inserting a new observation. The API returns the original observation
time and the latest stored verification time separately.

A verification inside a requested interval does not cause an older
observation outside the interval to appear as a new point. The latest
verification may instead be later than the requested end. The endpoint
does not reconstruct a past version of mutable verification metadata.
asOf is request resolution time, not an instruction to reconstruct the
database as it existed historically.

There is no synthetic starting price at the beginning of a range, no
forward fill, interpolation, daily aggregation, or carry-forward
guarantee across collection gaps. An empty interval is not evidence that
a product was unavailable or that its price stayed unchanged. Partial
coverage concerns the stored observation, not the completeness of an
entire retailer catalogue.

### Guidance for future consumers

- Use observedAt for historical event positions, with observationId as
  a deterministic tie-breaker, and keep series by listing and product
  identity. Multiple listings from the same retailer are not one
  interchangeable time series.
- Preserve historical package quantity/unit/count, currency and price
  basis. Do not compare incompatible package sizes, unit-based and
  package-based amounts, or unknown quantities as if equivalent.
- A stored selling amount is recorded evidence, not automatically a
  comparable or verified unconditional selling price. Preserve run
  status, promotion terms, availability and partial coverage. Failed or
  running collections may contain evidence without complete success.
- Avoid plotting missing amounts as zero or filling collection gaps.
  Show observations as events and clearly distinguish any separately
  designed visualization assumptions.
- The current product price comparison endpoint is the separate
  source of current eligibility decisions, not this history endpoint.
  Its freshness policy must not be retroactively applied as a guarantee
  about historical prices.

### Implementation

- ProductPriceHistoryCriteria and PriceHistoryValidationException:
  bounded history selection and deliberate request validation.
- HistoricalPriceRow and PriceObservationRepository:
  scalar historical projection, fixed ordering and consistent count.
- HistoricalPriceObservation and ProductPriceHistory: public immutable
  response records.
- ProductPriceHistoryService: read-only selection, mapping, pagination
  and product identity safeguards.
- ProductPriceHistoryParameters and ProductPriceHistoryController:
  strict HTTP contract and existing safe API error format.

### Validation

The targeted suite passed on December 26, 2026:
183 tests, 0 failures, 0 errors, 0 skips. It includes 116 new tests and
67 existing repository/API regression tests.

| New test class | Tests |
| --- | ---: |
| ProductPriceHistoryCriteriaTests | 29 |
| PriceHistoryRepositoryTests | 18 |
| ProductPriceHistoryServiceTests | 23 |
| ProductPriceHistoryParametersTests | 15 |
| ProductPriceHistoryControllerTests | 14 |
| ProductPriceHistoryIntegrationTests | 17 |
| Total new tests | 116 |

Repository and full-context integration tests run with isolated
PostgreSQL 18 Testcontainers and synthetic data. Coverage includes
microsecond date boundaries, rematching, null historical identity,
inactive listings and retailers, separate observation and verification
times, raw price fields, deterministic pagination, HTTP error handling,
database-clock defaults and actual JSON serialization. A before-and-after
snapshot checks that valid reads and rejected requests leave all eight
domain tables unchanged and do not enable collection.

Clean full backend regression: 831 tests, 0 failures, 0 errors, 4 expected optional skips (Rimi live/saved sample and Barbora saved-sample tests).

### Limitations and follow-up

- The API exposes only stored observations with confirmed historical
  identity; it cannot recover unknown or missing observations, validate
  real historical retailer prices, or independently confirm existing
  product matches.
- Observation and verification timestamps do not prove continuous
  price validity or complete source coverage. Existing raw data may
  have availability, package, promotion or other uncertainties.
- Performance on a large historical catalogue is not benchmarked.
  Range and offset limits bound requests, but exact counting and
  sorting can still require substantial database work.
- Frontend history charts, forecasts, alerts, daily series,
  basket-history calculations and additional price-normalization
  policies are separate future milestones.
- The tests establish technical behavior with synthetic data.
  Production retailer data access and reuse eligibility remain
  unresolved; no live collection is enabled.

The price history API is validated for the tested cases. Production
retailer collection remains disabled by default.
