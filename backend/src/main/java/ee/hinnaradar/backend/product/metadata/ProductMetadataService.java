package ee.hinnaradar.backend.product.metadata;

import ee.hinnaradar.backend.persistence.repository.BrandRepository;
import ee.hinnaradar.backend.persistence.repository.CategoryRepository;
import ee.hinnaradar.backend.product.search.ProductSearchCriteria;
import ee.hinnaradar.backend.product.search.ProductSummary.BrandSummary;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import java.util.function.Function;

/**
 * Read-only canonical filter metadata. The brand and category tables have no
 * active flag; entries may exist even without active products.
 */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class ProductMetadataService {
    private final BrandRepository brands;
    private final CategoryRepository categories;

    public ProductMetadataService(BrandRepository brands, CategoryRepository categories) {
        this.brands = brands;
        this.categories = categories;
    }

    public MetadataPage<BrandSummary> brands(int page, int size) {
        return map(brands.findAllByOrderByNormalizedNameAscIdAsc(paging(page, size)),
                b -> new BrandSummary(b.getId(), b.getName()));
    }

    public MetadataPage<CategoryOption> categories(int page, int size) {
        return map(categories.findAllByOrderByNameAscIdAsc(paging(page, size)),
                c -> new CategoryOption(c.getId(), c.getName(), c.getSlug(),
                        c.getParent() == null ? null : c.getParent().getId()));
    }

    private static PageRequest paging(int page, int size) {
        // Reuse product search's page-size and offset bounds for consistency.
        var criteria = new ProductSearchCriteria(null, null, null, page, size);
        return PageRequest.of(criteria.page(), criteria.size());
    }

    private static <S, T> MetadataPage<T> map(Page<S> source, Function<S, T> mapper) {
        return new MetadataPage<>(source.getContent().stream().map(mapper).toList(),
                source.getNumber(), source.getSize(), source.getTotalElements(),
                source.getTotalPages(), source.hasNext(), source.hasPrevious());
    }
}
