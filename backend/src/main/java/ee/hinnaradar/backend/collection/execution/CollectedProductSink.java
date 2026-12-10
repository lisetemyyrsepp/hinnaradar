package ee.hinnaradar.backend.collection.execution;

import ee.hinnaradar.backend.collection.ingestion.CollectedProduct;

/**
 * Synchronous destination for streamed retailer products.
 *
 * Collectors must stop when an execution failure is propagated.
 */
@FunctionalInterface
public interface CollectedProductSink {

    void accept(CollectedProduct product);
}
