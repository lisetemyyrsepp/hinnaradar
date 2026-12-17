package ee.hinnaradar.backend.collection.retailer.barbora;

import ee.hinnaradar.backend.collection.execution.CollectionContext;
import ee.hinnaradar.backend.collection.ingestion.CollectedProduct;
import ee.hinnaradar.backend.persistence.enums.CollectionTriggerType;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class BarboraFixtureCollectorTests {
    @TempDir Path temp;

    private BarboraFixtureCollector collector(String html) throws Exception {
        Path fixture = temp.resolve("synthetic.html");
        Files.writeString(fixture, html, StandardCharsets.UTF_8);
        return new BarboraFixtureCollector(fixture);
    }

    private static CollectionContext context(String retailer, CollectionTriggerType trigger) {
        return new CollectionContext(1L, 2L, retailer, "https://barbora.ee", trigger);
    }

    @Test void manualCollectionEmitsProductAndIsNeverScheduled() throws Exception {
        var collector = collector(page(1, card()));
        var products = new ArrayList<CollectedProduct>();
        collector.collect(context("barbora", CollectionTriggerType.MANUAL), products::add);
        assertEquals("barbora", collector.retailerCode());
        assertFalse(collector.supportsScheduling());
        assertEquals(1, products.size());
        assertEquals("000000000000000001", products.getFirst().externalProductId());
        assertTrue(products.getFirst().priceState().persistable());
    }

    @Test void incompleteSnapshotEmitsProductsThenSignalsPartialCoverage() throws Exception {
        var collector = collector(page(2, card()));
        var products = new ArrayList<CollectedProduct>();
        assertThrows(BarboraFixtureCollector.IncompleteCatalogueException.class,
                () -> collector.collect(context("barbora", CollectionTriggerType.MANUAL), products::add));
        assertEquals(1, products.size());
    }

    @Test void wrongRetailerAndScheduledCollectionAreRejectedBeforeFileRead() {
        var collector = new BarboraFixtureCollector(temp.resolve("missing.html"));
        var products = new ArrayList<CollectedProduct>();
        assertThrows(IllegalArgumentException.class,
                () -> collector.collect(context("maxima", CollectionTriggerType.MANUAL), products::add));
        assertThrows(IllegalArgumentException.class,
                () -> collector.collect(context("barbora", CollectionTriggerType.SCHEDULED), products::add));
        assertTrue(products.isEmpty());
    }

    @Test void invalidCatalogueCannotEmitAnEarlierValidCard() throws Exception {
        var collector = collector(page(2, card() + card()));
        var products = new ArrayList<CollectedProduct>();
        assertThrows(IllegalArgumentException.class,
                () -> collector.collect(context("barbora", CollectionTriggerType.MANUAL), products::add));
        assertTrue(products.isEmpty());
    }

    private static String page(int total, String cards) {
        return """
                <div data-cnstrc-browse="true" data-cnstrc-filter-name="group_id"
                     data-cnstrc-filter-value="6QPD" data-cnstrc-num-results="%d">%s</div>
                """.formatted(total, cards);
    }

    private static String card() {
        return """
                <div data-product-id="000000000000000001">
                  <div data-cnstrc-item-id="000000000000000001"
                       data-cnstrc-item-name="Synthetic milk 1L" data-cnstrc-item-price="1.25">
                    <h3><a href="/p/synthetic-milk"><span id="category-product-title-1">Synthetic milk 1L</span></a></h3>
                    <div itemprop="offers">
                      <meta itemprop="price" content="1.25">
                      <meta itemprop="priceCurrency" content="EUR">
                      <meta itemprop="availability" content="https://schema.org/InStock">
                      <div aria-label="hind: 1,25€, liitri kohta hind: 1,25€/l"><div data-promo="false">1.25€</div></div>
                    </div>
                  </div>
                </div>
                """;
    }
}
