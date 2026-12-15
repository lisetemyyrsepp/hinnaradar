# Rimi real catalogue integration
## Issue #29
### Validated capabilities
- Genuine Rimi product and catalogue HTML retrieved successfully.
- Stable candidate retailer product identifiers extracted.
- Catalogue pagination validated with 40 and 80 products per page.
- Selling, regular and unit prices extracted.
- Conditional promotions distinguished from unconditional prices.
- Explicit product unavailability supported.
- Shared HTTP client, rate limiting and retry infrastructure reused.
- Partial price observation coverage introduced through Flyway V7.
- Transactional ingestion and historical price verification validated.
- Genuine catalogue data persisted in PostgreSQL 18 Testcontainers.
### Validation results
- 15 genuine product listings persisted.
- 11 products with actual selling prices.
- 4 unavailable products.
- 4 dedicated persistence integration tests passed.
- Clean regression: 364 tests, 0 failures, 0 errors, 1 expected skip.
- Optional genuine HTML test passed separately.
### Production safeguards
- Live collector is not registered as a production Spring bean.
- Retailer collection remains disabled by default.
- Catalogue traversal is bounded.
- Unknown optional price attributes remain unknown.
- Raw retailer HTML is not committed to the repository.
### Remaining limitations
- Continuous live collection has not been validated.
- Production data access and reuse eligibility remain unresolved.
- Genuine HTML persistence validation uses saved responses.
- Full execution-service integration remains to be validated.
- Normalized quantity extraction requires further development.
- Partial coverage is tracked at observation level.
### Conclusion
Rimi catalogue extraction and persistence are technically feasible
for the tested samples. The integration is not yet approved or
enabled for unattended production collection.
## Controlled collection execution
### Implementation
- Conditional Rimi collector registration.
- Independent database activation safeguard.
- Manual collection execution only.
- Integration with collection ownership and heartbeat management.
- Initial scope restricted to the milk category.
- Maximum one catalogue page and 20 products.
- Normalization of simple mass and volume quantities.
- Independent preservation of advertised unit prices.
- Strict pagination parameter and progression validation.
### Validation
- 3 new controlled execution integration tests.
- 4 new quantity normalization tests.
- 6 additional pagination tests.
- Clean regression: 377 tests, 0 failures, 0 errors,
  1 expected optional sample test skip.
### Remaining limitations
- Production activation remains disabled by default.
- Controlled live network validation is deferred.
- Production data access and reuse eligibility remain unresolved.
- Ambiguous quantities and multipacks are not normalized.
- Default pagination size of 40 is based on observed samples.
