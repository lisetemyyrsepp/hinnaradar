# Collection monitoring and failure recovery
## Purpose
Issue #34 implements operational monitoring and automatic
recovery of abandoned collection runs.
## Automatic recovery
- Enabled by default.
- Independent of retailer collection scheduling.
- Default recovery interval: 60 seconds.
- Default startup delay: 30 seconds.
- Default batch size: 100.
- Uses database time to identify expired leases.
- Rechecks ownership under database row locks.
- Recovers expired RUNNING collections as FAILED.
- Preserves active leases.
- Processes recovery candidates independently.
- Isolates individual recovery failures.
- Uses a dedicated scheduler.
Recovery does not activate retailers or perform external
retailer requests.
## Collection health
Health summaries include retailer configuration, latest
collection status, latest attempt, latest successful
collection, consecutive failures, freshness and lease status.
SUCCESS and PARTIAL_SUCCESS reset the failure streak.
FAILED increments it. RUNNING and CANCELLED are ignored.
Freshness is measured from the latest fully successful
collection against the configured collection interval.
Retailers without successful collection history have
unknown freshness.
Health calculations use read-only database snapshots.
## Monitoring API
GET /api/monitoring/retailers
GET /api/monitoring/retailers/{code}
Unknown retailer codes return HTTP 404.
The monitoring API is disabled by default.
Enable explicitly with:
hinnaradar.collection.monitoring.enabled=true
Raw collection error messages and internal exception
details are excluded from monitoring responses.
The endpoints are not authenticated and must not be
publicly exposed without appropriate access controls.
## Validation
19 new automated tests:
- 7 recovery unit tests.
- 6 collection health unit tests.
- 6 PostgreSQL and HTTP integration tests.
Full regression results:
- 418 tests executed.
- 417 passed.
- 0 failures.
- 0 errors.
- 1 expected optional sample test skipped.
## Known limitations
- Freshness is a retailer-level operational indicator,
  not a guarantee of individual product price freshness.
- Recovery processes one bounded batch per cycle.
- Persistently failing candidates may delay later candidates.
- Database lock waiting is not independently bounded.
- Failure history is paginated but total traversal is
  not bounded.
- Actual periodic timer execution and application restart
  recovery have not been directly integration-tested.
- Disabled-endpoint HTTP behaviour has not been directly
  integration-tested.
- Production-scale monitoring remains unvalidated.
## Scope
No database migrations, additional dependencies, retailer
activation, external monitoring platforms, notifications
or administrative write endpoints are introduced.