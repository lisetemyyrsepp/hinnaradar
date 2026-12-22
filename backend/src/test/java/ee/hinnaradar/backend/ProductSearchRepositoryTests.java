package ee.hinnaradar.backend;

import ee.hinnaradar.backend.persistence.entity.Product;
import ee.hinnaradar.backend.persistence.repository.ProductRepository;
import ee.hinnaradar.backend.product.search.ProductSearchCriteria;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "hinnaradar.collection.scheduling.enabled=false")
@Testcontainers
class ProductSearchRepositoryTests {
    @Container @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18");

    @Autowired JdbcTemplate jdbc;
    @Autowired ProductRepository products;
    Long brandA, brandB, parent, dairy, plant;
    Long milkA, milkB, oat, estonian, literal, plain, alias, apostrophe, inactive;

    @BeforeEach void setup() {
        brandA = brand("Search Fixture A");
        brandB = brand("Search Fixture B");
        parent = category("Search Fixture Food", "search-fixture-food", null);
        dairy = category("Search Fixture Dairy", "search-fixture-dairy", parent);
        plant = category("Search Fixture Plant", "search-fixture-plant", parent);
        milkA = product("Fixture Milk 1 L", "search fixture milk", brandA, dairy, true);
        milkB = product("Fixture Milk 2 L", "search fixture milk", brandB, dairy, true);
        oat = product("Fixture Oat Drink", "search fixture oat", brandA, plant, true);
        estonian = product("Õrn TÄISPIIM", "search fixture unicode", null, dairy, true);
        literal = product("Fixture 50%_! Special", "search fixture literal", null, null, true);
        plain = product("Fixture 50AB Special", "search fixture plain", null, null, true);
        alias = product("Fixture Alias Product", "search fixture keyword-only", null, null, true);
        apostrophe = product("Fixture O'Neil", "search fixture apostrophe", null, null, true);
        inactive = product("Fixture Milk Hidden", "search fixture hidden", brandA, dairy, false);
    }

    @AfterEach void cleanup() {
        // Dedicated Testcontainers database, never the application's local DB.
        jdbc.update("delete from products where normalized_name like 'search fixture %'");
        jdbc.update("delete from categories where slug in ('search-fixture-dairy', 'search-fixture-plant')");
        jdbc.update("delete from categories where slug='search-fixture-food'");
        jdbc.update("delete from brands where normalized_name like 'search fixture %'");
    }

    private Long brand(String name) {
        return jdbc.queryForObject("""
                insert into brands(name, normalized_name)
                values (?, lower(?)) returning id
                """, Long.class, name, name);
    }

    private Long category(String name, String slug, Long parentId) {
        return jdbc.queryForObject("""
                insert into categories(name, slug, parent_id)
                values (?, ?, ?) returning id
                """, Long.class, name, slug, parentId);
    }

    private Long product(String name, String normalizedName, Long brandId,
                         Long categoryId, boolean active) {
        return jdbc.queryForObject("""
                insert into products(name, normalized_name, brand_id, category_id, active)
                values (?, ?, ?, ?, ?) returning id
                """, Long.class, name, normalizedName, brandId, categoryId, active);
    }

    private Page<Product> search(String q, Long brandId, Long categoryId, int page, int size) {
        var criteria = new ProductSearchCriteria(q, brandId, categoryId, page, size);
        return products.searchActiveProducts(criteria.namePattern(), criteria.brandFilter(),
                criteria.categoryFilter(), PageRequest.of(criteria.page(), criteria.size()));
    }

    private List<Long> ids(String q, Long brandId, Long categoryId) {
        return search(q, brandId, categoryId, 0, 100).getContent().stream().map(Product::getId).toList();
    }

    @Test void unfilteredSearchRetainsOptionalMetadataAndExcludesInactive() {
        var result = search(null, null, null, 0, 20);
        assertEquals(8L, result.getTotalElements());
        var ids = result.getContent().stream().map(Product::getId).toList();
        assertTrue(ids.containsAll(List.of(milkA, milkB, oat, estonian, literal, plain, alias, apostrophe)));
        assertFalse(ids.contains(inactive));
    }

    @Test void searchesCaseInsensitiveLiteralSubstring() {
        assertEquals(List.of(milkA, milkB), ids("  mILk  ", null, null));
    }

    @Test void searchesEstonianLettersWithoutRemovingAccents() {
        assertEquals(List.of(estonian), ids("täispiim", null, null));
        assertEquals(List.of(estonian), ids("õRN", null, null));
        assertTrue(ids("taispiim", null, null).isEmpty());
    }

    @Test void matchesCanonicalNormalizedNameAsWellAsDisplayName() {
        assertEquals(List.of(alias), ids("KEYWORD-ONLY", null, null));
        assertEquals(List.of(alias), ids("alias product", null, null));
    }

    @Test void filtersByBrand() {
        assertEquals(List.of(milkA, oat), ids(null, brandA, null));
    }

    @Test void filtersByExactCategory() {
        assertEquals(List.of(milkA, milkB, estonian), ids(null, null, dairy));
        // Parent filters are exact, not a recursive descendant expansion.
        assertTrue(ids(null, null, parent).isEmpty());
    }

    @Test void combinesTextAndBothFiltersWithAndSemantics() {
        assertEquals(List.of(milkA), ids("milk", brandA, dairy));
        assertTrue(ids("milk", brandB, plant).isEmpty());
        assertTrue(ids("oat", brandA, dairy).isEmpty());
    }

    @Test void unknownPositiveFilterIdsReturnAnEmptyPage() {
        assertEquals(0L, search(null, Long.MAX_VALUE, null, 0, 20).getTotalElements());
        assertEquals(0L, search(null, null, Long.MAX_VALUE, 0, 20).getTotalElements());
    }

    @Test void percentUnderscoreAndEscapeCharacterAreLiteral() {
        assertEquals(List.of(literal), ids("%", null, null));
        assertEquals(List.of(literal), ids("_", null, null));
        assertEquals(List.of(literal), ids("!", null, null));
        assertEquals(List.of(literal), ids("50%_!", null, null));
    }

    @Test void apostropheAndSqlLookingTextAreNotInterpretedAsQueries() {
        assertEquals(List.of(apostrophe), ids("O'Neil", null, null));
        assertTrue(ids("%' OR 1=1 --", null, null).isEmpty());
    }

    @Test void equalNormalizedNamesAreOrderedByIdAcrossPages() {
        var page0 = search("milk", null, null, 0, 1);
        var page1 = search("milk", null, null, 1, 1);
        assertEquals(2L, page0.getTotalElements());
        assertEquals(2, page0.getTotalPages());
        assertEquals(2L, page1.getTotalElements());
        assertEquals(milkA, page0.getContent().getFirst().getId());
        assertEquals(milkB, page1.getContent().getFirst().getId());
        assertTrue(page0.hasNext());
        assertFalse(page1.hasNext());
    }

    @Test void pageBeyondEndRetainsAccurateTotal() {
        var page = search("milk", null, null, 5, 1);
        assertTrue(page.getContent().isEmpty());
        assertEquals(2L, page.getTotalElements());
        assertEquals(2, page.getTotalPages());
    }

    @Test void metadataIsAvailableForMappingOutsideRepositoryCall() {
        var product = search("milk", brandA, dairy, 0, 10).getContent().getFirst();
        assertEquals("Search Fixture A", product.getBrand().getName());
        assertEquals("Search Fixture Dairy", product.getCategory().getName());
        var detached = products.findByIdAndActiveTrue(milkA).orElseThrow();
        assertEquals("Search Fixture A", detached.getBrand().getName());
        assertEquals("search-fixture-dairy", detached.getCategory().getSlug());
        var noMetadata = products.findByIdAndActiveTrue(literal).orElseThrow();
        assertNull(noMetadata.getBrand());
        assertNull(noMetadata.getCategory());
    }

    @Test void detailsExcludeInactiveAndMissingProducts() {
        assertTrue(products.findByIdAndActiveTrue(milkA).isPresent());
        assertTrue(products.findByIdAndActiveTrue(inactive).isEmpty());
        assertTrue(products.findByIdAndActiveTrue(Long.MAX_VALUE).isEmpty());
    }
}
