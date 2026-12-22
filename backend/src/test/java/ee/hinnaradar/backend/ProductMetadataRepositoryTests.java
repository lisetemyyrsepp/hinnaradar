package ee.hinnaradar.backend;

import ee.hinnaradar.backend.persistence.entity.Brand;
import ee.hinnaradar.backend.persistence.entity.Category;
import ee.hinnaradar.backend.persistence.repository.BrandRepository;
import ee.hinnaradar.backend.persistence.repository.CategoryRepository;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "hinnaradar.collection.scheduling.enabled=false")
@Testcontainers
class ProductMetadataRepositoryTests {
    @Container @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18");

    @Autowired JdbcTemplate jdbc;
    @Autowired BrandRepository brands;
    @Autowired CategoryRepository categories;
    Long brandB, brandA, root, childA, childB;

    @BeforeEach void setup() {
        // Deliberately insert names out of order.
        brandB = jdbc.queryForObject("""
                insert into brands(name, normalized_name)
                values ('Fixture B', 'metadata fixture b') returning id
                """, Long.class);
        brandA = jdbc.queryForObject("""
                insert into brands(name, normalized_name)
                values ('Fixture A', 'metadata fixture a') returning id
                """, Long.class);
        root = category("Metadata Fixture Z Root", "metadata-fixture-root", null);
        childA = category("Metadata Fixture A Child", "metadata-fixture-a", root);
        childB = category("Metadata Fixture A Child", "metadata-fixture-b", root);
    }

    private Long category(String name, String slug, Long parentId) {
        return jdbc.queryForObject("""
                insert into categories(name, slug, parent_id)
                values (?, ?, ?) returning id
                """, Long.class, name, slug, parentId);
    }

    @AfterEach void cleanup() {
        jdbc.update("delete from categories where slug in ('metadata-fixture-a','metadata-fixture-b')");
        jdbc.update("delete from categories where slug='metadata-fixture-root'");
        jdbc.update("delete from brands where normalized_name like 'metadata fixture %'");
    }

    @Test void brandsArePagedByNormalizedNameEvenWithoutProducts() {
        var first = brands.findAllByOrderByNormalizedNameAscIdAsc(PageRequest.of(0, 1));
        var second = brands.findAllByOrderByNormalizedNameAscIdAsc(PageRequest.of(1, 1));
        assertEquals(2L, first.getTotalElements());
        assertEquals(List.of(brandA), first.getContent().stream().map(Brand::getId).toList());
        assertEquals(List.of(brandB), second.getContent().stream().map(Brand::getId).toList());
        assertTrue(first.hasNext());
        assertFalse(second.hasNext());
    }

    @Test void categoriesUseNameThenIdOrderAndIncludeRootsAndChildren() {
        var first = categories.findAllByOrderByNameAscIdAsc(PageRequest.of(0, 1));
        var second = categories.findAllByOrderByNameAscIdAsc(PageRequest.of(1, 1));
        var third = categories.findAllByOrderByNameAscIdAsc(PageRequest.of(2, 1));
        assertEquals(3L, first.getTotalElements());
        assertEquals(List.of(childA), first.getContent().stream().map(Category::getId).toList());
        assertEquals(List.of(childB), second.getContent().stream().map(Category::getId).toList());
        assertEquals(List.of(root), third.getContent().stream().map(Category::getId).toList());
    }

    @Test void parentMetadataIsFetchedOutsideRepositoryCall() {
        var page = categories.findAllByOrderByNameAscIdAsc(PageRequest.of(0, 20));
        assertEquals(root, page.getContent().getFirst().getParent().getId());
        assertEquals("Metadata Fixture Z Root", page.getContent().getFirst().getParent().getName());
        assertNull(page.getContent().getLast().getParent());
    }

    @Test void pagesBeyondEndRetainCorrectTotals() {
        var b = brands.findAllByOrderByNormalizedNameAscIdAsc(PageRequest.of(8, 1));
        var c = categories.findAllByOrderByNameAscIdAsc(PageRequest.of(8, 1));
        assertTrue(b.getContent().isEmpty());
        assertTrue(c.getContent().isEmpty());
        assertEquals(2L, b.getTotalElements());
        assertEquals(3L, c.getTotalElements());
    }
}
