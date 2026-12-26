package ee.hinnaradar.backend.product.history;

/** Deliberate validation failure with a fixed, client-safe request message. */
public final class PriceHistoryValidationException extends IllegalArgumentException {
    public PriceHistoryValidationException(String message) {
        super(message);
    }
}
