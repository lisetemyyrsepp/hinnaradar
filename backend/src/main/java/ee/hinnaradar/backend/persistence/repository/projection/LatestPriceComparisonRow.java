package ee.hinnaradar.backend.persistence.repository.projection;

import ee.hinnaradar.backend.persistence.enums.AvailabilityStatus;
import ee.hinnaradar.backend.persistence.enums.CollectionStatus;
import ee.hinnaradar.backend.persistence.enums.PriceBasis;
import ee.hinnaradar.backend.persistence.enums.QuantityUnit;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * Read-only database projection; one row per currently matched active listing.
 * A null observationId means no observation exists. All observation fields
 * are nullable for that case, including the coverage flag.
 * Historical identifiers and verification status are internal policy inputs.
 */
public record LatestPriceComparisonRow(
        Long listingId,
        Long retailerId,
        String retailerCode,
        String retailerName,
        String productUrl,
        Instant listingLastSeenAt,
        Long observationId,
        Long productIdAtObservation,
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
        CollectionStatus verificationRunStatus,
        Boolean partialCoverage) {}
