package ee.hinnaradar.backend.collection.ingestion;

/**
 * Retailer-independent representation of a collected listing.
 *
 * Null optional metadata means that the source did not provide
 * a reliable replacement value.
 */
public record CollectedProduct(
        String externalProductId,
        String originalName,
        String originalDescription,
        String originalBrand,
        String originalCategory,
        String originalQuantity,
        String originalBarcode,
        String productUrl,
        String imageUrl,
        CollectedPriceState priceState) {

    public CollectedProduct {
        if (externalProductId == null
                || externalProductId.isBlank()
                || externalProductId.codePointCount(
                        0, externalProductId.length()) > 255) {
            throw new IllegalArgumentException(
                    "Invalid external product identifier");
        }

        if (originalName == null || originalName.isBlank()) {
            throw new IllegalArgumentException(
                    "Original product name is required");
        }
    }
}
