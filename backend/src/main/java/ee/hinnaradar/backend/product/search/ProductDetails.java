package ee.hinnaradar.backend.product.search;

import ee.hinnaradar.backend.persistence.enums.QuantityUnit;
import ee.hinnaradar.backend.product.search.ProductSummary.BrandSummary;
import ee.hinnaradar.backend.product.search.ProductSummary.CategorySummary;
import java.math.BigDecimal;

/** Individual canonical product details, without offers or internal identifiers. */
public record ProductDetails(
        long id,
        String name,
        BrandSummary brand,
        CategorySummary category,
        BigDecimal quantity,
        QuantityUnit quantityUnit,
        int packCount,
        boolean variableWeight,
        String imageUrl,
        String description) {}
