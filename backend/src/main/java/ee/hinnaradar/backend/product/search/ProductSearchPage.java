package ee.hinnaradar.backend.product.search;

import java.util.List;

/** Stable API pagination envelope, independent of Spring Data's Page type. */
public record ProductSearchPage(
        List<ProductSummary> items,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean hasNext,
        boolean hasPrevious) {
    public ProductSearchPage {
        items = List.copyOf(items);
    }
}
