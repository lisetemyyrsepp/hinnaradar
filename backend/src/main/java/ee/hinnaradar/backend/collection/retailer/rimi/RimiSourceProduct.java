package ee.hinnaradar.backend.collection.retailer.rimi;
import java.math.BigDecimal;
/**
 * Synthetic source contract.
 * Not a verified representation of a live Rimi response.
 */
public record RimiSourceProduct(
        String id,
        String name,
        String description,
        String brand,
        String category,
        String originalQuantity,
        String barcode,
        String productUrl,
        String imageUrl,
        Price price) {
    public record Price(
            boolean complete,
            String currency,
            String basis,
            BigDecimal quantity,
            String quantityUnit,
            Integer packCount,
            BigDecimal sellingPrice,
            BigDecimal regularPrice,
            BigDecimal loyaltyPrice,
            BigDecimal unitPrice,
            String unitPriceUnit,
            BigDecimal depositAmount,
            String availability,
            String promotionDescription,
            String promotionStartAt,
            String promotionEndAt) {
    }
}