package ee.hinnaradar.backend.product.price;

/** Prevent a truncated listing set from producing a misleading global minimum. */
public final class PriceComparisonLimitException extends RuntimeException {
    public PriceComparisonLimitException() {
        super("Product has too many matched listings for a complete price comparison");
    }
}
