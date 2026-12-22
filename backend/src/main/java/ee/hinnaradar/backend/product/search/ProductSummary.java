package ee.hinnaradar.backend.product.search;

import ee.hinnaradar.backend.persistence.enums.QuantityUnit;
import java.math.BigDecimal;

/** Public catalogue metadata; no retailer listings, prices, or matching evidence. */
public record ProductSummary(
        long id,
        String name,
        BrandSummary brand,
        CategorySummary category,
        BigDecimal quantity,
        QuantityUnit quantityUnit,
        int packCount,
        boolean variableWeight,
        String imageUrl) {

    public record BrandSummary(long id, String name) {}
    public record CategorySummary(long id, String name, String slug) {}
}
