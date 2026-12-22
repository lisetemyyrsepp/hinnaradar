# Product discovery API

## Issue #41

### Scope

The read-only product discovery API exposes the active canonical catalogue
for future search and filtering in the frontend. It is independent of
retailer collection, product matching and price ingestion.

| Method and path | Purpose |
| --- | --- |
| GET /api/products | Search and filter active canonical products |
| GET /api/products/{id} | Retrieve one active canonical product |
| GET /api/brands | List canonical brands for filters |
| GET /api/categories | List canonical categories and their parent IDs |

The API uses existing database entities, repositories and Flyway migrations.
No new migration, external retailer request, scheduled job, write endpoint
or production collector activation is introduced.

### Product search contract

All query parameters on the list endpoints are optional and single-valued.

| Parameter | Default | Validation and behavior |
| --- | --- | --- |
| q | empty | Literal, case-insensitive substring in display name or normalized name; maximum 200 Unicode code points before trimming |
| brandId | absent | Positive signed 64-bit integer ID; exact brand |
| categoryId | absent | Positive signed 64-bit integer ID; exact category |
| page | 0 | Non-negative integer, zero-based |
| size | 20 | Integer from 1 through 100 |

Text is stripped of leading and trailing whitespace. Empty text does not
filter by name. Control characters, Unicode format characters and unpaired
surrogates are rejected. Lowercasing is performed by PostgreSQL; accents
are not folded, and no fuzzy, tokenized or semantic matching is performed.
The characters percent, underscore and exclamation mark are literal
search characters, not caller-controlled SQL LIKE wildcards.

Text, brand and category conditions combine with AND semantics. Parent
category selection is exact and does not expand to descendants. Missing
optional brand or category information does not exclude an otherwise
eligible product unless the corresponding filter is requested. Unknown
positive filter IDs yield an empty result, not a 404.

Only active canonical products are included. Results sort by normalized
name ascending, then canonical product ID ascending. Page times size must
not exceed 100000. Numeric query values consist of decimal digits, must
fit their target ranges, and cannot be blank. Duplicate and unknown query
parameters are rejected for list endpoints; caller-controlled sorting is
not supported.

Examples (assuming the local backend is running on its default port):

```powershell
Invoke-RestMethod -Method Get -Uri 'http://localhost:8080/api/products?q=piim&page=0&size=20'
Invoke-RestMethod -Method Get -Uri 'http://localhost:8080/api/brands?page=0&size=20'
Invoke-RestMethod -Method Get -Uri 'http://localhost:8080/api/categories?page=0&size=20'
# Replace these illustrative IDs with IDs returned by the API:
Invoke-RestMethod -Method Get -Uri 'http://localhost:8080/api/products?brandId=1&categoryId=2'
Invoke-RestMethod -Method Get -Uri 'http://localhost:8080/api/products/1'
```

All three list endpoints share the public pagination envelope:

```json
{
  "items": [],
  "page": 0,
  "size": 20,
  "totalElements": 0,
  "totalPages": 0,
  "hasNext": false,
  "hasPrevious": false
}
```

Searches with no matches and pages beyond the result range return HTTP 200 with
an empty items array. Beyond-end pages preserve the correct total and
requested page number. Page content and count run in a single read-only
repeatable-read transaction. Deterministic ordering does not guarantee
a stable multi-request snapshot if catalogue rows change between calls.

### Public product fields

Each product summary includes:

- id, name
- brand: id and name, or null
- category: id, name and slug, or null
- quantity and quantityUnit (KG, L or PCS), or null when unknown
- packCount, variableWeight
- imageUrl, or null

Product details use the same fields and add description, which may be
null. Missing and inactive products both return HTTP 404. Quantity
represents the stored total package quantity, not the per-pack amount;
clients must not multiply it by packCount again. Pack count is the stored
value and is not proof of independently verified package evidence.

Only explicit DTOs are serialized. Internal normalized names, timestamps,
product identifiers, retailer listing associations, matching decisions,
offers, price observations and availability data are outside this API.

### Filter metadata

Brand and category lists support only the same page and size parameters.
Brands sort by normalized name then ID; categories sort by name then ID.

Brand entries contain id and name. Category entries contain id, name,
slug and parentId (null for a root). Categories are a flat paginated
collection; clients can use IDs to reconstruct the hierarchy as necessary.

Both endpoints expose all canonical metadata records, including records
without any active products. They are not query-dependent facets and do
not represent retailer availability. Using a metadata ID as a product
filter may return zero products.

### Errors

Deliberate validation errors use HTTP 400 with a safe JSON response:

```json
{
  "code": "INVALID_REQUEST",
  "message": "size must be between 1 and 100"
}
```

Missing or inactive product details use HTTP 404:

```json
{
  "code": "PRODUCT_NOT_FOUND",
  "message": "Product not found"
}
```

The catalogue-specific exception handler handles these deliberate errors
only. Unexpected failures are not mislabeled as client validation errors.
Unsupported write methods return HTTP 405 through Spring MVC.

### Implementation

- ProductSearchCriteria and ProductSearchParameters validate request
  limits and construct the escaped LIKE parameter.
- ProductRepository provides active-only search and details queries.
  Explicit left joins retain products with optional metadata, entity
  graphs fetch associated brand/category, and a matching count query
  supplies pagination totals.
- ProductSearchService maps canonical entities to public, immutable DTOs.
- ProductMetadataService reuses pagination limits and maps brand/category
  entities to lightweight DTOs, fetching category parent metadata.
- ProductSearchController and ProductMetadataController expose the HTTP
  contract. ProductApiExceptionHandler is scoped to the product API.

Services are read-only; there is no product creation, matching invocation,
collection trigger, price update or retailer configuration change.

### Validation

The targeted suite passed on December 22, 2026:
116 tests, 0 failures, 0 errors, 0 skips, containing 88 new tests and
28 existing repository regression tests.

| New test class | Tests |
| --- | ---: |
| ProductSearchCriteriaTests | 13 |
| ProductSearchRepositoryTests | 14 |
| ProductSearchServiceTests | 11 |
| ProductSearchParametersTests | 10 |
| ProductSearchControllerTests | 12 |
| ProductMetadataRepositoryTests | 4 |
| ProductMetadataServiceTests | 6 |
| ProductMetadataControllerTests | 6 |
| ProductDiscoveryApiIntegrationTests | 12 |
| Total new tests | 88 |

Full-context integration tests use MockMvc, real Spring MVC controllers,
services and repositories with PostgreSQL 18 Testcontainers and synthetic
fixtures. They cover Estonian characters, literal wildcard escaping,
combined filters, deterministic ordering, metadata pagination, missing
and inactive products, input errors, and DTO boundaries even when stored
identifiers, retailer listings and prices exist. Database snapshots verify
that reads and rejected writes do not modify any of the eight domain
tables in the tested scenarios. Retailer collection stays disabled.

Clean full backend regression: 625 tests, 0 failures, 0 errors, 4 expected optional skips (Rimi live/saved sample and Barbora saved-sample tests).

### Limitations and follow-up

- This is canonical catalogue discovery, not a retailer-listing search.
  Unmatched retailer listings are not exposed as canonical products.
- No current offers, price comparison, historical charts, price freshness
  checks, stock filtering, shopping basket or frontend are implemented.
- All test product identities and prices are synthetic; the API does not
  establish correctness of live catalogue or cross-retailer associations.
- Database substring search and offset pagination are bounded for the
  MVP, but performance on a large catalogue is not benchmarked. Search
  indexes, more advanced ranking and cursor pagination may be needed.
- Public deployment policy, authentication, rate limiting and browser
  CORS configuration are outside this issue.
- Production retailer data access and reuse eligibility remain unresolved.

The product discovery API is validated for the tested cases and ready
for the next backend price-comparison work. It does not activate or
authorize production retailer collection.
