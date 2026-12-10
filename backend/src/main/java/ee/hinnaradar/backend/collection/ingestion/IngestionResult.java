package ee.hinnaradar.backend.collection.ingestion;

/**
 * Result of a successfully completed ingestion transaction.
 */
public record IngestionResult(
        Long retailerProductId,
        boolean productCreated,
        PriceObservationOutcome priceOutcome,
        Long priceObservationId) {
}
