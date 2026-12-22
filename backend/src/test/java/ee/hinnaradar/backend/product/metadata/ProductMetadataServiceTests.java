package ee.hinnaradar.backend.product.metadata;

import ee.hinnaradar.backend.persistence.entity.Brand;
import ee.hinnaradar.backend.persistence.entity.Category;
import ee.hinnaradar.backend.persistence.repository.BrandRepository;
import ee.hinnaradar.backend.persistence.repository.CategoryRepository;
import ee.hinnaradar.backend.product.search.ProductSummary.BrandSummary;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProductMetadataServiceTests {
    private final BrandRepository brands = mock(BrandRepository.class);
    private final CategoryRepository categories = mock(CategoryRepository.class);
    private final ProductMetadataService service = new ProductMetadataService(brands, categories);

    private <T> T identified(T entity, long id) throws Exception {
        var field = entity.getClass().getDeclaredField("id");
        field.setAccessible(true);
        field.set(entity, id);
        return entity;
    }

    @Test void brandsMapToPublicIdAndNameWithPaging() throws Exception {
        var paging = PageRequest.of(1, 2);
        var a = identified(Brand.create("Fixture Brand A", "fixture brand a"), 11L);
        var b = identified(Brand.create("Fixture Brand B", "fixture brand b"), 12L);
        when(brands.findAllByOrderByNormalizedNameAscIdAsc(paging))
                .thenReturn(new PageImpl<>(List.of(a, b), paging, 5));
        var result = service.brands(1, 2);
        assertEquals(List.of(new BrandSummary(11, "Fixture Brand A"),
                new BrandSummary(12, "Fixture Brand B")), result.items());
        assertEquals(1, result.page());
        assertEquals(2, result.size());
        assertEquals(5L, result.totalElements());
        assertEquals(3, result.totalPages());
        assertTrue(result.hasNext());
        assertTrue(result.hasPrevious());
        verify(brands).findAllByOrderByNormalizedNameAscIdAsc(paging);
        verifyNoMoreInteractions(brands);
        verifyNoInteractions(categories);
    }

    @Test void categoriesPreserveParentIdsWithoutRecursiveEntities() throws Exception {
        var root = identified(Category.create("Dairy", "dairy"), 21L);
        var child = identified(Category.create("Milk", "milk"), 22L);
        child.setParent(root);
        var paging = PageRequest.of(0, 20);
        when(categories.findAllByOrderByNameAscIdAsc(paging))
                .thenReturn(new PageImpl<>(List.of(root, child), paging, 2));
        var result = service.categories(0, 20);
        assertEquals(List.of(new CategoryOption(21, "Dairy", "dairy", null),
                new CategoryOption(22, "Milk", "milk", 21L)), result.items());
        assertEquals(2L, result.totalElements());
        assertFalse(result.hasNext());
        assertFalse(result.hasPrevious());
        verify(categories).findAllByOrderByNameAscIdAsc(paging);
        verifyNoMoreInteractions(categories);
        verifyNoInteractions(brands);
    }

    @Test void emptyMetadataReturnsEmptyPage() {
        var paging = PageRequest.of(0, 20);
        when(brands.findAllByOrderByNormalizedNameAscIdAsc(paging))
                .thenReturn(new PageImpl<>(List.of(), paging, 0));
        when(categories.findAllByOrderByNameAscIdAsc(paging))
                .thenReturn(new PageImpl<>(List.of(), paging, 0));
        var a = service.brands(0, 20);
        var b = service.categories(0, 20);
        assertTrue(a.items().isEmpty());
        assertTrue(b.items().isEmpty());
        assertEquals(0L, a.totalElements());
        assertEquals(0, b.totalPages());
    }

    @Test void beyondEndRetainsTotalAndPage() {
        var paging = PageRequest.of(5, 2);
        when(categories.findAllByOrderByNameAscIdAsc(paging))
                .thenReturn(new PageImpl<>(List.of(), paging, 3));
        var result = service.categories(5, 2);
        assertTrue(result.items().isEmpty());
        assertEquals(5, result.page());
        assertEquals(3L, result.totalElements());
        assertEquals(2, result.totalPages());
        assertFalse(result.hasNext());
        assertTrue(result.hasPrevious());
    }

    @Test void paginationIsValidatedBeforeRepositoryAccess() {
        assertThrows(IllegalArgumentException.class, () -> service.brands(-1, 20));
        assertThrows(IllegalArgumentException.class, () -> service.brands(0, 101));
        assertThrows(IllegalArgumentException.class, () -> service.categories(0, 0));
        assertThrows(IllegalArgumentException.class, () -> service.categories(1001, 100));
        verifyNoInteractions(brands, categories);
    }

    @Test void metadataItemsAreImmutableAndDefensivelyCopied() {
        var items = new ArrayList<>(List.of(new BrandSummary(1, "Fixture")));
        var page = new MetadataPage<>(items, 0, 20, 1, 1, false, false);
        items.clear();
        assertEquals(1, page.items().size());
        assertThrows(UnsupportedOperationException.class, () -> page.items().clear());
    }
}
