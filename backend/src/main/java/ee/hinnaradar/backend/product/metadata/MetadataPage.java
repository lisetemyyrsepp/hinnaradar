package ee.hinnaradar.backend.product.metadata;

import java.util.List;

/** Stable pagination envelope for catalogue filter metadata. */
public record MetadataPage<T>(
        List<T> items,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean hasNext,
        boolean hasPrevious) {
    public MetadataPage {
        items = List.copyOf(items);
    }
}
