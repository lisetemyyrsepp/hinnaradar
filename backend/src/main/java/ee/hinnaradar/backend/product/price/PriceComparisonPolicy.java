package ee.hinnaradar.backend.product.price;

import ee.hinnaradar.backend.persistence.enums.AvailabilityStatus;
import ee.hinnaradar.backend.persistence.enums.CollectionStatus;
import ee.hinnaradar.backend.persistence.enums.PriceBasis;
import ee.hinnaradar.backend.persistence.enums.QuantityUnit;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Pure policy for ranking the latest observed ordinary package selling price.
 * A caller must first select the latest observation of an active matched
 * listing at an active retailer, without filtering away newer adverse rows.
 * This class never substitutes prices or estimates unknown data.
 */
public final class PriceComparisonPolicy {
    public static final Duration DEFAULT_MAX_AGE = Duration.ofHours(24);
    public static final Duration MAX_ALLOWED_AGE = Duration.ofDays(30);

    public enum Freshness {
        FRESH, STALE, UNKNOWN
    }

    /** Stable machine-readable exclusions. Several may apply to one offer. */
    public enum Reason {
        NO_OBSERVATION,
        IDENTITY_UNCONFIRMED,
        IDENTITY_MISMATCH,
        VARIABLE_WEIGHT,
        PACKAGE_CONTEXT_UNKNOWN,
        PACKAGE_CONTEXT_MISMATCH,
        UNSUPPORTED_PRICE_BASIS,
        UNSUPPORTED_CURRENCY,
        MISSING_SELLING_PRICE,
        INVALID_SELLING_PRICE,
        UNAVAILABLE,
        AVAILABILITY_UNKNOWN,
        INVALID_TIMESTAMPS,
        STALE,
        LATER_SEEN_WITHOUT_PRICE_VERIFICATION,
        VERIFICATION_RUN_NOT_SUCCESSFUL,
        PROMOTION_TERMS_UNCONFIRMED
    }

    public record CanonicalPackage(long productId, BigDecimal quantity, QuantityUnit quantityUnit,
                                   int packCount, boolean variableWeight) {
        public CanonicalPackage {
            if (productId <= 0) throw new IllegalArgumentException("Product ID must be positive");
        }
    }

    /** The historical price context, not the current retailer-product metadata. */
    public record Evidence(
            Long productIdAtObservation,
            BigDecimal quantity,
            QuantityUnit quantityUnit,
            Integer packCount,
            PriceBasis priceBasis,
            BigDecimal sellingPrice,
            String currency,
            AvailabilityStatus availability,
            Instant observedAt,
            Instant lastVerifiedAt,
            CollectionStatus verificationRunStatus,
            String promotionDescription,
            Instant promotionStartAt,
            Instant promotionEndAt,
            boolean partialCoverage) {}

    public record Decision(Freshness freshness, List<Reason> reasons) {
        public Decision {
            Objects.requireNonNull(freshness, "freshness");
            reasons = List.copyOf(reasons);
        }
        public boolean comparable() {
            return freshness == Freshness.FRESH && reasons.isEmpty();
        }
    }

    private final Duration maxAge;

    public PriceComparisonPolicy(Duration maxAge) {
        this.maxAge = Objects.requireNonNull(maxAge, "maxAge");
        if (maxAge.isZero() || maxAge.isNegative() || maxAge.compareTo(MAX_ALLOWED_AGE) > 0) {
            throw new IllegalArgumentException("Price maximum age must be positive and at most 30 days");
        }
    }

    public Duration maxAge() { return maxAge; }

    /**
     * Evaluate at a single authoritative time shared by all offers.
     * Freshness uses lastVerifiedAt, not observedAt, with an exclusive
     * lower boundary: an observation exactly maxAge old is stale.
     * A later listing sighting without a price verification invalidates
     * previous price eligibility even within the freshness window.
     */
    public Decision evaluate(CanonicalPackage product, Evidence observation,
                             Instant listingLastSeenAt, Instant now) {
        Objects.requireNonNull(product, "product");
        Objects.requireNonNull(now, "now");
        if (observation == null) {
            return new Decision(Freshness.UNKNOWN, List.of(Reason.NO_OBSERVATION));
        }

        List<Reason> reasons = new ArrayList<>();
        if (observation.productIdAtObservation() == null) {
            reasons.add(Reason.IDENTITY_UNCONFIRMED);
        } else if (observation.productIdAtObservation() != product.productId()) {
            reasons.add(Reason.IDENTITY_MISMATCH);
        }

        if (product.variableWeight()) reasons.add(Reason.VARIABLE_WEIGHT);
        if (!knownPackage(product.quantity(), product.quantityUnit(), product.packCount())
                || !knownPackage(observation.quantity(), observation.quantityUnit(), observation.packCount())) {
            reasons.add(Reason.PACKAGE_CONTEXT_UNKNOWN);
        } else if (product.quantity().compareTo(observation.quantity()) != 0
                || product.quantityUnit() != observation.quantityUnit()
                || product.packCount() != observation.packCount()) {
            reasons.add(Reason.PACKAGE_CONTEXT_MISMATCH);
        }

        // Do not mix per-kg, per-litre, per-piece or unknown bases with
        // package prices. Do not derive a package price from unit prices.
        if (observation.priceBasis() != PriceBasis.PACKAGE) reasons.add(Reason.UNSUPPORTED_PRICE_BASIS);
        if (!"EUR".equals(observation.currency())) reasons.add(Reason.UNSUPPORTED_CURRENCY);
        if (observation.sellingPrice() == null) reasons.add(Reason.MISSING_SELLING_PRICE);
        else if (observation.sellingPrice().signum() < 0) reasons.add(Reason.INVALID_SELLING_PRICE);

        if (observation.availability() == AvailabilityStatus.OUT_OF_STOCK
                || observation.availability() == AvailabilityStatus.UNAVAILABLE) {
            reasons.add(Reason.UNAVAILABLE);
        } else if (observation.availability() != AvailabilityStatus.IN_STOCK) {
            reasons.add(Reason.AVAILABILITY_UNKNOWN);
        }

        Freshness freshness;
        if (observation.observedAt() == null || observation.lastVerifiedAt() == null
                || listingLastSeenAt == null
                || observation.lastVerifiedAt().isBefore(observation.observedAt())
                || observation.lastVerifiedAt().isAfter(now)
                || listingLastSeenAt.isAfter(now)) {
            freshness = Freshness.UNKNOWN;
            reasons.add(Reason.INVALID_TIMESTAMPS);
        } else if (!observation.lastVerifiedAt().isAfter(now.minus(maxAge))) {
            freshness = Freshness.STALE;
            reasons.add(Reason.STALE);
        } else {
            freshness = Freshness.FRESH;
        }
        if (listingLastSeenAt != null && observation.lastVerifiedAt() != null
                && listingLastSeenAt.isAfter(observation.lastVerifiedAt())) {
            reasons.add(Reason.LATER_SEEN_WITHOUT_PRICE_VERIFICATION);
        }
        if (observation.verificationRunStatus() != CollectionStatus.SUCCESS
                && observation.verificationRunStatus() != CollectionStatus.PARTIAL_SUCCESS) {
            reasons.add(Reason.VERIFICATION_RUN_NOT_SUCCESSFUL);
        }

        // Free-form descriptions and promotional dates do not establish
        // that any customer can obtain the selling price unconditionally.
        if ((observation.promotionDescription() != null
                && !observation.promotionDescription().isBlank())
                || observation.promotionStartAt() != null
                || observation.promotionEndAt() != null) {
            reasons.add(Reason.PROMOTION_TERMS_UNCONFIRMED);
        }

        // Partial coverage alone is not an exclusion: collectors may know
        // an ordinary price while deposit, loyalty and other optional
        // attributes remain unknown. It must remain visible in the API.
        return new Decision(freshness, reasons);
    }

    private static boolean knownPackage(BigDecimal quantity, QuantityUnit unit, Integer count) {
        return quantity != null && quantity.signum() > 0 && unit != null
                && count != null && count > 0;
    }
}
