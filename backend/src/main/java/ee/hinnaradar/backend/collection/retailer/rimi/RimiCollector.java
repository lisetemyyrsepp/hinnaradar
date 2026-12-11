package ee.hinnaradar.backend.collection.retailer.rimi;
import ee.hinnaradar.backend.collection.execution.CollectionContext;
import ee.hinnaradar.backend.collection.execution.CollectedProductSink;
import ee.hinnaradar.backend.collection.execution.RetailerCollector;
import ee.hinnaradar.backend.collection.ingestion.CollectedProduct;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Objects;
/**
 * Fixture-ready collector.
 *
 * Intentionally not registered as a production Spring bean.
 */
public final class RimiCollector implements RetailerCollector {
    private final RimiCatalogueSource source;
    private final RimiCatalogueParser parser;
    private final RimiProductMapper mapper;
    private final int maxPages;
    private final int maxProducts;
    public RimiCollector(
            RimiCatalogueSource source,
            RimiCatalogueParser parser,
            RimiProductMapper mapper,
            int maxPages,
            int maxProducts) {
        this.source = Objects.requireNonNull(source);
        this.parser = Objects.requireNonNull(parser);
        this.mapper = Objects.requireNonNull(mapper);
        if (maxPages < 1 || maxProducts < 1) {
            throw new IllegalArgumentException(
                    "Collection limits must be positive");
        }
        this.maxPages = maxPages;
        this.maxProducts = maxProducts;
    }
    @Override
    public String retailerCode() {
        return "rimi";
    }
    @Override
    public void collect(
            CollectionContext context,
            CollectedProductSink sink) throws Exception {
        Objects.requireNonNull(context);
        Objects.requireNonNull(sink);
        if (!retailerCode().equals(context.retailerCode())) {
            throw new IllegalArgumentException(
                    "Incorrect retailer context");
        }
        var seenCursors = new HashSet<String>();
        var seenProducts =
                new HashMap<String, CollectedProduct>();
        String cursor = null;
        for (int page = 0; page < maxPages; page++) {
            checkInterrupted();
            if (!seenCursors.add(cursor)) {
                throw new IllegalStateException(
                        "Repeated pagination cursor");
            }
            RimiCataloguePage catalogue =
                    parser.parse(source.fetchPage(context, cursor));
            checkInterrupted();
            for (RimiSourceProduct sourceProduct
                    : catalogue.products()) {
                checkInterrupted();
                CollectedProduct product = mapper.map(sourceProduct);
                CollectedProduct previous =
                        seenProducts.get(product.externalProductId());
                if (previous != null) {
                    if (!previous.equals(product)) {
                        throw new IllegalStateException(
                                "Conflicting duplicate product");
                    }
                    continue;
                }
                if (seenProducts.size() >= maxProducts) {
                    throw new IllegalStateException(
                            "Product limit exceeded");
                }
                seenProducts.put(
                        product.externalProductId(), product);
                sink.accept(product);
            }
            cursor = catalogue.nextCursor();
            if (cursor == null) {
                return;
            }
            if (catalogue.products().isEmpty()) {
                throw new IllegalStateException(
                        "Empty non-terminal catalogue page");
            }
        }
        throw new IllegalStateException(
                "Catalogue page limit exceeded");
    }
    private void checkInterrupted() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException(
                    "Rimi collection interrupted");
        }
    }
}