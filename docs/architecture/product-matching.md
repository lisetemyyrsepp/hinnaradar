# Cross-retailer product matching

## Issue #39

### Architecture

Matching operates on a retailer listing and existing canonical products.
The engine is separate from collection, scheduling and price ingestion.

| Layer | Responsibility |
| --- | --- |
| ProductAttributeNormalizer | Normalize names, explicit brands, quantities and package counts |
| GtinValidator / ExactGtinMatcher | Validate GTIN structure, canonicalize identifiers and find verified exact candidates |
| AttributeCandidateRanker | Rank plausible fixed-package candidates and identify conflicting attributes |
| ProductMatchingDecisionEngine | Decide whether evidence supports an association, ambiguity or review |
| MatchingProfileMapper | Convert persisted listing and canonical product attributes to matching inputs |
| ProductMatchingService | Read-only candidate review and explicitly requested transactional association |

### Product identity and quantity

- Preserve meaningful Estonian characters, variant numbers, fat percentages and other name tokens.
- Normalize supported fixed quantities to KG, L or PCS. Quantity means total package quantity.
- Compare multipack counts separately; do not multiply a stored total by the pack count again.
- Missing, conflicting, ambiguous or invalid quantity evidence must not be interpreted as a known amount.
- Do not infer explicit brand evidence from a product name.
- The database default pack count of one is not independent proof of a declared package count.

### Barcode evidence

GTIN-8, GTIN-12, GTIN-13 and GTIN-14 values are structurally checked and
canonicalized to 14 digits. Restricted or unsupported ranges are
conservatively excluded by the matching validator.

A valid checksum and a stored product identifier do NOT establish
global assignment or prove the identifier belongs to a particular product.
Retailer-specific IDs and variable-weight codes must not be treated as
verified global GTINs.

The decision engine distinguishes verified global GTIN evidence from
unverified, retailer-specific and variable-weight evidence. A caller
must independently verify the identity of both products before
asserting verified evidence.

### Candidate ranking and decisions

The attribute ranking policy uses name similarity (60%), explicit brand
agreement (20%) and package quantity agreement (20%, or 10% for matching
totals without full package-count evidence). Conflicting known brands,
quantities, unsafe quantities and contradictory numeric variants exclude
candidates from attribute ranking. The default name-similarity threshold
is 0.50, the score threshold is 0.45, and the ranker returns at most 20
candidates. Close scores within 0.05 are ambiguous.

Attribute scores are ranking signals, not calibrated probabilities.
Even a perfect attribute score requires review.

Automatic association recommendations require verified matching GTINs,
corroborating product names and equivalent known package quantities,
consistent variant evidence and compatible package counts. One-sided
explicit package-count evidence, conflicting attributes, multiple
verified candidates and unsupported variable-weight products prevent
association. A verified GTIN without a corresponding candidate does
not fall back to attribute matching.

The engine returns MATCHED, UNMATCHED, AMBIGUOUS or REVIEW_REQUIRED.
A MATCHED engine result alone is not a database write.

### Persistence workflow

ProductMatchingService.review(listingId) returns a read-only review of
the first 500 active canonical products in deterministic normalized-name
and ID order. It reports whether the candidate search is complete.
Incomplete searches cannot be interpreted as exhaustive results.
Stored raw barcodes and identifier rows are unverified in this workflow.

ProductMatchingService.associateVerified(evidence) is an internal,
explicit operation. VerifiedFixedPackageIdentity binds the retailer,
listing, canonical product and independently verified GTIN. The
caller must establish current fixed-package identity for both sides.

The service:

- Acquires the retailer lock used by collection ownership and defers
  association if a collection run is RUNNING, including an expired run
  awaiting recovery.
- Locks the listing, validates its retailer, and preserves existing
  links, rejected or ambiguous states, and existing matching annotations.
- Rechecks active status, structural GTIN validity, the listing barcode,
  the unique canonical identifier and its canonical product identity.
- Re-evaluates the matching decision against current stored attributes.
- Writes only a new corroborated MATCHED association using the existing
  product_id, matching_status, matching_method (GTIN) and
  matching_confidence (1.0000) fields. This confidence is a deterministic
  rule indicator, not an estimated probability.
- Leaves unresolved decisions and historical observations unchanged.

The matching transaction uses existing schema constraints and locks.
Repeated calls preserve an established association. No new migration
is required. No canonical products or product identifiers are created
by matching.

A later collection records the now-associated product in a new observation
even when the monetary price is unchanged. Earlier observations retain
their original product context. A future price-comparison API must
check observation identity and freshness before presenting prices;
linking a listing does not retroactively verify its earlier prices.

### Validation

The targeted matching test suite passed on December 22, 2026:
99 tests, 0 failures, 0 errors, 0 skips.

- 18 attribute normalization tests
- 17 GTIN validation and exact matching tests
- 18 candidate ranking tests
- 19 decision policy tests
- 8 persistence profile mapping tests
- 19 PostgreSQL 18 Testcontainers integration tests

Integration tests cover cross-retailer association, unverified barcode
safeguards, preserved manual links and states, ambiguity, inactive and
variable-weight products, quantity and brand conflicts, incomplete
candidate searches, collection coordination, historical price context,
rollback and concurrent association attempts.

Clean full backend regression: 537 tests, 0 failures, 0 errors, 4 expected optional skips (Rimi live/saved sample and Barbora saved-sample tests).

### Scope and remaining limitations

- No collector, scheduler or HTTP controller automatically invokes matching.
- The database does not store GTIN verification provenance or a persistent
  review queue. Trusted paired verification must be supplied by an internal
  caller, and no production verifier is implemented yet.
- No real cross-retailer GTIN assignments have been verified by this work.
  Verified fixture identities are synthetic test assertions only.
- The bounded attribute review is an MVP diagnostic search, not a
  scalable or exhaustive catalogue search. Production candidate retrieval,
  manual review workflow and provenance auditing remain future work.
- Existing links are preserved; automatic reassessment or revocation of
  links on subsequent source attribute changes is not implemented.
- No product creation, product merging, matching scheduler, user-facing
  product search, or price-comparison API is introduced here.
- Retailer data access and reuse eligibility remain unresolved separately.

The matching engine and its explicitly requested persistence workflow
are validated for the tested synthetic cases, not approved for unattended
production matching.
