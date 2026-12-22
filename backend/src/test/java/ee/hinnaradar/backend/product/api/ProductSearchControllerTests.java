package ee.hinnaradar.backend.product.api;

import ee.hinnaradar.backend.persistence.enums.QuantityUnit;
import ee.hinnaradar.backend.product.search.ProductDetails;
import ee.hinnaradar.backend.product.search.ProductSearchCriteria;
import ee.hinnaradar.backend.product.search.ProductSearchPage;
import ee.hinnaradar.backend.product.search.ProductSearchService;
import ee.hinnaradar.backend.product.search.ProductSummary;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ProductSearchControllerTests {
    private ProductSearchService service;
    private MockMvc mvc;

    @BeforeEach void setup() {
        service = mock(ProductSearchService.class);
        mvc = MockMvcBuilders.standaloneSetup(new ProductSearchController(service))
                .setControllerAdvice(new ProductApiExceptionHandler())
                .build();
    }

    private ProductSummary milk() {
        return new ProductSummary(17, "Täispiim 1 L",
                new ProductSummary.BrandSummary(11, "Fixture Brand"),
                new ProductSummary.CategorySummary(22, "Piimatooted", "piimatooted"),
                BigDecimal.ONE, QuantityUnit.L, 1, false, "https://example.invalid/milk.png");
    }

    @Test void defaultSearchReturnsStablePublicEnvelope() throws Exception {
        var criteria = new ProductSearchCriteria(null, null, null, 0, 20);
        when(service.search(criteria)).thenReturn(new ProductSearchPage(
                List.of(milk()), 0, 20, 1, 1, false, false));
        mvc.perform(get("/api/products").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.items[0].id").value(17))
                .andExpect(jsonPath("$.items[0].name").value("Täispiim 1 L"))
                .andExpect(jsonPath("$.items[0].brand.id").value(11))
                .andExpect(jsonPath("$.items[0].category.slug").value("piimatooted"))
                .andExpect(jsonPath("$.items[0].quantity").value(1))
                .andExpect(jsonPath("$.items[0].quantityUnit").value("L"))
                .andExpect(jsonPath("$.items[0].packCount").value(1))
                .andExpect(jsonPath("$.items[0].variableWeight").value(false))
                .andExpect(jsonPath("$.items[0].imageUrl").value("https://example.invalid/milk.png"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.hasNext").value(false))
                .andExpect(jsonPath("$.hasPrevious").value(false))
                .andExpect(jsonPath("$.content").doesNotExist())
                .andExpect(jsonPath("$.items[0].normalizedName").doesNotExist())
                .andExpect(jsonPath("$.items[0].price").doesNotExist())
                .andExpect(jsonPath("$.items[0].description").doesNotExist())
                .andExpect(jsonPath("$.items[0].matchingStatus").doesNotExist());
        verify(service).search(criteria);
        verifyNoMoreInteractions(service);
    }

    @Test void forwardsTextAndCombinedFilters() throws Exception {
        var criteria = new ProductSearchCriteria("TÄISPIIM 2,5%", 11L, 22L, 1, 2);
        when(service.search(criteria)).thenReturn(new ProductSearchPage(
                List.of(milk()), 1, 2, 3, 2, false, true));
        mvc.perform(get("/api/products").param("q", "  TÄISPIIM 2,5%  ")
                        .param("brandId", "11").param("categoryId", "22")
                        .param("page", "1").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.hasPrevious").value(true));
        verify(service).search(criteria);
    }

    @Test void validUnknownFilterReturnsEmptyPage() throws Exception {
        var criteria = new ProductSearchCriteria(null, 999L, null, 0, 20);
        when(service.search(criteria)).thenReturn(new ProductSearchPage(
                List.of(), 0, 20, 0, 0, false, false));
        mvc.perform(get("/api/products").param("brandId", "999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));
        verify(service).search(criteria);
    }

    @Test void outOfRangePageIsAValidEmptyResult() throws Exception {
        var criteria = new ProductSearchCriteria("milk", null, null, 4, 2);
        when(service.search(criteria)).thenReturn(new ProductSearchPage(
                List.of(), 4, 2, 3, 2, false, true));
        mvc.perform(get("/api/products").param("q", "milk").param("page", "4").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.page").value(4))
                .andExpect(jsonPath("$.totalElements").value(3));
        verify(service).search(criteria);
    }

    @Test void productDetailsContainDescriptionButNoPersistenceFields() throws Exception {
        var s = milk();
        when(service.details(17L)).thenReturn(Optional.of(new ProductDetails(
                s.id(), s.name(), s.brand(), s.category(), s.quantity(), s.quantityUnit(),
                s.packCount(), s.variableWeight(), s.imageUrl(), "Fixture description")));
        mvc.perform(get("/api/products/17"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(17))
                .andExpect(jsonPath("$.name").value("Täispiim 1 L"))
                .andExpect(jsonPath("$.description").value("Fixture description"))
                .andExpect(jsonPath("$.brand.name").value("Fixture Brand"))
                .andExpect(jsonPath("$.createdAt").doesNotExist())
                .andExpect(jsonPath("$.identifiers").doesNotExist())
                .andExpect(jsonPath("$.retailerProducts").doesNotExist());
        verify(service).details(17L);
        verifyNoMoreInteractions(service);
    }

    @Test void missingProductReturnsSafe404() throws Exception {
        when(service.details(99L)).thenReturn(Optional.empty());
        mvc.perform(get("/api/products/99"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Product not found"))
                .andExpect(jsonPath("$.trace").doesNotExist())
                .andExpect(jsonPath("$.exception").doesNotExist());
        verify(service).details(99L);
    }

    @Test void invalidPageAndSizeReturn400BeforeServiceAccess() throws Exception {
        for (String page : List.of("-1", "abc", "", "1.5", "2147483648")) {
            mvc.perform(get("/api/products").param("page", page))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        for (String size : List.of("0", "101", "")) {
            mvc.perform(get("/api/products").param("size", size))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        mvc.perform(get("/api/products").param("page", "1001").param("size", "100"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test void invalidBrandAndCategoryIdsReturn400() throws Exception {
        for (String key : List.of("brandId", "categoryId")) {
            for (String id : List.of("0", "-1", "", "9223372036854775808")) {
                mvc.perform(get("/api/products").param(key, id))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
            }
        }
        verifyNoInteractions(service);
    }

    @Test void repeatedAndUnknownParametersAreRejected() throws Exception {
        mvc.perform(get("/api/products").param("page", "0", "1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(get("/api/products").param("sort", "price"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        verifyNoInteractions(service);
    }

    @Test void excessiveTextReturnsSafe400() throws Exception {
        mvc.perform(get("/api/products").param("q", "a".repeat(201)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("Search text must not exceed 200 characters"))
                .andExpect(jsonPath("$.trace").doesNotExist());
        verifyNoInteractions(service);
    }

    @Test void invalidPathIdsReturn400BeforeServiceAccess() throws Exception {
        for (String id : List.of("0", "-1", "abc", "1.5", "9223372036854775808")) {
            mvc.perform(get("/api/products/{id}", id))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        verifyNoInteractions(service);
    }

    @Test void writeMethodsAreNotExposed() throws Exception {
        mvc.perform(post("/api/products"))
                .andExpect(status().isMethodNotAllowed());
        mvc.perform(delete("/api/products/17"))
                .andExpect(status().isMethodNotAllowed());
        verifyNoInteractions(service);
    }
}
