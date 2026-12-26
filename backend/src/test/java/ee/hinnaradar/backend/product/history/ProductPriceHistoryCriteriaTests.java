package ee.hinnaradar.backend.product.history;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class ProductPriceHistoryCriteriaTests {

    private static final Instant NOW = Instant.parse("2026-12-26T14:00:00.123456Z");

    private ProductPriceHistoryCriteria criteria(Instant from, Instant to) {
        return new ProductPriceHistoryCriteria(42L, null, from, to, 0, 20, NOW);
    }

    @Test void defaultsToPreviousThirtyElapsedDays() {
        var c = new ProductPriceHistoryCriteria(42L, null, null, null,
                ProductPriceHistoryCriteria.DEFAULT_PAGE,
                ProductPriceHistoryCriteria.DEFAULT_SIZE, NOW);
        assertEquals(42L, c.productId());
        assertNull(c.retailerId());
        assertEquals(0L, c.retailerFilter());
        assertEquals(NOW.minus(Duration.ofDays(30)), c.fromInclusive());
        assertEquals(NOW, c.toExclusive());
        assertEquals(NOW, c.asOf());
        assertEquals(0, c.page());
        assertEquals(20, c.size());
    }

    @Test void explicitEndAnchorsDefaultStart() {
        var end = NOW.minus(Duration.ofDays(45));
        var c = criteria(null, end);
        assertEquals(end.minus(Duration.ofDays(30)), c.fromInclusive());
        assertEquals(end, c.toExclusive());
    }

    @Test void explicitStartUsesDatabaseTimeForMissingEnd() {
        var start = NOW.minus(Duration.ofDays(50));
        var c = criteria(start, null);
        assertEquals(start, c.fromInclusive());
        assertEquals(NOW, c.toExclusive());
    }

    @Test void explicitRangeIsPreservedWithoutCalendarOrTimezoneRounding() {
        var start = Instant.parse("2026-10-24T12:34:56.123456Z");
        var end = Instant.parse("2026-10-25T12:34:56.123457Z");
        var c = criteria(start, end);
        assertEquals(start, c.fromInclusive());
        assertEquals(end, c.toExclusive());
        assertEquals(Duration.ofDays(1).plusNanos(1000), Duration.between(c.fromInclusive(), c.toExclusive()));
    }

    @Test void supportsPositiveRetailerIdAndPage() {
        var c = new ProductPriceHistoryCriteria(42L, 7L, null, null, 2, 50, NOW);
        assertEquals(Long.valueOf(7L), c.retailerId());
        assertEquals(7L, c.retailerFilter());
        assertEquals(2, c.page());
        assertEquals(50, c.size());
    }

    @Test void acceptsLargestPositiveIds() {
        var c = new ProductPriceHistoryCriteria(Long.MAX_VALUE, Long.MAX_VALUE,
                null, null, 0, 20, NOW);
        assertEquals(Long.MAX_VALUE, c.productId());
        assertEquals(Long.MAX_VALUE, c.retailerFilter());
    }

    @Test void rejectsZeroAndNegativeProductIds() {
        assertThrows(IllegalArgumentException.class,
                () -> new ProductPriceHistoryCriteria(0L, null, null, null, 0, 20, NOW));
        assertThrows(IllegalArgumentException.class,
                () -> new ProductPriceHistoryCriteria(-1L, null, null, null, 0, 20, NOW));
    }

    @Test void rejectsZeroAndNegativeRetailerIds() {
        assertThrows(IllegalArgumentException.class,
                () -> new ProductPriceHistoryCriteria(42L, 0L, null, null, 0, 20, NOW));
        assertThrows(IllegalArgumentException.class,
                () -> new ProductPriceHistoryCriteria(42L, -1L, null, null, 0, 20, NOW));
    }

    @Test void rejectsNegativePage() {
        assertThrows(IllegalArgumentException.class,
                () -> new ProductPriceHistoryCriteria(42L, null, null, null, -1, 20, NOW));
    }

    @Test void rejectsZeroNegativeAndOversizePageSize() {
        for (int size : new int[]{0, -1, 101, Integer.MAX_VALUE}) {
            assertThrows(IllegalArgumentException.class,
                    () -> new ProductPriceHistoryCriteria(42L, null, null, null, 0, size, NOW));
        }
    }

    @Test void acceptsMinimumPageSize() {
        var c = new ProductPriceHistoryCriteria(42L, null, null, null, 0, 1, NOW);
        assertEquals(1, c.size());
    }

    @Test void acceptsMaximumPageSizeAndOffset() {
        var c = new ProductPriceHistoryCriteria(42L, null, null, null, 1000, 100, NOW);
        assertEquals(1000, c.page());
        assertEquals(100, c.size());
    }

    @Test void rejectsOffsetsAboveLimit() {
        assertThrows(IllegalArgumentException.class,
                () -> new ProductPriceHistoryCriteria(42L, null, null, null, 1001, 100, NOW));
        assertThrows(IllegalArgumentException.class,
                () -> new ProductPriceHistoryCriteria(42L, null, null, null, 100001, 1, NOW));
    }

    @Test void protectsPaginationAgainstIntegerOverflow() {
        assertThrows(IllegalArgumentException.class,
                () -> new ProductPriceHistoryCriteria(42L, null, null, null, Integer.MAX_VALUE, 100, NOW));
    }

    @Test void rejectsMissingDatabaseTime() {
        assertThrows(IllegalArgumentException.class,
                () -> new ProductPriceHistoryCriteria(42L, null, null, null, 0, 20, null));
    }

    @Test void databaseTimeIsTruncatedToMicrosecondsRatherThanRoundedForward() {
        var c = new ProductPriceHistoryCriteria(42L, null, null, null, 0, 20, NOW.plusNanos(999));
        assertEquals(NOW, c.asOf());
        assertEquals(NOW, c.toExclusive());
    }

    @Test void acceptsRangeEndingAtDatabaseTime() {
        var c = criteria(NOW.minusSeconds(1), NOW);
        assertEquals(NOW, c.toExclusive());
    }

    @Test void rejectsFutureEnd() {
        assertThrows(IllegalArgumentException.class,
                () -> criteria(NOW.minusSeconds(1), NOW.plusNanos(1000)));
        assertThrows(IllegalArgumentException.class,
                () -> criteria(null, NOW.plusSeconds(1)));
    }

    @Test void rejectsFutureStartEvenWithDefaultEnd() {
        assertThrows(IllegalArgumentException.class, () -> criteria(NOW.plusSeconds(1), null));
    }

    @Test void rejectsEmptyAndReversedRanges() {
        assertThrows(IllegalArgumentException.class, () -> criteria(NOW, NOW));
        assertThrows(IllegalArgumentException.class,
                () -> criteria(NOW.minusSeconds(1), NOW.minusSeconds(2)));
    }

    @Test void acceptsOneMicrosecondRange() {
        var c = criteria(NOW.minusNanos(1000), NOW);
        assertEquals(Duration.ofNanos(1000), Duration.between(c.fromInclusive(), c.toExclusive()));
    }

    @Test void acceptsExactlyMaximumRange() {
        var c = criteria(NOW.minus(Duration.ofDays(366)), NOW);
        assertEquals(ProductPriceHistoryCriteria.MAX_WINDOW, Duration.between(c.fromInclusive(), c.toExclusive()));
    }

    @Test void rejectsRangeJustBeyondMaximum() {
        var from = NOW.minus(Duration.ofDays(366)).minusNanos(1000);
        assertThrows(IllegalArgumentException.class, () -> criteria(from, NOW));
        assertThrows(IllegalArgumentException.class, () -> criteria(from, null));
    }

    @Test void rejectsSubMicrosecondStart() {
        assertThrows(IllegalArgumentException.class, () -> criteria(NOW.minusSeconds(1).plusNanos(1), NOW));
    }

    @Test void rejectsSubMicrosecondEnd() {
        assertThrows(IllegalArgumentException.class, () -> criteria(NOW.minusSeconds(2), NOW.minusNanos(1)));
    }

    @Test void disallowsExtremeTimestampsBeforeDateArithmetic() {
        assertThrows(IllegalArgumentException.class, () -> criteria(null, Instant.MIN));
        assertThrows(IllegalArgumentException.class, () -> criteria(null, Instant.MAX));
        assertThrows(IllegalArgumentException.class, () -> criteria(Instant.MIN, NOW));
        assertThrows(IllegalArgumentException.class,
                () -> new ProductPriceHistoryCriteria(42L, null, null, null, 0, 20, Instant.MAX));
    }

    @Test void supportsEarliestValidUtcYearWithExplicitRange() {
        var start = Instant.parse("0001-01-01T00:00:00Z");
        var c = criteria(start, start.plusSeconds(1));
        assertEquals(start, c.fromInclusive());
    }

    @Test void rejectsDefaultWindowExtendingBeforeEarliestValidYear() {
        var end = Instant.parse("0001-01-02T00:00:00Z");
        assertThrows(IllegalArgumentException.class, () -> criteria(null, end));
    }

    @Test void supportsLatestValidUtcYearWithExplicitRange() {
        var end = Instant.parse("9999-12-31T23:59:59.999999Z");
        var c = new ProductPriceHistoryCriteria(42L, null, end.minusSeconds(1), end, 0, 20, end);
        assertEquals(end, c.toExclusive());
    }
}
