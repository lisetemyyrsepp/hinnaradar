package ee.hinnaradar.backend.product.api;

import ee.hinnaradar.backend.product.search.ProductSearchCriteria;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Strict parsing at the HTTP boundary; the service receives only validated criteria. */
final class ProductSearchParameters {
    private static final Set<String> ALLOWED = Set.of("q", "brandId", "categoryId", "page", "size");

    private ProductSearchParameters() {}

    static ProductSearchCriteria parse(Map<String, List<String>> params) {
        for (var entry : params.entrySet()) {
            if (!ALLOWED.contains(entry.getKey()))
                throw ProductApiException.invalid("Unknown search parameter");
            if (entry.getValue() == null || entry.getValue().size() != 1
                    || entry.getValue().getFirst() == null)
                throw ProductApiException.invalid("Each search parameter must be supplied at most once");
        }
        try {
            return new ProductSearchCriteria(
                    value(params, "q"),
                    optionalPositive(value(params, "brandId"), "brandId"),
                    optionalPositive(value(params, "categoryId"), "categoryId"),
                    integer(value(params, "page"), "page", ProductSearchCriteria.DEFAULT_PAGE),
                    integer(value(params, "size"), "size", ProductSearchCriteria.DEFAULT_SIZE));
        } catch (IllegalArgumentException e) {
            // ProductSearchCriteria throws fixed validation messages only.
            throw ProductApiException.invalid(e.getMessage());
        }
    }

    static long productId(String raw) {
        return positive(raw, "Product ID");
    }

    private static String value(Map<String, List<String>> params, String key) {
        var values = params.get(key);
        return values == null ? null : values.getFirst();
    }

    private static Long optionalPositive(String raw, String field) {
        return raw == null ? null : positive(raw, field);
    }

    private static long positive(String raw, String field) {
        long number = number(raw, field);
        if (number == 0) throw ProductApiException.invalid(field + " must be positive");
        return number;
    }

    private static int integer(String raw, String field, int fallback) {
        if (raw == null) return fallback;
        long number = number(raw, field);
        if (number > Integer.MAX_VALUE)
            throw ProductApiException.invalid(field + " is out of range");
        return (int) number;
    }

    private static long number(String raw, String field) {
        if (raw == null || !raw.matches("[0-9]{1,19}"))
            throw ProductApiException.invalid(field + " must be a non-negative integer");
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            throw ProductApiException.invalid(field + " is out of range");
        }
    }
}
