# Retailer data collection feasibility assessment

## 1. Document information

- Project: HinnaRadar
- Roadmap phase: 3.4
- GitHub issue: #25
- Assessment date: 2026-12-11
- Status: Preliminary assessment with conditional candidate selection
- Primary candidate: Rimi
- Alternative candidate: Maxima / Barbora
- Production collection decision: NO-GO pending verification

## 2. Objective

Evaluate Estonian grocery retailers as potential sources of product
and pricing information for HinnaRadar.

The assessment considers technical accessibility, data completeness,
product identification, operational complexity and applicable
collection conditions.

The objective is to select a suitable engineering candidate without
assuming that publicly accessible information is automatically
authorized for automated collection or republication.

## 3. Existing architecture

The assessment builds on:

- Issue #19: Retailer collection framework and execution orchestration.
- Issue #21: Retailer configuration and initial data.
- Issue #23: Shared HTTP client, rate limiting and retry infrastructure.

Existing infrastructure supports:

- Retailer-specific collector implementations.
- Transactional collection ownership and renewable leases.
- Independent collection heartbeat management.
- Shared bounded HTTP requests.
- Per-retailer rate limiting and retry handling.
- Transactional product and price ingestion.
- Historical price observations.
- Structured collection execution results.

All initial retailer collection settings remain disabled.

## 4. Assessment methodology

The assessment distinguishes:

1. Public visibility of product and price information.
2. Technical feasibility of retrieving and parsing that information.
3. Permission and applicable conditions for automated collection.
4. Permission and applicable conditions for republication.
5. Suitability for the existing HinnaRadar domain model.

Evidence is classified as:

- Observed: Information visible in sampled public page content.
- Documented: Information described in retailer documentation.
- Inferred: A proposed interpretation requiring verification.
- Unverified: Insufficient evidence to establish the claim.

Publicly indexed content does not establish that the same information
is available through a direct Java HTTP request.

No automated catalogue downloads, authentication bypasses or
production retailer collection runs were performed.

The URLs in this document identify research sources. They do not
constitute approved collection endpoints.

## 5. Mandatory eligibility gate

A production integration must establish:

- Applicable website and service terms.
- Current robots.txt directives for the intended host and paths.
- An appropriate basis for automated access.
- An appropriate basis for storing and republishing collected data.
- Applicable intellectual property and database rights conditions.
- Acceptable collection scope and request frequency.
- Any geographic, account or sales-channel restrictions.
- Compatibility with responsible technical access practices.

Robots.txt is not itself a grant of legal permission.

A retailer cannot be approved for production collection solely
because it receives a high technical suitability score.

Unresolved access conditions result in a production NO-GO decision.

## 6. Evaluation criteria

| Criterion | Weight |
|---|---:|
| Permitted access and collection conditions | 25 |
| Product data completeness | 20 |
| Price data completeness | 20 |
| Technical accessibility | 15 |
| Product identification quality | 10 |
| Maintainability and reliability | 10 |
| Total | 100 |

Technical criteria use the following ordinal scale:

| Score | Interpretation |
|---|---|
| 0 | No usable evidence or capability established |
| 1 | Very limited evidence |
| 2 | Partial suitability with significant uncertainty |
| 3 | Moderate preliminary suitability |
| 4 | Strong preliminary suitability |
| 5 | Comprehensive suitability verified |

Weighted points are calculated as:

    criterion weight * criterion score / 5

Access permission remains unscored until sufficiently established.

The technical subtotal therefore has a maximum of 75 points.

Scores are qualitative engineering estimates, not measured
production performance or legally authoritative assessments.

## 7. Rimi

### 7.1. Retailer identity

- Retailer code: rimi
- Website: https://www.rimi.ee/
- Online store: https://www.rimi.ee/epood/ee

### 7.2. Preliminary findings

Sampled public catalogue and product pages expose:

- Product names.
- Hierarchical product categories.
- Candidate numeric product identifiers.
- Package quantities.
- Selling prices.
- Regular prices for discounted products.
- Unit prices and associated measurement units.
- Brand and manufacturer information on sampled product pages.
- Promotion validity dates on sampled product pages.

The product URL structure includes a numeric identifier after /p/.

Example candidate identifier:

    925074

The identifier is not assumed to be a GTIN or EAN barcode.

Its uniqueness and stability across catalogue pages, product
updates and repeated collection runs require verification.

Category URLs contain identifiable category codes.

Example category code:

    SH-11-8-37

Indexed category URLs suggest a currentPage pagination parameter.

Pagination semantics, termination and completeness remain unverified.

An e-store sitemap declaration was reported during preliminary
robots.txt research. Its contents and suitability require verification.

### 7.3. Access conditions

Preliminary research identified robots.txt directives restricting
certain account, checkout, search and administrative paths.

The exact directives applicable to a proposed collection endpoint
must be rechecked and recorded before live collection.

No authorized integration API or licensed product feed has been
established.

Automated collection and republication permission remain unresolved.

### 7.4. Outstanding technical questions

- Direct HTTP response format.
- Server-rendered HTML versus JavaScript-dependent content.
- Structured product metadata.
- Stable retailer product identifiers.
- GTIN and EAN availability.
- Product image URLs.
- Deposit amounts.
- Loyalty pricing semantics.
- Availability semantics.
- Pagination completeness.
- Geographic and sales-channel pricing differences.
- Acceptable request frequency.

### 7.5. Research source references

- https://www.rimi.ee/epood/ee
- https://www.rimi.ee/robots.txt
- https://www.rimi.ee/epood/en/terms-and-conditions
- https://www.rimi.ee/epood/ee/tooted/piimatooted-munad-juust/piimad/piim/c/SH-11-8-37
- https://www.rimi.ee/epood/ee/tooted/piimatooted-munad-juust/piimad/piim/taispiim-farmi-3-8-4-2-2l/p/925074

These references originate from preliminary research notes.

Raw response bodies, dated terms snapshots and complete DOM
structures were not retained.

### 7.6. Decision

Primary conditional engineering candidate.

Production collection remains disabled.

## 8. Maxima / Barbora

### 8.1. Retailer identity

- Existing retailer code: maxima
- Existing retailer website: https://www.maxima.ee/
- Investigated online sales channel: https://barbora.ee/

Barbora online prices must not automatically be represented as
prices available in physical Maxima stores.

The retailer identity and sales-channel representation must be
reviewed before implementing this integration.

### 8.2. Preliminary findings

Public catalogue and product information indicates support for:

- Product categories and category identifiers.
- Product names and package quantities.
- Brand information.
- Selling prices.
- Regular prices.
- Unit prices.
- Promotional offers.
- Promotion validity dates.
- Explicit unavailable-product information.

Sampled product URLs use descriptive slugs.

Multiple URL structures were identified for the same named product.

A stable internal retailer product identifier has not been verified.

### 8.3. Outstanding questions

- Stable external product identifiers.
- GTIN availability.
- Direct HTTP response format.
- Pagination and catalogue completeness.
- Current robots.txt directives.
- Applicable collection and republication conditions.
- Online sales-channel identity.
- Location-dependent availability and prices.

### 8.4. Research source references

- https://barbora.ee/
- https://barbora.ee/robots.txt
- https://barbora.ee/info-pages/toodete-jarjestus
- https://barbora.ee/p/p/piim-farmi-2-5-proc-1-l

### 8.5. Decision

Alternative integration candidate.

Production collection remains disabled.

## 9. Selver

### 9.1. Retailer identity

- Retailer code: selver
- Website: https://www.selver.ee/

### 9.2. Preliminary findings

Selver remains a relevant Estonian grocery retailer.

Current catalogue structure and direct technical accessibility
were not sufficiently established during this assessment.

Earlier research reportedly identified restrictions affecting
Selver API access. The exact historical source and current
applicability require verification.

Historical access restrictions must not be treated as proof
of current restrictions.

### 9.3. Research source references

- https://www.selver.ee/
- https://www.selver.ee/robots.txt

### 9.4. Decision

Defer pending further evidence.

Production collection remains disabled.

## 10. Coop

### 10.1. Retailer identity

- Retailer code: coop
- Website: https://www.coop.ee/

### 10.2. Preliminary findings

Sampled promotional information indicates support for:

- Product names.
- Promotional prices.
- Regular prices.
- Loyalty prices.
- Unit prices.

Coop operates through regional cooperatives.

Separate online stores and regional assortments introduce
additional geographic and sales-channel complexity.

A single nationwide catalogue with uniform pricing has not
been established.

The existing MVP domain model does not comprehensively represent
store-specific and regional pricing.

### 10.3. Research source references

- https://www.coop.ee/
- https://www.coop.ee/coopi-e-poed

### 10.4. Decision

Retain as a future integration candidate.

Review regional pricing and retailer identity requirements
before implementation.

Production collection remains disabled.

## 11. Lidl

### 11.1. Retailer identity

- Retailer code: lidl
- Website: https://www.lidl.ee/

### 11.2. Preliminary findings

Promotional product information is a potential data source.

A comprehensive continuously priced grocery catalogue suitable
for the initial HinnaRadar MVP has not been established.

Stable product identifiers, full catalogue coverage and current
automated collection conditions remain unverified.

### 11.3. Research source references

- https://www.lidl.ee/
- https://www.lidl.ee/robots.txt

### 11.4. Decision

Lower investigation priority for the initial integration.

Production collection remains disabled.

## 12. Prisma

### 12.1. Retailer identity

- Retailer code: prisma
- Existing website: https://www.prismamarket.ee/

### 12.2. Preliminary findings

Earlier research reported that:

- Prisma's Estonian online store discontinued operations in 2026.
- Prisma's Estonian stores subsequently joined Coop.
- The Prisma loyalty programme ended in November 2026.

The exact announcement URLs and dated primary-source evidence
must be verified and retained before changing retailer configuration.

### 12.3. Research source references

- https://www.prismamarket.ee/
- https://www.coop.ee/

### 12.4. Decision

Provisionally exclude Prisma as an independent new collector
candidate, subject to confirmation of the reported changes.

Preserve the existing retailer database record.

Do not modify the already applied V6 retailer seed migration.

Any future retailer deactivation must use a separate reviewed
configuration change or migration.

No database changes are introduced by this assessment.

## 13. Comparative technical assessment

| Criterion | Weight | Rimi | Barbora | Coop | Selver | Lidl |
|---|---:|---:|---:|---:|---:|---:|
| Access permission | 25 | U | U | U | U | U |
| Product data | 20 | 4 | 4 | 2 | 2 | 1 |
| Price data | 20 | 4 | 4 | 3 | 2 | 2 |
| Technical accessibility | 15 | 4 | 3 | 2 | 1 | 1 |
| Product identification | 10 | 4 | 2 | 1 | 1 | 1 |
| Maintainability | 10 | 3 | 3 | 2 | 2 | 2 |
| Technical subtotal | 75 | 58 | 51 | 32 | 25 | 21 |

U means unresolved.

Prisma is provisionally excluded from scoring.

No final score out of 100 is assigned because access permission
has not been established for any candidate.

Lower technical scores may reflect missing evidence rather than
confirmed deficiencies.

### 13.1. Interpretation

Rimi has the strongest preliminary combination of product
information, pricing information, candidate product identifiers
and catalogue discovery mechanisms.

Barbora is a credible alternative but introduces additional
product identification and sales-channel identity questions.

Coop introduces regional catalogue complexity.

Selver requires further current access investigation.

Lidl requires further evidence of comprehensive catalogue coverage.

## 14. Selection decision

Decision identifier: RF-001

Selected primary engineering candidate:

    Rimi

Alternative candidate:

    Maxima / Barbora

The decision authorizes planning and synthetic fixture-based
development only.

It does not establish permission for automated live collection.

Production decision:

    NO-GO pending access and technical verification

The selection must be reconsidered if:

- Applicable access conditions cannot be satisfied.
- A suitable authorized data source cannot be established.
- Stable product identifiers are unavailable.
- Catalogue or price information is insufficient.
- Collection requires unsupported access methods.
- Another retailer offers a materially better authorized source.

## 15. Domain model compatibility

The existing ingestion models support:

- Retailer-specific product identifiers.
- Original product names and descriptions.
- Original brands and categories.
- Original quantity and barcode values.
- Product and image URLs.
- Package quantities and normalized units.
- Selling, regular and loyalty prices.
- Unit prices and unit-price measurement units.
- Deposit amounts.
- Availability states.
- Promotion descriptions and validity dates.

Missing optional source fields must remain unknown or null.

A retailer-specific product identifier must not be treated as
a canonical product identifier or GTIN.

Package quantity units and unit-price units must remain independent.

Unknown availability must not be converted into an out-of-stock
state.

Incomplete retrieval must not be treated as evidence that
a product has disappeared from the retailer catalogue.

## 16. Architecture decisions

- Use the existing RetailerCollector contract.
- Use CollectionHttpClient for approved network access.
- Prefer catalogue-first collection where source data permits.
- Retrieve additional product details only when necessary.
- Separate source parsing from domain mapping.
- Keep network operations outside database transactions.
- Preserve ingestion ownership fencing.
- Defer parser dependency selection until the source format
  has been established.
- Keep all production collection settings disabled.

## 17. Assessment limitations

- Research is based on sampled public page content and
  preliminary research notes.
- Raw HTML and structured response formats were not validated.
- No live Java HTTP client compatibility test was performed.
- No catalogue completeness measurement was performed.
- No long-term identifier stability test was performed.
- Current terms and robots directives were not fully archived.
- Collection and republication permission remain unresolved.
- No production throughput or reliability measurements exist.
- Geographic and sales-channel pricing semantics remain unresolved.
- The preliminary Prisma status requires primary-source confirmation.

The assessment is not a legal opinion or a production access approval.

## 18. Next steps

The proposed first integration approach is documented in:

    docs/architecture/rimi-integration-plan.md

Proceed with authorized source verification and fixture-based
development planning.

Do not enable automated production collection until all
mandatory eligibility requirements have been satisfied.
