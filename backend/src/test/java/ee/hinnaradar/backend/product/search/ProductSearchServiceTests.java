package ee.hinnaradar.backend.product.search;

import ee.hinnaradar.backend.persistence.entity.Brand;
import ee.hinnaradar.backend.persistence.entity.Category;
import ee.hinnaradar.backend.persistence.entity.Product;
import ee.hinnaradar.backend.persistence.enums.QuantityUnit;
import ee.hinnaradar.backend.persistence.repository.ProductRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProductSearchServiceTests {
    private final ProductRepository products = mock(ProductRepository.class);
    private final ProductSearchService service = new ProductSearchService(products);

    private <T> T identified(T entity, long id) throws Exception {
        var field = entity.getClass().getDeclaredField("id");
        field.setAccessible(true);
        field.set(entity, id);
        return entity;
    }

    private Product sample(long id) throws Exception {
        var product = identified(Product.create("Täispiim 1 L", "taispiim 1 l"), id);
        product.setBrand(identified(Brand.create("Fixture Brand", "fixture brand"), 11L));
        product.setCategory(identified(Category.create("Piimatooted", "piimatooted"), 22L));
        product.setDescription("Fixture description");
        product.setQuantity(new BigDecimal("1.0000"), QuantityUnit.L);
        product.setImageUrl("https://example.invalid/milk.png");
        return product;
    }

    @Test void forwardsValidatedPatternCombinedFiltersAndPage() throws Exception {
        var criteria = new ProductSearchCriteria("  TÄISPIIM 2,5%  ", 11L, 22L, 1, 2);
        var paging = PageRequest.of(1, 2);
        when(products.searchActiveProducts("%TÄISPIIM 2,5!%%", 11L, 22L, paging))
                .thenReturn(new PageImpl<>(List.of(sample(1), sample(2)), paging, 5));
        var result = service.search(criteria);
        assertEquals(2, result.items().size());
        assertEquals(1, result.page());
        assertEquals(2, result.size());
        assertEquals(5L, result.totalElements());
        assertEquals(3, result.totalPages());
        assertTrue(result.hasNext());
        assertTrue(result.hasPrevious());
        verify(products).searchActiveProducts("%TÄISPIIM 2,5!%%", 11L, 22L, paging);
        verifyNoMoreInteractions(products);
    }

    @Test void summaryMapsCanonicalMetadataOnly() throws Exception {
        var paging = PageRequest.of(0, 20);
        when(products.searchActiveProducts("%", 0L, 0L, paging))
                .thenReturn(new PageImpl<>(List.of(sample(7)), paging, 1));
        var result = service.search(new ProductSearchCriteria(null, null, null, 0, 20));
        var item = result.items().getFirst();
        assertEquals(7L, item.id());
        assertEquals("Täispiim 1 L", item.name());
        assertEquals(new ProductSummary.BrandSummary(11L, "Fixture Brand"), item.brand());
        assertEquals(new ProductSummary.CategorySummary(22L, "Piimatooted", "piimatooted"), item.category());
        assertEquals(0, BigDecimal.ONE.compareTo(item.quantity()));
        assertEquals(QuantityUnit.L, item.quantityUnit());
        assertEquals(1, item.packCount());
        assertFalse(item.variableWeight());
        assertEquals("https://example.invalid/milk.png", item.imageUrl());
        assertFalse(result.hasNext());
        assertFalse(result.hasPrevious());
    }

    @Test void missingMetadataIsNotInvented() throws Exception {
        var product = identified(Product.create("Loose product", "loose product"), 3L);
        product.setVariableWeight(true);
        var paging = PageRequest.of(0, 20);
        when(products.searchActiveProducts("%", 0L, 0L, paging))
                .thenReturn(new PageImpl<>(List.of(product), paging, 1));
        var item = service.search(new ProductSearchCriteria("", null, null, 0, 20)).items().getFirst();
        assertNull(item.brand());
        assertNull(item.category());
        assertNull(item.quantity());
        assertNull(item.quantityUnit());
        assertNull(item.imageUrl());
        assertTrue(item.variableWeight());
    }

    @Test void explicitMultipackTotalIsNotMultipliedAgain() throws Exception {
        var product = sample(2);
        product.setQuantity(new BigDecimal("1.5"), QuantityUnit.L);
        product.setPackCount(3);
        when(products.findByIdAndActiveTrue(2L)).thenReturn(Optional.of(product));
        var result = service.details(2).orElseThrow();
        assertEquals(0, new BigDecimal("1.5").compareTo(result.quantity()));
        assertEquals(3, result.packCount());
    }

    @Test void emptySearchDoesNotInventResults() {
        var paging = PageRequest.of(0, 20);
        when(products.searchActiveProducts("%missing%", 0L, 0L, paging))
                .thenReturn(new PageImpl<>(List.of(), paging, 0));
        var result = service.search(new ProductSearchCriteria("missing", null, null, 0, 20));
        assertTrue(result.items().isEmpty());
        assertEquals(0L, result.totalElements());
        assertEquals(0, result.totalPages());
        assertFalse(result.hasNext());
        assertFalse(result.hasPrevious());
    }

    @Test void beyondEndPreservesRequestedPageAndCorrectTotal() {
        var paging = PageRequest.of(4, 2);
        when(products.searchActiveProducts("%", 0L, 0L, paging))
                .thenReturn(new PageImpl<>(List.of(), paging, 3));
        var result = service.search(new ProductSearchCriteria(null, null, null, 4, 2));
        assertTrue(result.items().isEmpty());
        assertEquals(4, result.page());
        assertEquals(2, result.size());
        assertEquals(3L, result.totalElements());
        assertEquals(2, result.totalPages());
        assertFalse(result.hasNext());
        assertTrue(result.hasPrevious());
    }

    @Test void detailsIncludeDescriptionAndSamePublicMetadata() throws Exception {
        when(products.findByIdAndActiveTrue(12L)).thenReturn(Optional.of(sample(12)));
        var result = service.details(12).orElseThrow();
        assertEquals(12L, result.id());
        assertEquals("Täispiim 1 L", result.name());
        assertEquals("Fixture Brand", result.brand().name());
        assertEquals("piimatooted", result.category().slug());
        assertEquals("Fixture description", result.description());
        assertEquals(QuantityUnit.L, result.quantityUnit());
        assertEquals(1, result.packCount());
        assertFalse(result.variableWeight());
        assertEquals("https://example.invalid/milk.png", result.imageUrl());
        verify(products).findByIdAndActiveTrue(12L);
        verifyNoMoreInteractions(products);
    }

    @Test void absentProductReturnsEmptyWithoutFallback() {
        when(products.findByIdAndActiveTrue(99L)).thenReturn(Optional.empty());
        assertTrue(service.details(99).isEmpty());
        verify(products).findByIdAndActiveTrue(99L);
        verifyNoMoreInteractions(products);
    }

    @Test void invalidIdIsRejectedBeforeRepositoryAccess() {
        assertThrows(IllegalArgumentException.class, () -> service.details(0));
        assertThrows(IllegalArgumentException.class, () -> service.details(-1));
        verifyNoInteractions(products);
    }

    @Test void nullCriteriaIsRejectedBeforeRepositoryAccess() {
        assertThrows(NullPointerException.class, () -> service.search(null));
        verifyNoInteractions(products);
    }

    @Test void pageItemsAreDefensivelyCopiedAndImmutable() throws Exception {
        var p = sample(1);
        // Get a real mapped DTO rather than constructing one separately.
        var paging = PageRequest.of(0, 20);
        when(products.searchActiveProducts("%", 0L, 0L, paging))
                .thenReturn(new PageImpl<>(List.of(p), paging, 1));
        var items = new ArrayList<>(service.search(new ProductSearchCriteria(null, null, null, 0, 20)).items());
        var page = new ProductSearchPage(items, 0, 20, 1, 1, false, false);
        items.clear();
        assertEquals(1, page.items().size());
        assertThrows(UnsupportedOperationException.class, () -> page.items().clear());
    }
}
