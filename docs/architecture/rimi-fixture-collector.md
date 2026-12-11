# Rimi fixture collector (Issue #27)

## Status and scope

This is a synthetic engineering contract, not a verified Rimi API or live catalogue. No production source or Spring collector bean is provided. Rimi remains disabled by the initial retailer configuration. Live access, permission, coverage and price semantics require separate validation before activation.

## Source contract

The JSON root contains a products array and an explicit nextCursor (null for the final page, otherwise a nonblank string up to 512 characters). The first request uses a null cursor. Each product has id and name, optional description, brand, category, originalQuantity, barcode, productUrl and imageUrl, and an optional price object. Identity is validated by CollectedProduct. Optional metadata is not invented.

Price objects require an explicit boolean complete. Missing or null price, or complete=false, maps to an incomplete state and cannot verify an observation. For complete=true every price field must be present: currency, basis, quantity, quantityUnit, packCount, sellingPrice, regularPrice, loyaltyPrice, unitPrice, unitPriceUnit, depositAmount, availability, promotionDescription, promotionStartAt and promotionEndAt. Null optional values signify confirmed absence, not unobserved values. Currency must be EUR; basis and availability use existing domain enums. Decimal values are JSON numbers, not strings. Quantity uses G, ML, KG, L or PCS; G and ML convert to KG and L. Quantity represents total package quantity; packCount is separate. Unit prices use KG, L or PCS independently. Promotion timestamps use ISO instant strings. Monetary amounts are not rounded; domain precision validation applies. Decimal scales are canonicalized for duplicate comparison.

## Execution

RimiCatalogueSource supplies a page; RimiCatalogueParser validates JSON and creates source records; RimiProductMapper produces CollectedProduct; RimiCollector traverses pages and submits to the existing sink. The collector has caller-supplied positive page and unique-product limits. Repeated cursors, conflicting duplicates and empty nonterminal pages fail traversal. Identical mapped products are deduplicated. Source, sink and interruption failures propagate. Invalid products terminate traversal; previously committed products remain subject to the existing execution status rules. No direct repository writes or live HTTP implementation are included.

## Tests and safeguards

Synthetic fixtures live under test resources. Local loopback HTTP and isolated PostgreSQL Testcontainers exercise the existing HTTP, execution and ingestion infrastructure. Tests cover price changes, unchanged verification, incomplete states, failures and disabled retailer protection. A default-context test verifies that no Rimi collector is registered and the seeded retailer is disabled. Run the full Maven test suite from backend with the wrapper.

## Limitations and next steps

The synthetic contract is unversioned and is not evidence of live source compatibility. Repeated page content with different cursors is bounded by the page limit, not independently rejected. Deduplication retains mapped products in memory up to the configured limit. Source implementations must bound response sizes and network timeouts; the test HTTP source is single-page. Real source discovery, legal/access review, actual source mapping, price semantics and coverage validation are separate work. Do not enable production collection or publish fixture prices.