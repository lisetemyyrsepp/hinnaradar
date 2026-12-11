package ee.hinnaradar.backend.collection.retailer.rimi;
import ee.hinnaradar.backend.collection.ingestion.CollectedProduct;
import ee.hinnaradar.backend.collection.ingestion.CollectedPriceState;
import ee.hinnaradar.backend.persistence.enums.AvailabilityStatus;
import ee.hinnaradar.backend.persistence.enums.PriceBasis;
import ee.hinnaradar.backend.persistence.enums.QuantityUnit;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
public final class RimiProductMapper {
    public CollectedProduct map(RimiSourceProduct product) {
        Objects.requireNonNull(product, "product");
        return new CollectedProduct(
                product.id(),
                product.name(),
                product.description(),
                product.brand(),
                product.category(),
                product.originalQuantity(),
                product.barcode(),
                product.productUrl(),
                product.imageUrl(),
                mapPrice(product.price()));
    }
    private CollectedPriceState mapPrice(
            RimiSourceProduct.Price price) {
        if (price == null || !price.complete()) {
            return CollectedPriceState.incomplete();
        }
        if (!"EUR".equals(price.currency())) {
            throw new IllegalArgumentException(
                    "Unsupported price currency");
        }
        BigDecimal quantity = price.quantity();
        QuantityUnit quantityUnit = null;
        if (price.quantityUnit() != null) {
            switch (price.quantityUnit()) {
                case "G" -> {
                    quantityUnit = QuantityUnit.KG;
                    if (quantity != null) {
                        quantity = quantity.movePointLeft(3);
                    }
                }
                case "ML" -> {
                    quantityUnit = QuantityUnit.L;
                    if (quantity != null) {
                        quantity = quantity.movePointLeft(3);
                    }
                }
                default -> quantityUnit =
                        QuantityUnit.valueOf(price.quantityUnit());
            }
        }
        return new CollectedPriceState(
                true,
                PriceBasis.valueOf(price.basis()),
                canonical(quantity),
                quantityUnit,
                price.packCount(),
                canonical(price.sellingPrice()),
                canonical(price.regularPrice()),
                canonical(price.loyaltyPrice()),
                canonical(price.unitPrice()),
                price.unitPriceUnit() == null
                        ? null
                        : QuantityUnit.valueOf(price.unitPriceUnit()),
                canonical(price.depositAmount()),
                AvailabilityStatus.valueOf(price.availability()),
                price.promotionDescription(),
                parseTime(price.promotionStartAt()),
                parseTime(price.promotionEndAt()));
    }
    private BigDecimal canonical(BigDecimal value) {
        return value == null ? null : value.stripTrailingZeros();
    }

    private Instant parseTime(String value) {
        return value == null ? null : Instant.parse(value);
    }
}