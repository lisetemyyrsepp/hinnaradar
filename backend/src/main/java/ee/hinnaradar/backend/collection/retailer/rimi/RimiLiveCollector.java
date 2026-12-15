package ee.hinnaradar.backend.collection.retailer.rimi;
import ee.hinnaradar.backend.collection.execution.*;
import java.net.URI;
import java.util.Objects;
/** Explicit construction only; no production registration. */
public final class RimiLiveCollector implements RetailerCollector {
    private final RimiHttpCatalogueSource source;
    private final URI first;
    public RimiLiveCollector(RimiHttpCatalogueSource source, URI first) {
        this.source = Objects.requireNonNull(source); this.first = Objects.requireNonNull(first);
    }
    public String retailerCode() { return "rimi"; }
    public void collect(CollectionContext context, CollectedProductSink sink) throws Exception {
        if (!retailerCode().equals(context.retailerCode())) throw new IllegalArgumentException("Wrong retailer");
        if (context.triggerType() != ee.hinnaradar.backend.persistence.enums.CollectionTriggerType.MANUAL)
            throw new IllegalArgumentException("Rimi pilot requires manual execution");
        var mapper = new RimiHtmlProductMapper();
        source.collect(first, p -> sink.accept(mapper.map(p)));
    }
}
