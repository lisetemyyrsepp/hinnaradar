package ee.hinnaradar.backend.matching.persistence;

import ee.hinnaradar.backend.matching.barcode.ExactGtinMatcher.BarcodeEvidence;
import ee.hinnaradar.backend.matching.barcode.ExactGtinMatcher.Provenance;
import ee.hinnaradar.backend.matching.barcode.GtinValidator;
import ee.hinnaradar.backend.matching.decision.ProductMatchingDecisionEngine;
import ee.hinnaradar.backend.matching.decision.ProductMatchingDecisionEngine.Result;
import ee.hinnaradar.backend.persistence.entity.Product;
import ee.hinnaradar.backend.persistence.entity.RetailerProduct;
import ee.hinnaradar.backend.persistence.enums.IdentifierType;
import ee.hinnaradar.backend.persistence.enums.MatchingStatus;
import ee.hinnaradar.backend.persistence.repository.CollectionRunRepository;
import ee.hinnaradar.backend.persistence.repository.ProductIdentifierRepository;
import ee.hinnaradar.backend.persistence.repository.ProductRepository;
import ee.hinnaradar.backend.persistence.repository.RetailerProductRepository;
import ee.hinnaradar.backend.persistence.repository.RetailerRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Explicit backend operations only; neither ingestion nor scheduling invokes
 * matching. Stored barcodes and identifiers do not establish provenance.
 */
@Service
public class ProductMatchingService {
    private static final int REVIEW_LIMIT = 500;
    private final RetailerProductRepository listings;
    private final ProductRepository products;
    private final ProductIdentifierRepository identifiers;
    private final RetailerRepository retailers;
    private final CollectionRunRepository runs;
    private final EntityManager em;
    private final MatchingProfileMapper mapper = new MatchingProfileMapper();
    private final ProductMatchingDecisionEngine engine = new ProductMatchingDecisionEngine();

    public ProductMatchingService(RetailerProductRepository listings, ProductRepository products,
            ProductIdentifierRepository identifiers, RetailerRepository retailers,
            CollectionRunRepository runs, EntityManager em) {
        this.listings = listings;
        this.products = products;
        this.identifiers = identifiers;
        this.retailers = retailers;
        this.runs = runs;
        this.em = em;
    }

    // A preview never alters matching_status, method, confidence or product_id.
    // If incomplete, even an empty candidate list is not an exhaustive finding.
    public record Review(Result decision, boolean candidateSearchComplete, long activeProducts,
                         int evaluatedProducts, int invalidProfiles) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Review review(long listingId) {
        var listing = listings.findById(listingId).orElseThrow(
                () -> new IllegalArgumentException("Listing not found"));
        var query = mapper.listing(listing, new BarcodeEvidence(
                listing.getOriginalBarcode(), Provenance.UNVERIFIED));
        var page = products.findAllByActiveTrueOrderByNormalizedNameAscIdAsc(
                PageRequest.of(0, REVIEW_LIMIT));
        var candidates = new ArrayList<ProductMatchingDecisionEngine.Candidate>();
        int invalid = 0;
        for (var product : page.getContent()) {
            try {
                // Canonical identifier rows are not verified evidence either.
                candidates.add(mapper.product(product, List.of()));
            } catch (IllegalArgumentException ex) {
                invalid++;
            }
        }
        return new Review(engine.decide(query, candidates), !page.hasNext() && invalid == 0,
                page.getTotalElements(), candidates.size(), invalid);
    }

    /**
     * Trusted internal caller assertion, NOT a method for verifying GTINs.
     * The caller must independently verify global assignment for BOTH the
     * current fixed-package listing and the specified canonical product.
     * Never construct this evidence from a checksum, retailer product code,
     * stored identifier row, or similarity score alone. No public API exposes it.
     */
    public record VerifiedFixedPackageIdentity(long retailerId, long listingId,
                                                long productId, String gtin) {
        public VerifiedFixedPackageIdentity {
            if (retailerId <= 0 || listingId <= 0 || productId <= 0)
                throw new IllegalArgumentException("Invalid identity");
            Objects.requireNonNull(gtin, "verified GTIN");
        }
    }

    public enum AssociationStatus {
        ASSOCIATED, PRESERVED_EXISTING, INACTIVE, COLLECTION_RUNNING,
        EVIDENCE_MISMATCH, NOT_RECOMMENDED
    }
    public record Association(AssociationStatus status, Long associatedProductId, Result decision) {}

    /**
     * Writes only a new corroborated exact match on a pristine unmatched listing.
     * Coordinates with collection ownership's retailer lock so the association
     * cannot change in the middle of a collection run.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Association associateVerified(VerifiedFixedPackageIdentity evidence) {
        Objects.requireNonNull(evidence, "verified evidence");
        var retailer = retailers.findByIdForUpdate(evidence.retailerId()).orElseThrow(
                () -> new IllegalArgumentException("Retailer not found"));
        em.refresh(retailer, LockModeType.PESSIMISTIC_WRITE);
        if (!retailer.isActive()) return skipped(AssociationStatus.INACTIVE);
        // Check before taking listing locks. A running ingestion transaction
        // may already hold a listing lock and need to reference this retailer.
        // Even an expired RUNNING run must first be recovered by ownership.
        if (runs.existsRunningRun(retailer.getId())) return skipped(AssociationStatus.COLLECTION_RUNNING);
        var listing = em.find(RetailerProduct.class, evidence.listingId(), LockModeType.PESSIMISTIC_WRITE);
        if (listing == null) throw new IllegalArgumentException("Listing not found");
        em.refresh(listing, LockModeType.PESSIMISTIC_WRITE);
        if (!retailer.getId().equals(listing.getRetailer().getId()))
            throw new IllegalArgumentException("Listing does not belong to retailer");

        if (listing.getMatchingStatus() != MatchingStatus.UNMATCHED || listing.getProduct() != null
                || listing.getMatchingMethod() != null || listing.getMatchingConfidence() != null) {
            return new Association(AssociationStatus.PRESERVED_EXISTING,
                    listing.getProduct() == null ? null : listing.getProduct().getId(), null);
        }
        if (!listing.isActive()) return skipped(AssociationStatus.INACTIVE);

        var verified = GtinValidator.validate(evidence.gtin());
        var observed = GtinValidator.validate(listing.getOriginalBarcode());
        if (!verified.eligible() || !observed.eligible()
                || !verified.canonicalGtin().equals(observed.canonicalGtin()))
            return skipped(AssociationStatus.EVIDENCE_MISMATCH);

        // Indexed exact lookup; identifier uniqueness is enforced by Flyway V2.
        // Lock and recheck the requested product and identifier before updating.
        var product = em.find(Product.class, evidence.productId(), LockModeType.PESSIMISTIC_READ);
        if (product == null) return skipped(AssociationStatus.EVIDENCE_MISMATCH);
        em.refresh(product, LockModeType.PESSIMISTIC_READ);
        if (!product.isActive()) return skipped(AssociationStatus.INACTIVE);
        var identifier = identifiers.findByIdentifierTypeAndIdentifierValue(
                IdentifierType.GTIN, verified.canonicalGtin()).orElse(null);
        if (identifier == null) return skipped(AssociationStatus.EVIDENCE_MISMATCH);
        em.refresh(identifier, LockModeType.PESSIMISTIC_READ);
        if (!product.getId().equals(identifier.getProduct().getId())
                || identifier.getIdentifierType() != IdentifierType.GTIN
                || !verified.canonicalGtin().equals(identifier.getIdentifierValue()))
            return skipped(AssociationStatus.EVIDENCE_MISMATCH);
        if (product.getBrand() != null) em.refresh(product.getBrand(), LockModeType.PESSIMISTIC_READ);

        // Only this explicit paired verification is passed as verified to the engine.
        var barcode = new BarcodeEvidence(verified.canonicalGtin(), Provenance.VERIFIED_GLOBAL_GTIN);
        var decision = engine.decide(mapper.listing(listing, barcode),
                List.of(mapper.product(product, List.of(barcode))));
        if (decision.outcome() != ProductMatchingDecisionEngine.Outcome.MATCHED
                || !product.getId().equals(decision.productId()))
            return new Association(AssociationStatus.NOT_RECOMMENDED, null, decision);

        listing.updateMatching(MatchingStatus.MATCHED, product,
                decision.method().name(), decision.confidence());
        listings.saveAndFlush(listing);
        return new Association(AssociationStatus.ASSOCIATED, product.getId(), decision);
    }

    private static Association skipped(AssociationStatus status) {
        return new Association(status, null, null);
    }
}
