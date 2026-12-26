package ee.hinnaradar.backend.persistence.repository.projection;

import ee.hinnaradar.backend.persistence.enums.AvailabilityStatus;
import ee.hinnaradar.backend.persistence.enums.CollectionStatus;
import ee.hinnaradar.backend.persistence.enums.PriceBasis;
import ee.hinnaradar.backend.persistence.enums.QuantityUnit;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * One recorded observation, selected by its historical canonical identity.
 * Retailer code and name are current display metadata, not historical snapshots.
 * Verification metadata is the latest stored verification at query time,
 * not necessarily within the selected observedAt interval.
 */
public record HistoricalPriceRow(
        Long observationId,
        Long productIdAtObservation,
        Long listingId,
        Long retailerId,
        String retailerCode,
        String retailerName,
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
        Boolean partialCoverage) {}
