package ee.hinnaradar.backend.collection.ingestion;

import ee.hinnaradar.backend.persistence.enums.AvailabilityStatus;
import ee.hinnaradar.backend.persistence.enums.PriceBasis;
import ee.hinnaradar.backend.persistence.enums.QuantityUnit;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * Price state supplied by a retailer integration.
 *
 * A complete state explicitly confirms all tracked attributes.
 * Null optional values in a complete state represent confirmed
 * absence, not missing source information.
 *
 * Incomplete states must never refresh price verification.
 */
public record CollectedPriceState(
        boolean complete,
        PriceBasis priceBasis,
        BigDecimal quantity,
        QuantityUnit quantityUnit,
        Integer packCount,
        BigDecimal sellingPrice,
        BigDecimal regularPrice,
        BigDecimal loyaltyPrice,
        BigDecimal unitPrice,
        QuantityUnit unitPriceUnit,
        BigDecimal depositAmount,
        AvailabilityStatus availabilityStatus,
        String promotionDescription,
        Instant promotionStartAt,
        Instant promotionEndAt, boolean partialCoverage) {

    public CollectedPriceState(        boolean complete,
        PriceBasis priceBasis,
        BigDecimal quantity,
        QuantityUnit quantityUnit,
        Integer packCount,
        BigDecimal sellingPrice,
        BigDecimal regularPrice,
        BigDecimal loyaltyPrice,
        BigDecimal unitPrice,
        QuantityUnit unitPriceUnit,
        BigDecimal depositAmount,
        AvailabilityStatus availabilityStatus,
        String promotionDescription,
        Instant promotionStartAt,
        Instant promotionEndAt) {
        this(complete, priceBasis, quantity, quantityUnit, packCount, sellingPrice, regularPrice, loyaltyPrice, unitPrice, unitPriceUnit, depositAmount, availabilityStatus, promotionDescription, promotionStartAt, promotionEndAt, false);
    }

    public boolean persistable() { return complete || partialCoverage; }

    public CollectedPriceState {
        if (complete && partialCoverage) throw new IllegalArgumentException("Conflicting coverage");
        if (partialCoverage && sellingPrice == null && availabilityStatus != AvailabilityStatus.UNAVAILABLE) throw new IllegalArgumentException("No reliable price or unavailability");
        if (complete || partialCoverage) {
            Objects.requireNonNull(priceBasis, "priceBasis");
            Objects.requireNonNull(
                    availabilityStatus, "availabilityStatus");

            if ((quantity == null) != (quantityUnit == null)) {
                throw new IllegalArgumentException(
                        "Quantity and unit must be supplied together");
            }

            if (quantity != null && quantity.signum() <= 0) {
                throw new IllegalArgumentException(
                        "Quantity must be positive");
            }

            if (packCount != null && packCount <= 0) {
                throw new IllegalArgumentException(
                        "Pack count must be positive");
            }

            if ((unitPrice == null) != (unitPriceUnit == null)) {
                throw new IllegalArgumentException(
                        "Unit price and unit must be supplied together");
            }

            validateAmount(quantity, "quantity");
            validateAmount(sellingPrice, "sellingPrice");
            validateAmount(regularPrice, "regularPrice");
            validateAmount(loyaltyPrice, "loyaltyPrice");
            validateAmount(unitPrice, "unitPrice");
            validateAmount(depositAmount, "depositAmount");

            promotionStartAt = normalizeTime(promotionStartAt);
            promotionEndAt = normalizeTime(promotionEndAt);

            if (promotionStartAt != null
                    && promotionEndAt != null
                    && !promotionEndAt.isAfter(promotionStartAt)) {
                throw new IllegalArgumentException(
                        "Promotion end must follow promotion start");
            }
        }
    }

    public static CollectedPriceState incomplete() {
        return new CollectedPriceState(
                false,
                null, null, null, null,
                null, null, null, null, null,
                null, null, null, null, null);
    }

    private static void validateAmount(
            BigDecimal value, String field) {

        if (value == null) {
            return;
        }

        BigDecimal normalized = value.stripTrailingZeros();

        if (value.signum() < 0
                || normalized.scale() > 4
                || (long) normalized.precision()
                        - normalized.scale() > 8) {
            throw new IllegalArgumentException(
                    field + " must fit non-negative NUMERIC(12,4)");
        }
    }

    private static Instant normalizeTime(Instant value) {
        return value == null
                ? null
                : value.truncatedTo(ChronoUnit.MICROS);
    }
}
