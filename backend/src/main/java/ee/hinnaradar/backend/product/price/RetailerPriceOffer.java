package ee.hinnaradar.backend.product.price;

import ee.hinnaradar.backend.product.price.PriceComparisonPolicy.Freshness;
import ee.hinnaradar.backend.product.price.PriceComparisonPolicy.Reason;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * One currently matched listing, not a deduplicated retailer or a live quote.
 * Only comparableSellingPrice participates in price ordering.
 */
public record RetailerPriceOffer(
        long listingId,
        RetailerSummary retailer,
        String productUrl,
        Instant listingLastSeenAt,
        Instant observedAt,
        Instant lastVerifiedAt,
        Freshness freshness,
        boolean comparable,
        BigDecimal comparableSellingPrice,
        List<Reason> reasons,
        ObservedRetailerPrice observedPrice) {

    public RetailerPriceOffer {
        Objects.requireNonNull(retailer, "retailer");
        Objects.requireNonNull(freshness, "freshness");
        reasons = List.copyOf(reasons);
    }

    public record RetailerSummary(long id, String code, String name) {}
}
