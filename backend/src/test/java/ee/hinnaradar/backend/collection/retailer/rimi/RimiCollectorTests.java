package ee.hinnaradar.backend.collection.retailer.rimi;

import ee.hinnaradar.backend.collection.execution.CollectionContext;
import ee.hinnaradar.backend.collection.execution.RetailerCollectorRegistry;
import ee.hinnaradar.backend.collection.ingestion.CollectedProduct;
import ee.hinnaradar.backend.persistence.enums.*;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class RimiCollectorTests {

    private final RimiCatalogueParser parser =
            new RimiCatalogueParser();

    private final RimiProductMapper mapper =
            new RimiProductMapper();

    private final CollectionContext context =
            new CollectionContext(
                    1L, 1L, "rimi",
                    "https://example.invalid",
                    CollectionTriggerType.MANUAL);

    private String fixture() throws Exception {
        try (var stream = Objects.requireNonNull(
                getClass().getResourceAsStream(
                        "/fixtures/rimi/catalogue.json"))) {

            return new String(
                    stream.readAllBytes(),
                    StandardCharsets.UTF_8);
        }
    }

    private RimiCollector collector(
            RimiCatalogueSource source,
            int maxPages,
            int maxProducts) {

        return new RimiCollector(
                source, parser, mapper,
                maxPages, maxProducts);
    }

    @Test
    void parsesCatalogue() throws Exception {
        var page = parser.parse(fixture());

        assertEquals(2, page.products().size());
        assertNull(page.nextCursor());
    }

    @Test
    void mapsProductIdentity() throws Exception {
        var product = mapper.map(
                parser.parse(fixture()).products().getFirst());

        assertEquals("synthetic-milk-001",
                product.externalProductId());

        assertEquals("Fixture brand",
                product.originalBrand());

        assertNull(product.originalBarcode());
    }

    @Test
    void normalizesMillilitres() throws Exception {
        var price = mapper.map(
                parser.parse(fixture()).products().getFirst())
                .priceState();

        assertEquals(0,
                new BigDecimal("1.5").compareTo(price.quantity()));

        assertEquals(QuantityUnit.L, price.quantityUnit());
    }

    @Test
    void normalizesGrams() throws Exception {
        var price = mapper.map(
                parser.parse(fixture()).products().get(1))
                .priceState();

        assertEquals(0,
                new BigDecimal("0.5").compareTo(price.quantity()));

        assertEquals(QuantityUnit.KG, price.quantityUnit());
    }

    @Test
    void preservesIndependentPrices() throws Exception {
        var price = mapper.map(
                parser.parse(fixture()).products().getFirst())
                .priceState();

        assertEquals(new BigDecimal("1.29"), price.sellingPrice());
        assertEquals(new BigDecimal("1.59"), price.regularPrice());
        assertEquals(new BigDecimal("1.19"), price.loyaltyPrice());
        assertEquals(new BigDecimal("0.86"), price.unitPrice());
        assertNull(price.depositAmount());
    }

    @Test
    void preservesAvailability() throws Exception {
        var price = mapper.map(
                parser.parse(fixture()).products().getFirst())
                .priceState();

        assertEquals(AvailabilityStatus.IN_STOCK,
                price.availabilityStatus());

        assertEquals(PriceBasis.PACKAGE, price.priceBasis());
        assertTrue(price.complete());
    }

    @Test
    void missingPriceRemainsIncomplete() {
        var page = parser.parse("""
                {
                  "products": [
                    {"id": "p1", "name": "Synthetic product"}
                  ],
                  "nextCursor": null
                }
                """);

        assertFalse(mapper.map(
                page.products().getFirst()).priceState().complete());
    }

    @Test
    void rejectsMalformedJson() {
        assertThrows(IllegalArgumentException.class,
                () -> parser.parse("{invalid"));
    }

    @Test
    void rejectsMissingProducts() {
        assertThrows(IllegalArgumentException.class,
                () -> parser.parse("""
                        {"nextCursor": null}
                        """));
    }

    @Test
    void rejectsMissingPagination() {
        assertThrows(IllegalArgumentException.class,
                () -> parser.parse("""
                        {"products": []}
                        """));
    }

    @Test
    void rejectsMissingCompletePriceFields() {
        assertThrows(IllegalArgumentException.class,
                () -> parser.parse("""
                        {
                          "products": [
                            {
                              "id": "p1",
                              "name": "Product",
                              "price": {"complete": true}
                            }
                          ],
                          "nextCursor": null
                        }
                        """));
    }

    @Test
    void rejectsMissingIdentity() {
        var page = parser.parse("""
                {
                  "products": [{"name": "Product"}],
                  "nextCursor": null
                }
                """);

        assertThrows(IllegalArgumentException.class,
                () -> mapper.map(page.products().getFirst()));
    }

    @Test
    void rejectsUnsupportedCurrency() throws Exception {
        var page = parser.parse(
                fixture().replace("EUR", "USD"));

        assertThrows(IllegalArgumentException.class,
                () -> mapper.map(page.products().getFirst()));
    }

    @Test
    void rejectsNegativePrice() throws Exception {
        var page = parser.parse(
                fixture().replace("1.29", "-1.29"));

        assertThrows(IllegalArgumentException.class,
                () -> mapper.map(page.products().getFirst()));
    }

    @Test
    void submitsFixtureProducts() throws Exception {
        var products = new ArrayList<CollectedProduct>();

        collector((ctx, cursor) -> fixture(), 5, 100)
                .collect(context, products::add);

        assertEquals(2, products.size());
    }

    @Test
    void traversesPagesAndDeduplicates() throws Exception {
        var products = new ArrayList<CollectedProduct>();
        var requests = new AtomicInteger();

        var collector = collector((ctx, cursor) -> {
            requests.incrementAndGet();

            return cursor == null
                    ? fixture().replace(
                            "\"nextCursor\": null",
                            "\"nextCursor\": \"page-2\"")
                    : fixture();
        }, 5, 100);

        collector.collect(context, products::add);

        assertEquals(2, requests.get());
        assertEquals(2, products.size());
    }

    @Test
    void rejectsRepeatedCursor() {
        var collector = collector((ctx, cursor) ->
                fixture().replace(
                        "\"nextCursor\": null",
                        "\"nextCursor\": \"repeated\""),
                10, 100);

        assertThrows(IllegalStateException.class,
                () -> collector.collect(context, product -> {}));
    }

    @Test
    void rejectsConflictingDuplicate() {
        var collector = collector((ctx, cursor) ->
                cursor == null
                        ? fixture().replace(
                                "\"nextCursor\": null",
                                "\"nextCursor\": \"page-2\"")
                        : fixture().replace("1.29", "1.39"),
                5, 100);

        assertThrows(IllegalStateException.class,
                () -> collector.collect(context, product -> {}));
    }

    @Test
    void enforcesPageLimit() {
        var collector = collector((ctx, cursor) ->
                fixture().replace(
                        "\"nextCursor\": null",
                        "\"nextCursor\": \"page-2\""),
                1, 100);

        assertThrows(IllegalStateException.class,
                () -> collector.collect(context, product -> {}));
    }

    @Test
    void enforcesProductLimit() {
        var collector = collector(
                (ctx, cursor) -> fixture(), 5, 1);

        assertThrows(IllegalStateException.class,
                () -> collector.collect(context, product -> {}));
    }

    @Test
    void rejectsEmptyNonTerminalPage() {
        var collector = collector((ctx, cursor) -> """
                {"products": [], "nextCursor": "page-2"}
                """, 5, 100);

        assertThrows(IllegalStateException.class,
                () -> collector.collect(context, product -> {}));
    }

    @Test
    void propagatesSourceFailure() {
        var failure = new java.io.IOException("Fixture failure");

        var collector = collector((ctx, cursor) -> {
            throw failure;
        }, 5, 100);

        assertSame(failure,
                assertThrows(java.io.IOException.class,
                        () -> collector.collect(
                                context, product -> {})));
    }

    @Test
    void propagatesSinkFailure() {
        var failure = new IllegalStateException("Sink failure");

        var collector = collector(
                (ctx, cursor) -> fixture(), 5, 100);

        assertSame(failure,
                assertThrows(IllegalStateException.class,
                        () -> collector.collect(context, product -> {
                            throw failure;
                        })));
    }

    @Test
    void respectsInterruption() {
        var collector = collector(
                (ctx, cursor) -> fixture(), 5, 100);

        Thread.currentThread().interrupt();

        try {
            assertThrows(InterruptedException.class,
                    () -> collector.collect(
                            context, product -> {}));

            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void supportsCollectorRegistry() {
        var collector = collector(
                (ctx, cursor) -> fixture(), 5, 100);

        var registry = new RetailerCollectorRegistry(
                List.of(collector));

        assertSame(collector, registry.requireCollector("rimi"));
    }

    @Test
    void rejectsCoercedIdentity() {
        assertThrows(IllegalArgumentException.class, () -> parser.parse("""
                {"products":[{"id":123,"name":"Test"}],"nextCursor":null}
                """));
    }

    @Test
    void rejectsDuplicateJsonKeys() {
        assertThrows(IllegalArgumentException.class, () -> parser.parse("""
                {"products":[],"nextCursor":null,"nextCursor":"x"}
                """));
    }

    @Test
    void rejectsTrailingJson() {
        assertThrows(IllegalArgumentException.class, () -> parser.parse(
                "{\"products\":[],\"nextCursor\":null} {}"));
    }

    @Test
    void rejectsCoercedPrice() throws Exception {
        String json = fixture().replace("1.29", "\"1.29\"");
        assertThrows(IllegalArgumentException.class, () -> parser.parse(json));
    }

    @Test
    void deduplicatesEquivalentDecimalPrices() throws Exception {
        var products = new ArrayList<CollectedProduct>();
        collector((ctx, cursor) -> cursor == null
                ? fixture().replace("\"nextCursor\": null", "\"nextCursor\": \"p2\"")
                : fixture().replace("1.29", "1.2900"), 5, 100)
                .collect(context, products::add);
        assertEquals(2, products.size());
    }
}