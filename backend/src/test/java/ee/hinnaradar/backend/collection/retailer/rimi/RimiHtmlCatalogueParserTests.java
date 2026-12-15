package ee.hinnaradar.backend.collection.retailer.rimi;
import java.net.URI;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class RimiHtmlCatalogueParserTests {
    private final RimiHtmlCatalogueParser parser = new RimiHtmlCatalogueParser();
    private final URI uri = URI.create("https://www.rimi.ee/epood/ee/tooted/test/c/SH-11");
    private String html(String price) {
        return """
            <ul class="product-grid"><li><div class="card" data-product-code="123"
            data-gtm-eec-product='{"id":"123","currency":"EUR","price":1.59,"category":"SH-11","brand":null}'>
            <a class="card__url" href="/epood/ee/tooted/test/p/123"></a>
            <p class="card__name">Synthetic milk 500g</p>
            """ + price + "</div></li></ul>";
    }
    @Test void visiblePrice() {
        var p = parser.parse(html("<div class='card__price'><span class='sr-only'>1.59 \u20ac per tk</span></div><p class='card__price-per'>3,18 \u20ac/kg</p>"), uri).products().getFirst();
        assertEquals(new BigDecimal("1.59"), p.sellingPrice());
        assertEquals(new BigDecimal("3.18"), p.unitPrice());
        assertEquals("500g", p.quantityText());
        assertFalse(p.priceConflict());
    }
    @Test void unavailableDoesNotUseAnalyticsPrice() {
        var p = parser.parse(html("<p class='card__price-per'>Ei ole saadaval</p>"), uri).products().getFirst();
        assertNull(p.sellingPrice()); assertEquals("UNAVAILABLE", p.availability());
    }
    @Test void conditionalPromotionDoesNotReplaceSellingPrice() {
        var p = parser.parse(html("<div class='card__price'><span class='sr-only'>1.59 \u20ac per tk</span></div><div class='price-label__text'>2 ja enam</div><div class='price-label__price'>1,25 \u20ac</div>"), uri).products().getFirst();
        assertEquals(new BigDecimal("1.59"), p.sellingPrice()); assertEquals("2 ja enam", p.promotionText());
    }
    @Test void nestedRealisticPriceMarkup() {
        var p = parser.parse(html("<div class='card__price'><span class='sr-only'>1.59 \u20ac\n per tk</span></div><p class='card__price-per'><span class='sr-only'>Unit price: 3,18 \u20ac/kg</span><span aria-hidden='true'>3,18 \u20ac/kg</span></p><div class='card__old-price'><span class='sr-only'>Regular price: 1,99 \u20ac</span><span aria-hidden='true'>1,99\u20ac</span></div>"), uri).products().getFirst();
        assertEquals(new BigDecimal("1.59"), p.sellingPrice());
        assertEquals(new BigDecimal("3.18"), p.unitPrice());
        assertEquals(new BigDecimal("1.99"), p.regularPrice());
    }
    @Test void rejectsMissingGrid() { assertThrows(IllegalArgumentException.class, () -> parser.parse("<html>error</html>", uri)); }
    @Test void followsNextLink() {
        var p = parser.parse(html("") + "<nav class='pagination'><a rel='next' href='?currentPage=2'>Next</a></nav>", uri);
        assertEquals("currentPage=2", p.nextPage().getQuery());
    }
    @Test void rejectsExternalNextLink() {
        assertThrows(IllegalArgumentException.class, () -> parser.parse(html("") + "<nav class='pagination'><a rel='next' href='https://example.org/'>Next</a></nav>", uri));
    }
}