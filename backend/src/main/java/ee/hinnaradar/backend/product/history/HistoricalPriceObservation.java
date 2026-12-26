package ee.hinnaradar.backend.product.history;

import ee.hinnaradar.backend.persistence.enums.AvailabilityStatus;
import ee.hinnaradar.backend.persistence.enums.CollectionStatus;
import ee.hinnaradar.backend.persistence.enums.PriceBasis;
import ee.hinnaradar.backend.persistence.enums.QuantityUnit;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * An actual stored observation, not an interpolated history point or a live quote.
 * Historical package attributes and optional prices are returned unchanged.
 * Retailer code/name and verification information are metadata at read time.
 */
public record HistoricalPriceObservation(
        long observationId,
        long productIdAtObservation,
        long listingId,
        RetailerSummary retailer,
        BigDecimal quantityAtObservation,
        QuantityUnit quantityUnitAtObservation,
        Integer packCountAtObservation,
        PriceBasis priceBasis,
        BigDecimal sellingPrice,
        BigDecimal regularPrice,
        BigDecimal loyaltyPrice,
        String currency,
        BigDecimal unitPrice,
        QuantityUnit unitPriceUnit,
        BigDecimal depositAmount,
        AvailabilityStatus availability,
        String promotionDescription,
        Instant promotionStartAt,
        Instant promotionEndAt,
        Instant observedAt,
        Instant lastVerifiedAt,
        CollectionStatus observationRunStatus,
        CollectionStatus verificationRunStatus,
        Boolean partialCoverage) {

    public record RetailerSummary(long id, String code, String name) {}
}
