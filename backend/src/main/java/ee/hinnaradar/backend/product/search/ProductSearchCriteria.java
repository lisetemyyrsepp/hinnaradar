package ee.hinnaradar.backend.product.search;

/**
 * Validated search request shared by the read-only product discovery layers.
 * Search text is a literal substring, not a SQL LIKE expression.
 */
public record ProductSearchCriteria(String q, Long brandId, Long categoryId, int page, int size) {
    public static final int DEFAULT_PAGE = 0;
    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 100;
    public static final int MAX_QUERY_LENGTH = 200;
    public static final long MAX_OFFSET = 100_000;

    public ProductSearchCriteria {
        if (q != null) {
            if (q.codePointCount(0, q.length()) > MAX_QUERY_LENGTH)
                throw new IllegalArgumentException("Search text must not exceed 200 characters");
            if (q.codePoints().anyMatch(c -> Character.isISOControl(c)
                    || Character.getType(c) == Character.FORMAT
                    || Character.getType(c) == Character.SURROGATE))
                throw new IllegalArgumentException("Search text contains unsupported characters");
        }
        q = q == null ? "" : q.strip();
        if (brandId != null && brandId <= 0)
            throw new IllegalArgumentException("brandId must be positive");
        if (categoryId != null && categoryId <= 0)
            throw new IllegalArgumentException("categoryId must be positive");
        if (page < 0) throw new IllegalArgumentException("page must be non-negative");
        if (size < 1 || size > MAX_SIZE)
            throw new IllegalArgumentException("size must be between 1 and 100");
        if ((long) page * size > MAX_OFFSET)
            throw new IllegalArgumentException("Pagination offset must not exceed 100000");
    }

    /** Pattern for a bound LIKE parameter using ! as the escape character. */
    public String namePattern() {
        if (q.isEmpty()) return "%";
        return "%" + q.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    /** Internal repository sentinels. Public filter IDs must be positive. */
    public long brandFilter() { return brandId == null ? 0L : brandId; }
    public long categoryFilter() { return categoryId == null ? 0L : categoryId; }
}
