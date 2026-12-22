package ee.hinnaradar.backend.product.price;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Complete, bounded comparison of active matched listings for a product. */
public record ProductPriceComparison(
        long productId,
        Instant asOf,
        long maxAgeSeconds,
        String currency,
        long totalListings,
        long comparableOfferCount,
        BigDecimal lowestComparableSellingPrice,
        List<RetailerPriceOffer> offers) {
    public ProductPriceComparison {
        offers = List.copyOf(offers);
    }
}
