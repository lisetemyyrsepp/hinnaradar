package ee.hinnaradar.backend.collection.retailer.barbora;

import ee.hinnaradar.backend.collection.execution.CollectionContext;
import ee.hinnaradar.backend.collection.execution.CollectedProductSink;
import ee.hinnaradar.backend.collection.execution.RetailerCollector;
import ee.hinnaradar.backend.persistence.enums.CollectionTriggerType;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Explicit offline construction only. No Spring registration, HTTP requests,
 * catalogue discovery, or production scheduling.
 */
public final class BarboraFixtureCollector implements RetailerCollector {
    private static final int MAX_PRODUCTS = 200;
    private final Path fixture;
    private final BarboraHtmlCatalogueParser parser = new BarboraHtmlCatalogueParser();
    private final BarboraHtmlProductMapper mapper = new BarboraHtmlProductMapper();

    public BarboraFixtureCollector(Path fixture) {
        this.fixture = Objects.requireNonNull(fixture).toAbsolutePath().normalize();
    }

    @Override public String retailerCode() { return "barbora"; }
    @Override public boolean supportsScheduling() { return false; }

    @Override
    public void collect(CollectionContext context, CollectedProductSink sink) throws Exception {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(sink, "sink");
        if (!retailerCode().equals(context.retailerCode())
                || context.triggerType() != CollectionTriggerType.MANUAL) {
            throw new IllegalArgumentException("Barbora fixture requires manual Barbora execution");
        }
        checkInterrupted();
        var page = parser.parse(fixture);
        if (page.products().size() > MAX_PRODUCTS) {
            throw new IllegalArgumentException("Fixture product limit exceeded");
        }
        // Validate and map the entire captured page before emitting any product.
        var products = page.products().stream().map(mapper::map).toList();
        for (var product : products) {
            checkInterrupted();
            sink.accept(product);
        }
        // The shared execution service will retain successful observations but
        // mark the run partial rather than report complete catalogue coverage.
        if (!page.completeCatalogue()) throw new IncompleteCatalogueException();
    }

    private static void checkInterrupted() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
    }

    public static final class IncompleteCatalogueException extends IllegalStateException {
        private IncompleteCatalogueException() {
            super("Saved catalogue has fewer products than its advertised result count");
        }
    }
}
