package ee.hinnaradar.backend.product.api;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import static org.junit.jupiter.api.Assertions.*;

class ProductSearchParametersTests {
    private void invalid(Map<String, List<String>> params) {
        var e = assertThrows(ProductApiException.class, () -> ProductSearchParameters.parse(params));
        assertEquals(HttpStatus.BAD_REQUEST, e.status());
        assertEquals("INVALID_REQUEST", e.code());
    }

    @Test void defaultsOnlyApplyWhenParametersAreAbsent() {
        var c = ProductSearchParameters.parse(Map.of());
        assertEquals("", c.q());
        assertNull(c.brandId());
        assertNull(c.categoryId());
        assertEquals(0, c.page());
        assertEquals(20, c.size());
    }

    @Test void parsesAllSupportedParameters() {
        var c = ProductSearchParameters.parse(Map.of(
                "q", List.of("  täISPIIM 2,5%  "), "brandId", List.of("11"),
                "categoryId", List.of("22"), "page", List.of("2"), "size", List.of("50")));
        assertEquals("täISPIIM 2,5%", c.q());
        assertEquals(Long.valueOf(11), c.brandId());
        assertEquals(Long.valueOf(22), c.categoryId());
        assertEquals(2, c.page());
        assertEquals(50, c.size());
    }

    @Test void blankTextRemainsValid() {
        assertEquals("", ProductSearchParameters.parse(Map.of("q", List.of("  "))).q());
    }

    @Test void unknownAndRepeatedParametersAreRejected() {
        invalid(Map.of("sort", List.of("name")));
        invalid(Map.of("q", List.of("a", "b")));
        invalid(Map.of("page", List.of("0", "1")));
        invalid(Map.of("size", List.of("20", "20")));
    }

    @Test void blankNumericsAreNotDefaults() {
        for (String key : List.of("page", "size", "brandId", "categoryId")) {
            invalid(Map.of(key, List.of("")));
            invalid(Map.of(key, List.of(" ")));
        }
    }

    @Test void malformedNumericInputsAreRejected() {
        for (String v : List.of("-1", "+1", "1.0", "1e2", "1 2", "1,2", "١", "abc", " 1")) {
            invalid(Map.of("page", List.of(v)));
        }
    }

    @Test void idsMustBePositiveAndFitLong() {
        invalid(Map.of("brandId", List.of("0")));
        invalid(Map.of("categoryId", List.of("9223372036854775808")));
        var c = ProductSearchParameters.parse(Map.of("brandId", List.of("9223372036854775807")));
        assertEquals(Long.valueOf(Long.MAX_VALUE), c.brandId());
    }

    @Test void pageSizeAndOffsetAreBounded() {
        invalid(Map.of("size", List.of("0")));
        invalid(Map.of("size", List.of("101")));
        invalid(Map.of("page", List.of("2147483648")));
        invalid(Map.of("page", List.of("1001"), "size", List.of("100")));
        var c = ProductSearchParameters.parse(Map.of("page", List.of("1000"), "size", List.of("100")));
        assertEquals(1000, c.page());
    }

    @Test void invalidTextUsesSafeValidationError() {
        invalid(Map.of("q", List.of("x".repeat(201))));
        invalid(Map.of("q", List.of("piim\n")));
    }

    @Test void productIdsMustBePositiveLongValues() {
        assertEquals(1L, ProductSearchParameters.productId("1"));
        assertEquals(Long.MAX_VALUE, ProductSearchParameters.productId("9223372036854775807"));
        for (String raw : List.of("0", "-1", "abc", "1.5", "9223372036854775808")) {
            var e = assertThrows(ProductApiException.class, () -> ProductSearchParameters.productId(raw));
            assertEquals(HttpStatus.BAD_REQUEST, e.status());
        }
    }
}
