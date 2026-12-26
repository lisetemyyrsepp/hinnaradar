package ee.hinnaradar.backend.product.api;

import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import static org.junit.jupiter.api.Assertions.*;

class ProductPriceHistoryParametersTests {
    private ProductPriceHistoryParameters parse(String key, String value) {
        return ProductPriceHistoryParameters.parse(Map.of(key, List.of(value)));
    }

    private void invalid(String key, String value) {
        var ex = assertThrows(ProductApiException.class, () -> parse(key, value));
        assertEquals(HttpStatus.BAD_REQUEST, ex.status());
        assertEquals("INVALID_REQUEST", ex.code());
    }

    @Test void defaultsRemainUnresolvedUntilServiceReadsDatabaseTime() {
        var p = ProductPriceHistoryParameters.parse(Map.of());
        assertNull(p.retailerId());
        assertNull(p.from());
        assertNull(p.to());
        assertEquals(0, p.page());
        assertEquals(20, p.size());
    }

    @Test void acceptsAllFiveParametersAndPreservesExplicitBounds() {
        var p = ProductPriceHistoryParameters.parse(Map.of(
                "retailerId", List.of("42"), "from", List.of("2026-12-01T00:00:00Z"),
                "to", List.of("2026-12-20T12:30:45.123456Z"),
                "page", List.of("2"), "size", List.of("50")));
        assertEquals(Long.valueOf(42L), p.retailerId());
        assertEquals(Instant.parse("2026-12-01T00:00:00Z"), p.from());
        assertEquals(Instant.parse("2026-12-20T12:30:45.123456Z"), p.to());
        assertEquals(2, p.page());
        assertEquals(50, p.size());
    }

    @Test void offsetTimestampsAreNormalizedToUtcIncludingPreviousDay() {
        var p = ProductPriceHistoryParameters.parse(Map.of(
                "from", List.of("2026-12-01T00:30:00+02:00"),
                "to", List.of("2026-12-02T10:00:00-03:30")));
        assertEquals(Instant.parse("2026-11-30T22:30:00Z"), p.from());
        assertEquals(Instant.parse("2026-12-02T13:30:00Z"), p.to());
    }

    @Test void acceptsOneThroughSixFractionalDigits() {
        for (int n = 1; n <= 6; n++) {
            var raw = "2026-12-01T00:00:00." + "1".repeat(n) + "Z";
            assertEquals(Instant.parse(raw), parse("from", raw).from());
        }
    }

    @Test void acceptsOnlySpecifiedBoundaryWithoutInventingOtherBoundary() {
        assertNull(parse("from", "2026-12-01T00:00:00Z").to());
        assertNull(parse("to", "2026-12-20T00:00:00Z").from());
    }

    @Test void acceptsMaximumLongRetailerId() {
        assertEquals(Long.valueOf(Long.MAX_VALUE), parse("retailerId", Long.toString(Long.MAX_VALUE)).retailerId());
    }

    @Test void rejectsInvalidRetailerId() {
        for (String raw : List.of("0", "-1", "+1", "1.5", "x", "", " 1", "1 ",
                "9223372036854775808", "00000000000000000001", "\u0661")) {
            invalid("retailerId", raw);
        }
    }

    @Test void rejectsInvalidPageAndSizeSyntax() {
        for (String raw : List.of("-1", "+1", "1.5", "", " 1", "1 ", "abc", "\u0661")) {
            invalid("page", raw);
            invalid("size", raw);
        }
    }

    @Test void rejectsOverflowAndPageSizeOutsideBounds() {
        invalid("page", "2147483648");
        invalid("size", "2147483648");
        invalid("page", "9223372036854775808");
        invalid("size", "0");
        invalid("size", "101");
    }

    @Test void acceptsMaximumOffsetButRejectsLargerOffsetWithoutOverflow() {
        var valid = ProductPriceHistoryParameters.parse(Map.of("page", List.of("1000"), "size", List.of("100")));
        assertEquals(1000, valid.page());
        assertEquals(100, valid.size());
        for (String page : List.of("1001", "2147483647")) {
            assertThrows(ProductApiException.class, () -> ProductPriceHistoryParameters.parse(
                    Map.of("page", List.of(page), "size", List.of("100"))));
        }
    }

    @Test void rejectsUnsupportedDateFormatsAndExcessPrecision() {
        for (String raw : List.of("", "2026-12-01", "2026-12-01T00:00:00",
                "2026-12-01T00:00Z", "2026-12-01 00:00:00Z", " 2026-12-01T00:00:00Z",
                "2026-12-01T00:00:00.1234567Z", "2026-12-01T00:00:00+0200",
                "2026-12-01T00:00:00+02:00:01", "2026-12-01T00:00:00z")) {
            invalid("from", raw);
            invalid("to", raw);
        }
    }

    @Test void rejectsImpossibleDatesTimesAndOffsetsRatherThanNormalizingThem() {
        for (String raw : List.of("2026-02-29T00:00:00Z", "2026-13-01T00:00:00Z",
                "2026-12-01T24:00:00Z", "2026-12-01T00:59:60Z",
                "2026-12-01T00:00:00+19:00", "2026-12-01T00:00:00+01:60")) {
            invalid("from", raw);
        }
    }

    @Test void rejectsUnknownParametersIncludingAlternateNamesAndCase() {
        for (String key : List.of("start", "end", "sort", "q", "retailer", "From", "asOf",
                "includeInactive", "productId")) {
            invalid(key, "1");
        }
    }

    @Test void rejectsRepeatedParametersEvenWhenValuesAgree() {
        for (String key : List.of("retailerId", "from", "to", "page", "size")) {
            assertThrows(ProductApiException.class, () ->
                    ProductPriceHistoryParameters.parse(Map.of(key, List.of("1", "1"))));
        }
    }

    @Test void rejectsMalformedParameterValueLists() {
        assertThrows(ProductApiException.class, () -> ProductPriceHistoryParameters.parse(Map.of("page", List.of())));
        assertThrows(ProductApiException.class, () ->
                ProductPriceHistoryParameters.parse(Map.of("page", Arrays.asList((String) null))));
        var map = new HashMap<String, List<String>>();
        map.put("size", null);
        assertThrows(ProductApiException.class, () -> ProductPriceHistoryParameters.parse(map));
    }
}
