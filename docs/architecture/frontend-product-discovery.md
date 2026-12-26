# Frontend foundation and product discovery

## Issue #47

### Scope

The frontend is a separate application under `frontend/`. It introduces the
first browser interface for the read-only canonical catalogue, without
changing the backend, database schema, matching logic, retailer collectors
or scheduling policies. Product detail, price comparison and history
endpoints are not yet exposed as frontend pages. Basket, alerts,
authentication and production deployment are outside this issue.

### Frontend structure

| Area | Responsibility |
| --- | --- |
| `src/main.tsx`, `src/App.tsx` | React entry point, browser router, shell, discovery route and not-found route |
| `src/api/` | Typed request/response DTOs, runtime response decoders, HTTP client and request error types |
| `src/discovery/` | Search draft and submitted criteria, independent metadata loading, result loading, cards and pagination |
| `src/styles.css` | Responsive, accessible Estonian discovery presentation |
| `src/test/` | Vitest setup and local backend port tests |
| `e2e/` | Chromium browser tests, with offline and opt-in real local API modes |
| `vite.config.ts`, `localBackendOrigin.ts` | Local development/preview proxy and validated loopback backend port |
| `package.json`, `package-lock.json` | Dependency declarations, locked resolution and test/build scripts |

The application uses React, TypeScript, React Router and Vite. Vitest and
React Testing Library test the application and API contract, while
Playwright exercises the built application in Chromium. Dependencies are
installed from the committed npm lockfile with `npm ci`. Generated
dependencies, build assets and test reports remain ignored by Git.

### Browser API contract

The browser uses relative, same-origin GET requests and does not have
direct database access. The API client uses the existing DTOs from
[product discovery API](product-search-api.md).

| Endpoint | Usage |
| --- | --- |
| `GET /api/products` | Active canonical products and page metadata |
| `GET /api/brands` | Paginated canonical brand options |
| `GET /api/categories` | Paginated category options and parent IDs |
| `GET /api/products/{id}` | Typed client available for a future detail page |

The browser sends the existing zero-based `page`, `size`, `q`,
`brandId` and `categoryId` parameters. Query values are encoded using
URLSearchParams and literal search characters are retained. The API
client validates bounds, Unicode query length and unsupported characters,
and protects JavaScript's safe integer ID range. The backend remains the
authoritative validator.

Response decoding checks required fields, nullable metadata, quantity/unit
pairs, page envelope consistency and IDs before data enters the components.
Unexpected extra product fields are discarded. The UI distinguishes
request failure from a valid empty result. It never displays raw server
error messages or stack traces.

### Search and filter behavior

- Page size is 20. The initial search loads the active canonical catalogue.
- Search text is submitted explicitly with the selected brand and category.
  Typing and changing draft filters alone do not send a product request.
- Submitting new criteria or resetting the form returns to page zero.
  Pagination uses the applied criteria even if the draft has been edited.
- Obsolete search requests are cancelled, and their late responses ignored.
  Loading never presents a previous result as a new query's result.
- Brand and category metadata requests are independent. Each page contains
  at most 100 options and the user may request further pages. Already-loaded
  options remain usable during a later-page failure and retries.
- Metadata options are deduplicated by ID. If counts indicate that metadata
  changed while paging, the interface advises refreshing. Neither filters
  nor results claim a stable multi-request snapshot.
- Metadata lists are canonical lists, not query-dependent availability
  facets. Category selection matches the exact category, not all descendants.
- Both pagination paths respect the backend's 100,000-item maximum offset.
  A beyond-end result can return to page zero.

### Product presentation

Cards display the canonical name, optional brand/category, optional total
package quantity, pack count (when greater than one) and variable-weight
flag. Quantities use Estonian number formatting. Values below one kilogram
or litre are shown as grams or millilitres respectively. The stored total
quantity is never multiplied or divided by pack count. Unknown quantities
are explicitly identified.

Product images come only from the provided metadata URL. The conservative
display policy accepts absolute HTTPS URLs with DNS-style host names, no
credentials, no explicit non-default port, no literal IP or localhost-style
host, and no embedded whitespace/control characters. Missing, rejected or
failed URLs use a neutral fallback. Images are lazy-loaded, have no
referrer, and use empty alternative text because the adjacent accessible
product heading already names the item. The policy does not validate DNS,
redirect destinations, image provenance or reuse rights; a normal browser
may contact the image host. Tests do not fetch retailer images.

There are no invented prices, availability claims, clickable placeholder
cards or retailer-specific comparisons. The grid adapts to viewport size,
with two smaller cards at common mobile widths and one at narrow widths.
Native labelled form controls, visible keyboard focus, a skip link,
semantic product articles, explicit pagination controls and result states
support accessible navigation. The results landmark retains focus during
pagination and retry. This is not a claim of full accessibility conformance.

### Local proxy and run instructions

See [frontend README](../../frontend/README.md) for complete commands.

| Local component | Default address |
| --- | --- |
| PostgreSQL | 127.0.0.1:5434 |
| Spring Boot | http://127.0.0.1:8080 |
| Vite development server | http://127.0.0.1:5173 |
| Vite build preview / browser tests | http://127.0.0.1:4173 |

The dev and preview servers forward `/api` to the loopback Spring Boot
address. `HINNARADAR_BACKEND_PORT` may override port 8080; the port is
validated as an integer from 1 to 65535. Both Vite and the opt-in Playwright
suite resolve this setting via the same helper. The local backend was
successfully validated on 8081 because another service occupied 8080.
This requires no production CORS change and no backend source change.

The proxy is only a local development and preview mechanism. A production
deployment must separately establish trusted API routing and image/data
usage policy. Vite development and preview servers are not production
serving configurations. The interface makes no production retailer
collection request.

### Validation

The frontend tests cover:

| Vitest suite | Tests |
| --- | ---: |
| `App.test.tsx` | 4 |
| `api/catalogue.test.ts` | 57 |
| `discovery/searchState.test.ts` | 14 |
| `discovery/DiscoveryPage.test.tsx` | 19 |
| `discovery/productPresentation.test.ts` | 45 |
| `discovery/ProductCard.test.tsx` | 8 |
| `discovery/ProductResults.test.tsx` | 4 |
| `test/localBackendOrigin.test.ts` | 15 |
| Total | 166 |

The default Playwright suite contains seven Chromium tests against the
built frontend. Browser requests are intercepted with synthetic catalogue
and image fixtures; it covers desktop and mobile layouts, image fallback,
search combined with metadata filters, pagination/focus, empty and error
states, and not-found navigation. Synthetic fixtures never populate the
development database or appear in production application code.

The separate opt-in local API suite contains two tests. They check real
GET responses directly and through the Vite proxy, then render the real
local catalogue and submit a search. Both passed during local validation
with the backend on port 8081. External image traffic is blocked for
this suite; there is no database seeding, reset or collection request.

Clean regression completed on 2026-12-26:

| Suite | Passed | Failures / errors | Skipped |
| --- | ---: | ---: | ---: |
| Vitest | 166 | 0 | 0 |
| Offline Chromium | 7 | 0 | 0 |
| Backend Maven | 827 | 0 | 4 |

The backend suite reported 831 total tests. The npm lockfile was
unchanged by the clean install, TypeScript validation and the production
build passed, and the generated frontend artifacts are Git-ignored.
The separate two-test local API validation had already passed; it is not
part of the offline regression.

Four pre-existing opt-in backend retailer tests remain intentionally
skipped in the default full regression. The skip identities are verified
by the batch script; none are new skips or unexpected failures.

### Remaining limitations

- The development database may contain no active canonical products or
  incomplete metadata. The frontend correctly displays that state.
- Product detail, current-price comparison and history charts require
  separate UI work; the previously implemented backend endpoints remain
  available.
- Brand/category browsing uses incremental flat metadata pages; no
  server-side metadata search, hierarchy expansion or advanced facets.
- The current implementation does not benchmark large catalogues or
  establish accessibility compliance across all browsers.
- Data usage eligibility and production retailer/image reuse rights remain
  unresolved. Retailer collection stays disabled by default.
- Production hosting, authentication, user-specific features and deployment
  safeguards are not implemented by this issue.
