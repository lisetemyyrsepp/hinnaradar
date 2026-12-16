package ee.hinnaradar.backend.collection.execution;

/**
 * Retailer-specific data collection adapter.
 *
 * Implementations must submit products synchronously
 * and must not retain the sink after collection returns.
 */
public interface RetailerCollector {

    String retailerCode();

    /** Scheduled execution requires explicit adapter opt-in. */
    default boolean supportsScheduling() { return false; }

    void collect(
            CollectionContext context,
            CollectedProductSink sink) throws Exception;
}
