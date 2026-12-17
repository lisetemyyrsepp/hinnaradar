# Barbora catalogue collector
## Validated capabilities
- Extraction from genuine saved Barbora catalogue HTML.
- UTF-8 and BOM-marked UTF-16 input support.
- Retailer product identifiers preserved as strings.
- Selling and unit price extraction with price consistency checks.
- Ordinary, discount and loyalty offers distinguished.
- Conservative quantity normalization.
- Manual fixture-based collection through the shared execution service.
- Transactional price persistence and historical verification.
- Incomplete catalogue coverage reported as partial success.
## Validation results
- 96 advertised catalogue products.
- 60 captured product listings.
- 55 ordinary price observations persisted.
- 2 discount offers withheld.
- 3 loyalty offers withheld.
- 0 conflicting prices.
- 0 duplicate observations on unchanged collection.
- 19 dedicated Barbora tests passed.
- Full regression: 438 tests, 0 failures, 0 errors, 4 expected skips.
## Production safeguards
- No production Barbora collector registration.
- No scheduled Barbora collection.
- No live retailer HTTP requests.
- No production retailer activation.
- No database migration required.
- Genuine HTML validated in an isolated test database.
- Raw retailer HTML excluded from the repository.
## Remaining limitations
- Live HTTP catalogue retrieval is not validated.
- Catalogue pagination and full coverage remain unvalidated.
- Promotional price ingestion is intentionally deferred.
- Product identifiers are not verified GTINs.
- Barbora and Maxima must not be treated as identical pricing channels.
- Production data access and reuse eligibility remain unresolved.
## Conclusion
Barbora catalogue extraction and price persistence are technically
validated for the saved sample. Production collection remains disabled.
