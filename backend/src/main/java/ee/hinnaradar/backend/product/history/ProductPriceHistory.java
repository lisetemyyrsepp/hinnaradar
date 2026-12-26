package ee.hinnaradar.backend.product.history;

import java.time.Instant;
import java.util.List;

/**
 * One page of actual observations selected by observedAt in [fromInclusive, toExclusive).
 * asOf is database time for resolving and validating the query, not a reconstruction
 * of what the database contained at an earlier historical instant.
 */
public record ProductPriceHistory(
        long productId,
        Long retailerId,
        Instant fromInclusive,
        Instant toExclusive,
        Instant asOf,
        List<HistoricalPriceObservation> items,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean hasNext,
        boolean hasPrevious) {
    public ProductPriceHistory {
        items = List.copyOf(items);
    }
}
