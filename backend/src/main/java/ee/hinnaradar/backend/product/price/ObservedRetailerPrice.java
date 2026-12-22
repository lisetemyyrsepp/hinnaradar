package ee.hinnaradar.backend.product.price;

import ee.hinnaradar.backend.persistence.enums.AvailabilityStatus;
import ee.hinnaradar.backend.persistence.enums.PriceBasis;
import ee.hinnaradar.backend.persistence.enums.QuantityUnit;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * Stored state at the most recent observation, not an assertion of a live
 * checkout price or stock status. Null remains unknown; fields are never
 * substituted for one another. Only exposed for matching historical identity.
 */
public record ObservedRetailerPrice(
        BigDecimal quantity,
        QuantityUnit quantityUnit,
        Integer packCount,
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
        Boolean partialCoverage) {}
