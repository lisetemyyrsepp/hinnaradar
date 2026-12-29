# Frontend product details and current retailer price comparison

Issue #49 extends the Estonian-language React/TypeScript frontend introduced
in #47. It consumes the existing product details and price comparison API;
no backend endpoint, persistence schema, matching rule or collection
configuration is changed.

## Routes and navigation

- `/` is the canonical product discovery page. Product card names link to
  `/products/:id`, where the ID is a positive decimal integer within the
  JavaScript safe integer range. Invalid identifiers never reach the API.
- A detail route works on direct navigation and on browser refresh.
  Unknown or inactive products use the API's not-found state; other errors
  offer an explicit retry. The price request starts only after successful
  canonical detail loading. A price failure does not hide the product.
- The App owns discovery search state for the lifetime of the mounted
  application: the applied criteria and page, editable query and filters,
  and loaded metadata options. Returning to discovery restores these
  values and revalidates the data. State is not persisted across browser
  refreshes; the detail URL does not encode discovery criteria.
- Discovery requests are disabled and cancelled off the discovery route.
  Detail and price requests have independent loading, retry and cancellation
  state, and stale responses cannot replace another product's state.

The page shows the canonical name, safe image or missing-image fallback,
brand, category, quantity, pack count, variable-weight indication and
description when present. It does not infer unavailable metadata.

## API boundary

| Method and path | Purpose |
| --- | --- |
| `GET /api/products/{id}` | Canonical details |
| `GET /api/products/{id}/prices` | Complete bounded current stored-price comparison |

See [product search API](product-search-api.md) and
[product price comparison API](product-price-comparison.md) for the
backend contracts.

The shared API client uses same-origin requests via the local Vite proxy,
JSON response validation and structured safe error handling. The price
request is not a collection trigger. A comparison cannot be paginated
or truncated to calculate a minimum: HTTP 409
`COMPARISON_TOO_LARGE` for more than 500 listings is an explicit
error and the UI presents no partial result.

Price decoding checks the expected canonical ID, safe numeric IDs,
currency, timestamps, bounded listing count, uniqueness of listing IDs,
recognized enums/reasons, nullable data and money precision within the
database's NUMERIC(12,4) range. It checks consistency of the returned
comparable flags, amounts, count and minimum. It does not reproduce or
override the backend's eligibility or freshness rules. Unknown or invalid
contracts fail closed without displaying a misleading price.

## Presentation

The comparison header displays the lowest comparable package selling
price, comparable count versus total listings, comparison timestamp and
server freshness window. All comparable listings exactly equal to the
server minimum receive the lowest-price highlight, including ties.
Backend ordering is retained; excluded listings cannot produce a
minimum. A recorded zero is distinct from an absent price. Prices are
displayed in Estonian formatting with two to four decimal places.

Each retailer listing is represented separately and includes:

- Retailer name, comparable or excluded status, freshness and partial
  coverage where applicable.
- Ordinary comparable package price or clearly labelled previously
  observed price context, with explicit reasons for exclusion.
- Stored availability, regular and loyalty prices, deposit, unit price,
  and promotional context when provided; missing values remain unknown.
- Observation, last verification and listing last-seen timestamps,
  displayed in the Europe/Tallinn time zone.
- An optional external retailer link. Only conservative absolute HTTPS
  URLs passing the existing URL guard are accepted. Identity-related
  exclusions suppress the store link and no other product's price is
  presented. Links use a new tab without opener/referrer access.

This is a comparison of stored matching observations, not live price
quotes or a checkout total. Deposits, delivery and unconfirmed discounts
are not added to or used to derive the comparable price. The frontend
makes no currency conversions, availability predictions or retailer
collection requests. It distinguishes no listings, no comparable
listings, loading, failures and explicit observed zero prices.

## Responsive and accessible behavior

The shared product image component preserves layout on missing or broken
images. Detail content and the retailer cards adapt to narrow viewports
and long names, metadata and price values. The UI uses semantic headings,
articles, lists, definition lists, a labelled comparison section and
textual status labels, rather than color alone. Route changes focus the
main landmark; the jump link focuses the comparison section; retry actions
preserve a useful focus target and loading/results are announced.

The automated browser coverage includes a narrow 320px viewport, direct
detail URLs and refresh, keyboard navigation, retaining discovery state,
error/retry isolation, 409 refusal, empty and excluded states and tied
minima. It uses synthetic API responses without a backend, and blocks
external image and retailer requests. It is not a full accessibility
compliance or cross-browser audit.

## Validation

The opt-in local suite (`npm.cmd run test:local-api`) performs read-only
requests against an already-running loopback Spring Boot application,
directly and through Vite's preview proxy. External image and retailer
requests are blocked. The suite contains four tests:

1. Direct and proxied discovery API envelopes.
2. Actual browser catalogue rendering and search.
3. Actual 400/404 detail and comparison API responses and browser missing
   product behavior, without a price request after failed details.
4. Actual product details and complete price comparison, including the
   browser's decoded names, counts, order and all tied minimum badges.

The fourth test explicitly skips if the local catalogue is empty or the
first active product exceeds the complete comparison limit; it does not
claim a populated success path was verified in those cases.

On 2026-12-29, ordinary development validation on port 8081 passed three
tests and skipped the populated path because the active catalogue was
empty. A separate disposable PostgreSQL 18 instance on port 55434 and
Spring Boot on port 8082 then applied all seven Flyway migrations. A
synthetic canonical milk product (1 L, pack count 1) and six synthetic
retailer listings were inserted **only into the disposable database**.
Collection, scheduling and recovery were disabled; the comparison
freshness window was explicitly set to 60 minutes for this fixture.

| Synthetic listing | Stored price | Expectation |
| --- | ---: | --- |
| A | EUR 1.19 | Eligible and tied lowest |
| B | EUR 1.19 | Eligible and tied lowest, partial coverage |
| C | EUR 1.49 | Eligible |
| D | EUR 0.49 | Excluded, stale (three hours old) |
| E | Unknown | Excluded, unavailable |
| F | No observation | Excluded, no observation |

The real API independently returned the expected six listings, three
comparable prices, two tied minima and the stale/unavailable/missing
exclusions. All four local browser/integration tests passed, with no
skips. The observed validation marker was:

```text
LOCAL_PRODUCT_DETAILS_SUCCESS_PATH=PASSED; listings=6; comparable=3; lowest=2
ISOLATED_UI_VALIDATION=PASSED
```

The fixture was prepared with a temporary local validation helper, not
included in production code. The local browser suite itself does not
seed, reset or write to any database. The test data is fictional; this
run does not verify retailer data access or production price accuracy.

Clean regression completed on 2026-12-29:

| Suite | Passed | Failures / errors | Skipped |
| --- | ---: | ---: | ---: |
| Vitest | 362 | 0 | 0 |
| Offline Chromium | 16 | 0 | 0 |
| Backend Maven | 827 | 0 | 4 |

The backend suite reported 831 total tests. The npm lockfile was
unchanged by the clean install, TypeScript validation and the production
build passed, and the generated frontend artifacts are Git-ignored.
The separate local integration runs described above were already
completed; neither is included in this offline regression.

The four pre-existing opt-in backend retailer tests remain intentionally
skipped in the default full regression. Their exact identities are checked
before this document is written.

## Scope and next steps

- The price history backend API already exists; a history UI and chart
  are separate work.
- Production deployment, live retailer activation, data access/reuse
  eligibility and production image rights remain outside this issue.
- Real retailer data, full catalogue coverage, performance at scale and
  broader browser/accessibility verification remain unvalidated.
