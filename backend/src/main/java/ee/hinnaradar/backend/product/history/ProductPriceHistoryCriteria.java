package ee.hinnaradar.backend.product.history;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Resolved, bounded history selection. Date filtering is based on observedAt,
 * never lastVerifiedAt. The caller supplies one authoritative database time.
 * Both boundaries use UTC instants at PostgreSQL microsecond precision.
 */
public record ProductPriceHistoryCriteria(
        long productId,
        Long retailerId,
        Instant fromInclusive,
        Instant toExclusive,
        int page,
        int size,
        Instant asOf) {

    public static final Duration DEFAULT_WINDOW = Duration.ofDays(30);
    public static final Duration MAX_WINDOW = Duration.ofDays(366);
    public static final int DEFAULT_PAGE = 0;
    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 100;
    public static final long MAX_OFFSET = 100_000;

    // Keep API timestamps within the common four-digit UTC year range.
    private static final Instant MIN_TIMESTAMP = Instant.parse("0001-01-01T00:00:00Z");
    private static final Instant MAX_TIMESTAMP = Instant.parse("9999-12-31T23:59:59.999999Z");

    public ProductPriceHistoryCriteria {
        if (productId <= 0)
            throw new PriceHistoryValidationException("productId must be positive");
        if (retailerId != null && retailerId <= 0)
            throw new PriceHistoryValidationException("retailerId must be positive");
        if (page < 0)
            throw new PriceHistoryValidationException("page must be non-negative");
        if (size < 1 || size > MAX_SIZE)
            throw new PriceHistoryValidationException("size must be between 1 and 100");
        if ((long) page * size > MAX_OFFSET)
            throw new PriceHistoryValidationException("Pagination offset must not exceed 100000");
        if (asOf == null)
            throw new IllegalArgumentException("asOf is required");

        asOf = asOf.truncatedTo(ChronoUnit.MICROS);
        if (asOf.isBefore(MIN_TIMESTAMP) || asOf.isAfter(MAX_TIMESTAMP))
            throw new IllegalArgumentException("asOf must be within UTC years 0001 to 9999");

        // A missing end is the current database time; a missing start is
        // thirty elapsed days before the resolved end, not a calendar month.
        if (toExclusive == null) toExclusive = asOf;
        validateTimestamp(toExclusive, "to");
        if (fromInclusive == null) fromInclusive = toExclusive.minus(DEFAULT_WINDOW);
        validateTimestamp(fromInclusive, "from");

        if (toExclusive.isAfter(asOf))
            throw new PriceHistoryValidationException("to must not be in the future");
        if (!fromInclusive.isBefore(toExclusive))
            throw new PriceHistoryValidationException("from must be before to");
        if (Duration.between(fromInclusive, toExclusive).compareTo(MAX_WINDOW) > 0)
            throw new PriceHistoryValidationException("History range must not exceed 366 days");
    }

    private static void validateTimestamp(Instant timestamp, String name) {
        if (timestamp.isBefore(MIN_TIMESTAMP) || timestamp.isAfter(MAX_TIMESTAMP))
            throw new PriceHistoryValidationException(name + " must be within UTC years 0001 to 9999");
        if (timestamp.getNano() % 1000 != 0)
            throw new PriceHistoryValidationException(name + " must have at most microsecond precision");
    }

    /** Internal repository sentinel. A supplied retailer ID must be positive. */
    public long retailerFilter() {
        return retailerId == null ? 0L : retailerId;
    }
}
