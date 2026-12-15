package ee.hinnaradar.backend.collection.ingestion;

import ee.hinnaradar.backend.persistence.entity.PriceObservation;
import ee.hinnaradar.backend.persistence.entity.Product;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Compares historical price states without considering
 * observation identity or verification timestamps.
 */
public final class PriceStateComparator {

    private PriceStateComparator() {
    }

    public static boolean sameState(
            PriceObservation previous,
            PriceObservation candidate) {

        Objects.requireNonNull(previous, "previous");
        Objects.requireNonNull(candidate, "candidate");

        return previous.isPartialCoverage() == candidate.isPartialCoverage()
                && Objects.equals(
                        productId(previous.getProductAtObservation()),
                        productId(candidate.getProductAtObservation()))

                && sameAmount(
                        previous.getQuantityAtObservation(),
                        candidate.getQuantityAtObservation())

                && previous.getQuantityUnitAtObservation()
                        == candidate.getQuantityUnitAtObservation()

                && Objects.equals(
                        previous.getPackCountAtObservation(),
                        candidate.getPackCountAtObservation())

                && previous.getPriceBasis()
                        == candidate.getPriceBasis()

                && sameAmount(
                        previous.getSellingPrice(),
                        candidate.getSellingPrice())

                && sameAmount(
                        previous.getRegularPrice(),
                        candidate.getRegularPrice())

                && sameAmount(
                        previous.getLoyaltyPrice(),
                        candidate.getLoyaltyPrice())

                && Objects.equals(
                        previous.getCurrency(),
                        candidate.getCurrency())

                && sameAmount(
                        previous.getUnitPrice(),
                        candidate.getUnitPrice())

                && previous.getUnitPriceUnit()
                        == candidate.getUnitPriceUnit()

                && sameAmount(
                        previous.getDepositAmount(),
                        candidate.getDepositAmount())

                && previous.getAvailabilityStatus()
                        == candidate.getAvailabilityStatus()

                && Objects.equals(
                        previous.getPromotionDescription(),
                        candidate.getPromotionDescription())

                && Objects.equals(
                        previous.getPromotionStartAt(),
                        candidate.getPromotionStartAt())

                && Objects.equals(
                        previous.getPromotionEndAt(),
                        candidate.getPromotionEndAt());
    }

    private static Long productId(Product product) {
        return product == null ? null : product.getId();
    }

    private static boolean sameAmount(
            BigDecimal first, BigDecimal second) {

        if (first == null || second == null) {
            return first == second;
        }

        return first.compareTo(second) == 0;
    }
}
