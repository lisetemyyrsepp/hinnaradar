package ee.hinnaradar.backend.product.search;

import ee.hinnaradar.backend.persistence.entity.Product;
import ee.hinnaradar.backend.persistence.repository.ProductRepository;
import ee.hinnaradar.backend.product.search.ProductSummary.BrandSummary;
import ee.hinnaradar.backend.product.search.ProductSummary.CategorySummary;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import java.util.Objects;
import java.util.Optional;

/** Read-only canonical product discovery. No collection or matching side effects. */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class ProductSearchService {
    private final ProductRepository products;

    public ProductSearchService(ProductRepository products) {
        this.products = Objects.requireNonNull(products, "products");
    }

    /**
     * Content and count queries run in the same read-only transaction.
     * Ordering and active filtering are defined in the repository query.
     */
    public ProductSearchPage search(ProductSearchCriteria criteria) {
        Objects.requireNonNull(criteria, "criteria");
        var page = products.searchActiveProducts(
                criteria.namePattern(), criteria.brandFilter(), criteria.categoryFilter(),
                PageRequest.of(criteria.page(), criteria.size()));

        return new ProductSearchPage(
                page.getContent().stream().map(ProductSearchService::summary).toList(),
                page.getNumber(), page.getSize(), page.getTotalElements(),
                page.getTotalPages(), page.hasNext(), page.hasPrevious());
    }

    /** Absent and inactive products have the same not-found result. */
    public Optional<ProductDetails> details(long id) {
        if (id <= 0) throw new IllegalArgumentException("Product ID must be positive");
        return products.findByIdAndActiveTrue(id).map(product -> {
            var s = summary(product);
            return new ProductDetails(s.id(), s.name(), s.brand(), s.category(),
                    s.quantity(), s.quantityUnit(), s.packCount(), s.variableWeight(),
                    s.imageUrl(), product.getDescription());
        });
    }

    private static ProductSummary summary(Product product) {
        var brand = product.getBrand();
        var category = product.getCategory();
        return new ProductSummary(product.getId(), product.getName(),
                brand == null ? null : new BrandSummary(brand.getId(), brand.getName()),
                category == null ? null : new CategorySummary(category.getId(), category.getName(), category.getSlug()),
                product.getQuantity(), product.getQuantityUnit(), product.getPackCount(),
                product.isVariableWeight(), product.getImageUrl());
    }
}
