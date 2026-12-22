package ee.hinnaradar.backend.product.search;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProductSearchCriteriaTests {
    private ProductSearchCriteria query(String q) {
        return new ProductSearchCriteria(q, null, null, 0, 20);
    }

    @Test void defaultsRepresentAnUnfilteredFirstPage() {
        var criteria = new ProductSearchCriteria(null, null, null,
                ProductSearchCriteria.DEFAULT_PAGE, ProductSearchCriteria.DEFAULT_SIZE);
        assertEquals("", criteria.q());
        assertEquals("%", criteria.namePattern());
        assertEquals(0L, criteria.brandFilter());
        assertEquals(0L, criteria.categoryFilter());
        assertEquals(0, criteria.page());
        assertEquals(20, criteria.size());
    }

    @Test void blankTextMeansNoTextFilter() {
        assertEquals("%", query("   ").namePattern());
    }

    @Test void trimsOutsideWhitespaceWithoutChangingEstonianText() {
        var criteria = query("  TÄISPIIM 2,5%  ");
        assertEquals("TÄISPIIM 2,5%", criteria.q());
        assertEquals("%TÄISPIIM 2,5!%%", criteria.namePattern());
    }

    @Test void escapesAllLikeMetacharactersInCorrectOrder() {
        assertEquals("%!!!%!_%", query("!%_").namePattern());
    }

    @Test void preservesApostrophesAsLiteralBoundParameterContent() {
        assertEquals("%O'Neil%", query("O'Neil").namePattern());
    }

    @Test void doesNotRemoveAccentMarks() {
        assertEquals("%õäöü%", query("õäöü").namePattern());
    }

    @Test void supportsPositiveFilterIds() {
        var c = new ProductSearchCriteria("piim", 4L, 9L, 1, 50);
        assertEquals(4L, c.brandFilter());
        assertEquals(9L, c.categoryFilter());
        assertEquals(1, c.page());
        assertEquals(50, c.size());
    }

    @Test void rejectsNonPositiveFilterIds() {
        assertThrows(IllegalArgumentException.class, () -> new ProductSearchCriteria("", 0L, null, 0, 20));
        assertThrows(IllegalArgumentException.class, () -> new ProductSearchCriteria("", -1L, null, 0, 20));
        assertThrows(IllegalArgumentException.class, () -> new ProductSearchCriteria("", null, 0L, 0, 20));
        assertThrows(IllegalArgumentException.class, () -> new ProductSearchCriteria("", null, -1L, 0, 20));
    }

    @Test void rejectsNegativePageAndInvalidPageSizes() {
        assertThrows(IllegalArgumentException.class, () -> new ProductSearchCriteria("", null, null, -1, 20));
        assertThrows(IllegalArgumentException.class, () -> new ProductSearchCriteria("", null, null, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new ProductSearchCriteria("", null, null, 0, 101));
    }

    @Test void allowsMaximumSizeAndOffsetBoundaries() {
        var c = new ProductSearchCriteria("", null, null, 1000, 100);
        assertEquals(1000, c.page());
        assertEquals(100, c.size());
    }

    @Test void rejectsExcessiveOffsetsWithoutIntegerOverflow() {
        assertThrows(IllegalArgumentException.class, () -> new ProductSearchCriteria("", null, null, 1001, 100));
        assertThrows(IllegalArgumentException.class, () -> new ProductSearchCriteria("", null, null, Integer.MAX_VALUE, 100));
    }

    @Test void validatesUnicodeCodePointLength() {
        assertEquals(200, query("õ".repeat(200)).q().length());
        assertEquals(200, query("😀".repeat(200)).q().codePointCount(0, 400));
        assertThrows(IllegalArgumentException.class, () -> query("😀".repeat(201)));
    }

    @Test void rejectsUnsupportedControlAndFormatCharacters() {
        assertThrows(IllegalArgumentException.class, () -> query("piim\n"));
        assertThrows(IllegalArgumentException.class, () -> query("piim\u0000"));
        assertThrows(IllegalArgumentException.class, () -> query("pi\u200Bim"));
        assertThrows(IllegalArgumentException.class, () -> query("\uD800"));
    }
}
