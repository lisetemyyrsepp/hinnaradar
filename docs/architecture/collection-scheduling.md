# Automated retailer collection scheduling
## Overview
Automated scheduling reuses the existing collection execution,
transactional ownership, lease management and retailer configuration
infrastructure.
## Eligibility
A retailer must be active, collection-enabled and have a registered
collector that explicitly supports scheduled execution.
Retailers without previous collections are immediately eligible.
Completed collections respect the configured retailer interval,
regardless of their terminal status.
Active leases prevent overlapping collections. Expired leases are
handled through the existing ownership recovery mechanism.
## Execution
- Sequential retailer processing.
- Database time used for due-run evaluation.
- Atomic eligibility recheck under the retailer database lock.
- Existing ownership and heartbeat mechanisms reused.
- Individual retailer failures isolated.
- Interrupted execution stops further processing.
- Fixed-delay periodic scheduling.
## Default configuration
- Automatic scheduling: disabled.
- Polling interval: 60 seconds.
- Initial startup delay: 30 seconds.
- Default retailer collection interval: 60 minutes.
The polling interval controls eligibility checks, not retailer
HTTP request frequency.
## Production safeguards
Collectors must explicitly opt in to scheduled execution.
Rimi remains restricted to manual collection.
No production retailer is activated by this implementation.
## Validation
- 6 scheduling eligibility tests.
- 5 scheduling orchestration tests.
- 3 scheduling configuration tests.
- 8 PostgreSQL scheduling integration tests.
- Full regression: 399 tests, 398 passed, 1 expected skip.
- No failures or errors.
## Limitations
- Sequential processing may delay subsequent retailers.
- Actual periodic timer behaviour is not yet validated end to end.
- Distributed scheduling has not been production load-tested.
- Failures before run acquisition have no persisted attempt history.
- Dedicated proactive recovery and monitoring remain future work.
- Production retailer data access eligibility remains unresolved.
Related issues: #29 and #32.
