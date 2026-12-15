package ee.hinnaradar.backend.collection.retailer.rimi;

import ee.hinnaradar.backend.collection.http.*;
import java.net.URI;
import java.net.http.HttpHeaders;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RimiHttpCatalogueSourceTests {
    private static final URI FIRST = URI.create("https://www.rimi.ee/epood/ee/tooted/piim/c/SH-11");
    private static final URI SECOND = URI.create(FIRST + "?currentPage=2");
    private final CollectionHttpClient http = mock(CollectionHttpClient.class);
    private RimiHttpCatalogueSource source(int pages, int products) {
        return new RimiHttpCatalogueSource(http, new RimiHtmlCatalogueParser(), pages, products);
    }
    private void page(URI uri, String id, URI next) throws Exception {
        String html = "<ul class='product-grid'><li><div class='card' data-product-code='" + id
            + "' data-gtm-eec-product='{\"id\":\"" + id + "\",\"currency\":\"EUR\",\"price\":1.25}'>"
            + "<a class='card__url' href='/epood/ee/tooted/piim/p/" + id + "'>Milk</a>"
            + "<div class='card__name'>Milk 1l</div><div class='card__price'><span class='sr-only'>1.25 &#8364; per tk</span></div>"
            + "<div class='card__cart-btn'></div></div></li></ul>"
            + (next == null ? "" : "<nav class='pagination'><a rel='next' href='" + next + "'>Next</a></nav>");
        when(http.get(new CollectionHttpRequest("rimi", uri))).thenReturn(new CollectionHttpResponse(uri, 200,
            HttpHeaders.of(Map.of(), (a,b) -> true), html.getBytes(StandardCharsets.UTF_8), 1));
    }
    @Test void retrievesTwoPages() throws Exception {
        page(FIRST,"1",SECOND); page(SECOND,"2",null);
        var products = new ArrayList<RimiHtmlCatalogueParser.Product>();
        source(2,2).collect(FIRST,products::add);
        assertEquals(List.of("1","2"),products.stream().map(RimiHtmlCatalogueParser.Product::id).toList());
        assertEquals("1.25",products.getFirst().sellingPrice().toPlainString());
    }
    @Test void rejectsExternalUrlBeforeNetwork() {
        assertThrows(IllegalArgumentException.class, () -> source(2,2).collect(URI.create("https://example.com/"), p -> {}));
        verifyNoInteractions(http);
    }
    @Test void stopsAtPageLimit() throws Exception {
        page(FIRST,"1",SECOND);
        assertThrows(IllegalStateException.class, () -> source(1,2).collect(FIRST,p -> {}));
        verify(http,never()).get(new CollectionHttpRequest("rimi",SECOND));
    }
    @Test void rejectsRepeatedProduct() throws Exception {
        page(FIRST,"1",SECOND); page(SECOND,"1",null);
        assertThrows(IllegalStateException.class, () -> source(2,2).collect(FIRST,p -> {}));
    }
    @Test void enforcesProductLimit() throws Exception {
        page(FIRST,"1",SECOND); page(SECOND,"2",null);
        var ids = new ArrayList<String>();
        assertThrows(IllegalStateException.class, () -> source(2,1).collect(FIRST,p -> ids.add(p.id())));
        assertEquals(List.of("1"),ids);
    }

    @Test void rejectsDuplicateParametersBeforeNetwork() {
        URI bad = URI.create(FIRST + "?currentPage=1&currentPage=2");
        assertThrows(IllegalArgumentException.class, () -> source(2,2).collect(bad,p -> {}));
        verifyNoInteractions(http);
    }
    @Test void rejectsNonInitialPageBeforeNetwork() {
        assertThrows(IllegalArgumentException.class, () -> source(2,2).collect(SECOND,p -> {}));
        verifyNoInteractions(http);
    }
    @Test void rejectsSkippedPage() throws Exception {
        URI bad = URI.create(FIRST + "?currentPage=3");
        page(FIRST,"1",bad);
        assertThrows(IllegalStateException.class, () -> source(3,3).collect(FIRST,p -> {}));
        verify(http,never()).get(new CollectionHttpRequest("rimi",bad));
    }
    @Test void rejectsChangedPageSize() throws Exception {
        URI bad = URI.create(FIRST + "?currentPage=2&pageSize=80");
        page(FIRST,"1",bad);
        assertThrows(IllegalStateException.class, () -> source(2,2).collect(FIRST,p -> {}));
        verify(http,never()).get(new CollectionHttpRequest("rimi",bad));
    }
    @Test void acceptsExplicitDefaultPageSize() throws Exception {
        URI next = URI.create(FIRST + "?pageSize=40&currentPage=2");
        page(FIRST,"1",next); page(next,"2",null);
        var ids = new ArrayList<String>();
        source(2,2).collect(FIRST,p -> ids.add(p.id()));
        assertEquals(List.of("1","2"),ids);
    }
    @Test void rejectsBackwardPage() throws Exception {
        page(FIRST,"1",SECOND);
        URI back = URI.create(FIRST + "?currentPage=1");
        page(SECOND,"2",back);
        assertThrows(IllegalStateException.class, () -> source(3,3).collect(FIRST,p -> {}));
        verify(http,never()).get(new CollectionHttpRequest("rimi",back));
    }
}
