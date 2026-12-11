package ee.hinnaradar.backend.collection.retailer.rimi;
import ee.hinnaradar.backend.collection.execution.CollectionContext;
/**
 * Source boundary for synthetic fixtures or a future
 * explicitly authorized retailer data source.
 */
@FunctionalInterface
public interface RimiCatalogueSource {
    /**
     * A null cursor requests the first page.
     */
    String fetchPage(
            CollectionContext context,
            String cursor) throws Exception;
}