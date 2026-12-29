# HinnaRadar frontend

React, TypeScript and Vite frontend for the canonical product discovery,
product details and current stored-price comparison APIs.
The interface is in Estonian. It supports product search, brand and category
filters, pagination, product cards, product detail routes and retailer
price comparison, including loading and error states.

See [frontend product discovery architecture](../docs/architecture/frontend-product-discovery.md)
and [frontend product details architecture](../docs/architecture/frontend-product-details.md)
for API contracts, safeguards, implementation and validation details.

## Local development (Windows PowerShell)

Prerequisites: Node.js 22.12 or newer, npm, Java 21, Maven Wrapper and
Docker with the repository's PostgreSQL configuration. Use the existing
local environment configuration for Spring Boot. Do not copy secrets into
the frontend or commit local environment files.

From the repository root, start the database:

```powershell
docker compose up -d
docker compose ps
```

In a backend terminal:

```powershell
cd backend
$env:HINNARADAR_COLLECTION_RIMI_ENABLED = "false"
$env:HINNARADAR_COLLECTION_SCHEDULING_ENABLED = "false"
$env:HINNARADAR_COLLECTION_RECOVERY_ENABLED = "false"
$env:SERVER_ADDRESS = "127.0.0.1"
$env:SERVER_PORT = "8080"
.\mvnw.cmd spring-boot:run
```

If port 8080 is occupied, choose a free port, for example 8081.
Leave unrelated services running. Use the same port for the frontend proxy.

In a separate terminal at the repository root:

```powershell
cd frontend
npm.cmd ci
$env:HINNARADAR_BACKEND_PORT = "8080"
npm.cmd run dev
```

Open http://127.0.0.1:5173. For a backend on 8081, set
`HINNARADAR_BACKEND_PORT` to `"8081"` before starting Vite or the
local integration tests. If the variable is omitted, the default is 8080.
Changing it requires restarting the frontend server.

The local servers bind to loopback. A catalogue with no active canonical
products legitimately displays an empty state; tests do not populate the
development database. Product details are available at `/products/:id`
for existing active canonical IDs. Returning from a detail page preserves
the discovery state for the current app session. Price comparison shows
stored observations, never a live retailer quote. Actual catalogue image
links, when present and accepted by the display policy, may be loaded
by the normal browser.

## Tests and build

From `frontend/`:

```powershell
npm.cmd ci
npm.cmd test
npm.cmd run build
npx.cmd playwright install chromium
npm.cmd run test:e2e
```

The Vitest and default Playwright suites use synthetic data. The browser
suite starts and stops Vite preview automatically on port 4173 and intercepts
catalogue and image responses; no actual backend is required. Stop any
existing preview server before running it.

Optional integration test against a running **local** Spring Boot backend:

```powershell
$env:HINNARADAR_BACKEND_PORT = "8081" # replace with the actual backend port
npm.cmd run build
npm.cmd run test:local-api
```

The opt-in test suite performs read-only local API requests and blocks
external image traffic. It covers discovery, real detail/price API errors,
and the populated detail/price comparison path when eligible local data
is available. The populated path explicitly skips on an empty catalogue
or oversized first comparison. For populated validation, use a separate
disposable database with synthetic fixtures and all collection disabled;
never populate or reset the ordinary development database just to pass
a test. It is not a retailer integration test.

Other commands:

| Command | Purpose |
| --- | --- |
| `npm.cmd run typecheck` | TypeScript check |
| `npm.cmd run test:watch` | Run Vitest in watch mode |
| `npm.cmd run test:e2e:headed` | Run synthetic browser tests with a visible Chromium window |
| `npm.cmd run preview` | Serve the built assets at http://127.0.0.1:4173 |

The production bundle is generated in `dist/`. The Vite proxy is a local
development and preview feature, not a production deployment configuration.
