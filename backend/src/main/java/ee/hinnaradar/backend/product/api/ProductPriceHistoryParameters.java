package ee.hinnaradar.backend.product.api;

import ee.hinnaradar.backend.product.history.ProductPriceHistoryCriteria;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Only the listed parameters are accepted. Semantic date validation uses database time. */
record ProductPriceHistoryParameters(Long retailerId, Instant from, Instant to, int page, int size) {
    private static final Set<String> ALLOWED = Set.of("retailerId", "from", "to", "page", "size");
    // Four-digit local year, complete date and time, at most six fractional digits,
    // mandatory UTC designator or explicit numeric offset. No silent rounding.
    private static final Pattern TIMESTAMP = Pattern.compile(
            "[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}"
                    + "(?:\\.[0-9]{1,6})?(?:Z|[+-][0-9]{2}:[0-9]{2})");

    static ProductPriceHistoryParameters parse(Map<String, List<String>> params) {
        for (var entry : params.entrySet()) {
            if (!ALLOWED.contains(entry.getKey()))
                throw ProductApiException.invalid("Unknown history parameter");
            if (entry.getValue() == null || entry.getValue().size() != 1
                    || entry.getValue().getFirst() == null)
                throw ProductApiException.invalid("Each history parameter must be supplied at most once");
        }
        var retailer = value(params, "retailerId");
        Long retailerId = retailer == null ? null : number(retailer, "retailerId");
        if (retailerId != null && retailerId == 0)
            throw ProductApiException.invalid("retailerId must be positive");
        int page = integer(value(params, "page"), "page", ProductPriceHistoryCriteria.DEFAULT_PAGE);
        int size = integer(value(params, "size"), "size", ProductPriceHistoryCriteria.DEFAULT_SIZE);
        if (size < 1 || size > ProductPriceHistoryCriteria.MAX_SIZE)
            throw ProductApiException.invalid("size must be between 1 and 100");
        if ((long) page * size > ProductPriceHistoryCriteria.MAX_OFFSET)
            throw ProductApiException.invalid("Pagination offset must not exceed 100000");
        return new ProductPriceHistoryParameters(retailerId,
                timestamp(value(params, "from"), "from"), timestamp(value(params, "to"), "to"),
                page, size);
    }

    private static String value(Map<String, List<String>> params, String key) {
        var values = params.get(key);
        return values == null ? null : values.getFirst();
    }

    private static long number(String raw, String field) {
        if (!raw.matches("[0-9]{1,19}"))
            throw ProductApiException.invalid(field + " must be a non-negative integer");
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            throw ProductApiException.invalid(field + " is out of range");
        }
    }

    private static int integer(String raw, String field, int fallback) {
        if (raw == null) return fallback;
        long number = number(raw, field);
        if (number > Integer.MAX_VALUE)
            throw ProductApiException.invalid(field + " is out of range");
        return (int) number;
    }

    private static Instant timestamp(String raw, String field) {
        if (raw == null) return null;
        if (!TIMESTAMP.matcher(raw).matches())
            throw ProductApiException.invalid(field + " must be an ISO-8601 timestamp with timezone and at most six fractional digits");
        try {
            // OffsetDateTime is strict about calendar dates, 24:00 and leap seconds.
            return OffsetDateTime.parse(raw).toInstant();
        } catch (DateTimeParseException e) {
            throw ProductApiException.invalid(field + " is not a valid timestamp");
        }
    }
}
