package ee.hinnaradar.backend.collection.retailer.barbora;

import ee.hinnaradar.backend.persistence.enums.AvailabilityStatus;
import ee.hinnaradar.backend.persistence.enums.PriceBasis;
import ee.hinnaradar.backend.persistence.enums.QuantityUnit;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class BarboraHtmlCatalogueParserTests {
    private static final String ID = "000000000001191624";
    private static final String NAME = "Piim FARM MILK 3,2%, 1L";
    private static final String STANDARD = """
            <div aria-label="hind: 1,05€, liitri kohta hind: 1,05€/l">
              <div data-promo="false"><span>1</span><span>.</span><span>05</span><span>€</span></div>
            </div>
            """;
    private static final String DISCOUNT = """
            <div aria-label="Soodushind hind: 1,05€, Soodushind liitri kohta hind: 1,05€/l">1.05€</div>
            <div aria-label="Tavahind hind: 1,39€, Tavahind liitri kohta hind: 1,39€/l">1.39€</div>
            """;
    private static final String LOYALTY = """
            <div aria-label="Hind Aitäh kaardiga: 1,05€, liitri kohta Hind Aitäh kaardiga: 1,05€/l">1.05€</div>
            <div aria-label="Tavahind hind: 1,39€, Tavahind liitri kohta hind: 1,39€/l">1.39€</div>
            """;
    private final BarboraHtmlCatalogueParser parser = new BarboraHtmlCatalogueParser();
    private final BarboraHtmlProductMapper mapper = new BarboraHtmlProductMapper();

    private static String card(String label) {
        return """
                <div data-product-id="%s">
                  <div data-cnstrc-item-id="%s" data-cnstrc-item-name="%s" data-cnstrc-item-price="1.05">
                    <img src="https://cdn.barbora.ee/products/test.avif">
                    <h3><a href="/p/piim-test"><span id="category-product-title-1">%s</span></a></h3>
                    <div itemprop="offers">
                      <meta itemprop="price" content="1.05">
                      <meta itemprop="priceCurrency" content="EUR">
                      <meta itemprop="availability" content="https://schema.org/InStock">
                      %s
                    </div>
                  </div>
                </div>
                """.formatted(ID, ID, NAME, NAME, label);
    }

    private static String page(int total, String cards) {
        return """
                <div data-cnstrc-browse="true" data-cnstrc-filter-name="group_id"
                     data-cnstrc-filter-value="6QPD" data-cnstrc-num-results="%d">%s</div>
                """.formatted(total, cards);
    }

    private BarboraHtmlCatalogueParser.Product product(String markup) {
        return parser.parse(page(1, markup)).products().getFirst();
    }

    private static void money(String expected, BigDecimal actual) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual));
    }

    @Test void preservesIdentityAndMapsVerifiedPartialPrice() {
        var p = product(card(STANDARD));
        assertEquals(ID, p.id());
        assertEquals(NAME, p.name());
        assertEquals("https://barbora.ee/p/piim-test", p.productUrl().toString());
        assertEquals("https://cdn.barbora.ee/products/test.avif", p.imageUrl().toString());
        assertFalse(p.priceConflict());
        assertEquals(BarboraHtmlCatalogueParser.OfferKind.STANDARD, p.offerKind());
        var mapped = mapper.map(p);
        assertEquals(ID, mapped.externalProductId());
        var state = mapped.priceState();
        assertTrue(state.partialCoverage());
        money("1.05", state.sellingPrice());
        money("1.05", state.unitPrice());
        assertEquals(QuantityUnit.L, state.unitPriceUnit());
        assertEquals(PriceBasis.PACKAGE, state.priceBasis());
        money("1", state.quantity());
        assertEquals(QuantityUnit.L, state.quantityUnit());
        assertNull(state.loyaltyPrice());
        assertNull(state.regularPrice());
        assertNull(state.depositAmount());
    }

    @Test void snapshotCoverageIsNotFullCatalogueCoverage() {
        var captured = parser.parse(page(96, card(STANDARD)));
        assertEquals(96, captured.advertisedTotal());
        assertEquals(1, captured.products().size());
        assertFalse(captured.completeCatalogue());
        assertTrue(parser.parse(page(1, card(STANDARD))).completeCatalogue());
    }

    @Test void discountAndLoyaltyAreRecognizedButNotIngestedAsSellingPrices() {
        var discount = product(card(DISCOUNT));
        var loyalty = product(card(LOYALTY));
        assertEquals(BarboraHtmlCatalogueParser.OfferKind.DISCOUNT, discount.offerKind());
        assertEquals(BarboraHtmlCatalogueParser.OfferKind.LOYALTY, loyalty.offerKind());
        for (var p : new BarboraHtmlCatalogueParser.Product[]{discount, loyalty}) {
            assertFalse(p.priceConflict());
            money("1.05", p.displayedPrice());
            money("1.39", p.displayedRegularPrice());
            assertEquals(ee.hinnaradar.backend.collection.ingestion.CollectedPriceState.incomplete(),
                    mapper.map(p).priceState());
        }
    }

    @Test void contradictoryAnalyticsAndVisiblePriceDoNotProduceObservations() {
        for (String markup : new String[] {
                card(STANDARD).replace("data-cnstrc-item-price=\"1.05\"", "data-cnstrc-item-price=\"1.09\""),
                card(STANDARD).replace("<span>05</span>", "<span>09</span>"),
                card(STANDARD).replace("hind: 1,05€", "hind: 1,09€"),
                card(STANDARD).replace("data-promo=\"false\"", "data-promo=\"true\"")
        }) {
            var p = product(markup);
            assertTrue(p.priceConflict());
            assertNull(mapper.map(p).priceState().sellingPrice());
        }
    }

    @Test void noAssumedAvailabilityOrPriceFromUnrecognizedOffers() {
        var p = product(card("").replace("InStock", "OutOfStock"));
        assertEquals(AvailabilityStatus.OUT_OF_STOCK, p.availability());
        assertNull(mapper.map(p).priceState().sellingPrice());
        assertNull(mapper.map(product(card(STANDARD).replace("InStock", "PreOrder"))).priceState().sellingPrice());
    }

    @Test void normalizesQuantitiesWithoutInferringBarcodeOrMultipack() {
        var p = product(card(STANDARD).replace(NAME, "Piim test,500ml kile"));
        money("0.5", mapper.map(p).priceState().quantity());
        assertEquals(QuantityUnit.L, mapper.map(p).priceState().quantityUnit());
        var grams = product(card(STANDARD).replace(NAME, "Kondenspiim, 385g")
                .replace("liitri", "kilogrammi").replace("/l", "/kg"));
        money("0.385", mapper.map(grams).priceState().quantity());
        assertEquals(QuantityUnit.KG, mapper.map(grams).priceState().quantityUnit());
        assertEquals(QuantityUnit.KG, mapper.map(grams).priceState().unitPriceUnit());
        assertNull(mapper.map(product(card(STANDARD).replace(NAME, "Piim 2 x 500ml"))).priceState().quantity());
        assertNull(mapper.map(product(card(STANDARD).replace(NAME, "Piim 500ml + 1L"))).priceState().quantity());
    }

    @Test void rejectsBrokenIdentityAndUntrustedLinks() {
        assertThrows(IllegalArgumentException.class, () -> parser.parse(page(2, card(STANDARD) + card(STANDARD))));
        assertThrows(IllegalArgumentException.class, () -> product(card(STANDARD).replace(
                "data-cnstrc-item-id=\"" + ID, "data-cnstrc-item-id=\"000000000000000000")));
        assertThrows(IllegalArgumentException.class, () -> product(card(STANDARD).replace("EUR", "USD")));
        assertThrows(IllegalArgumentException.class, () -> product(card(STANDARD).replace(
                "/p/piim-test", "https://example.test/p/piim-test")));
        assertThrows(IllegalArgumentException.class, () -> parser.parse(page(0, card(STANDARD))));
        assertThrows(IllegalArgumentException.class, () -> parser.parse("<html></html>"));
        assertThrows(IllegalArgumentException.class, () -> parser.parse(page(0, "")));
    }

    @Test void readsUtf16BrowserExport(@TempDir Path temp) throws Exception {
        Path file = temp.resolve("sample.html");
        Files.writeString(file, page(1, card(LOYALTY).replace(NAME, "Täispiim 1L")), StandardCharsets.UTF_16);
        var p = parser.parse(file).products().getFirst();
        assertEquals("Täispiim 1L", p.name());
        assertEquals(BarboraHtmlCatalogueParser.OfferKind.LOYALTY, p.offerKind());
        assertFalse(p.priceConflict());
    }

    @Test void validatesOptionalRealSavedSnapshot() throws Exception {
        String path = System.getProperty("hinnaradar.barbora.sample");
        Assumptions.assumeTrue(path != null && !path.isBlank(), "Optional local real HTML sample");
        var captured = parser.parse(Path.of(path));
        assertEquals(96, captured.advertisedTotal());
        assertEquals(60, captured.products().size());
        assertFalse(captured.completeCatalogue());
        long ordinary = 0, discounts = 0, loyalty = 0, conflicts = 0, eligible = 0;
        for (var p : captured.products()) {
            switch (p.offerKind()) {
                case STANDARD -> ordinary++;
                case DISCOUNT -> discounts++;
                case LOYALTY -> loyalty++;
                default -> { }
            }
            if (p.priceConflict()) conflicts++;
            var state = mapper.map(p).priceState();
            if (state.sellingPrice() != null) {
                eligible++;
                assertTrue(state.partialCoverage());
            }
        }
        System.out.printf("BARBORA SNAPSHOT: loaded=%d advertised=%d ordinary=%d discount=%d loyalty=%d conflicts=%d eligible=%d%n",
                captured.products().size(), captured.advertisedTotal(), ordinary, discounts, loyalty, conflicts, eligible);
        assertEquals(55, ordinary);
        assertEquals(2, discounts);
        assertEquals(3, loyalty);
        assertEquals(0, conflicts);
        assertEquals(55, eligible);
        var known = captured.products().stream().filter(p -> ID.equals(p.id())).findFirst().orElseThrow();
        money("1.05", mapper.map(known).priceState().sellingPrice());
    }
}
