package ee.hinnaradar.backend.product.api;

import ee.hinnaradar.backend.product.metadata.CategoryOption;
import ee.hinnaradar.backend.product.metadata.MetadataPage;
import ee.hinnaradar.backend.product.metadata.ProductMetadataService;
import ee.hinnaradar.backend.product.search.ProductSummary.BrandSummary;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ProductMetadataControllerTests {
    private ProductMetadataService service;
    private MockMvc mvc;

    @BeforeEach void setup() {
        service = mock(ProductMetadataService.class);
        mvc = MockMvcBuilders.standaloneSetup(new ProductMetadataController(service))
                .setControllerAdvice(new ProductApiExceptionHandler())
                .build();
    }

    @Test void listsBrandsWithDefaultPagination() throws Exception {
        when(service.brands(0, 20)).thenReturn(new MetadataPage<>(
                List.of(new BrandSummary(11, "Fixture Brand")), 0, 20, 1, 1, false, false));
        mvc.perform(get("/api/brands").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(11))
                .andExpect(jsonPath("$.items[0].name").value("Fixture Brand"))
                .andExpect(jsonPath("$.items[0].normalizedName").doesNotExist())
                .andExpect(jsonPath("$.items[0].createdAt").doesNotExist())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(1));
        verify(service).brands(0, 20);
        verifyNoMoreInteractions(service);
    }

    @Test void listsFlatCategoriesWithParentIdAndExplicitPaging() throws Exception {
        when(service.categories(1, 2)).thenReturn(new MetadataPage<>(
                List.of(new CategoryOption(22, "Milk", "milk", 21L),
                        new CategoryOption(23, "Plant", "plant", null)),
                1, 2, 4, 2, false, true));
        mvc.perform(get("/api/categories").param("page", "1").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(22))
                .andExpect(jsonPath("$.items[0].name").value("Milk"))
                .andExpect(jsonPath("$.items[0].slug").value("milk"))
                .andExpect(jsonPath("$.items[0].parentId").value(21))
                .andExpect(jsonPath("$.items[0].parent").doesNotExist())
                .andExpect(jsonPath("$.items[1].parentId").doesNotExist())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.hasPrevious").value(true));
        verify(service).categories(1, 2);
        verifyNoMoreInteractions(service);
    }

    @Test void emptyMetadataAndBeyondEndAreValid() throws Exception {
        when(service.categories(9, 20)).thenReturn(new MetadataPage<>(
                List.of(), 9, 20, 1, 1, false, true));
        mvc.perform(get("/api/categories").param("page", "9"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.page").value(9));
    }

    @Test void invalidPaginationUsesSharedSafeError() throws Exception {
        for (String endpoint : List.of("/api/brands", "/api/categories")) {
            for (String bad : List.of("", "-1", "abc", "101")) {
                mvc.perform(get(endpoint).param("size", bad))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                        .andExpect(jsonPath("$.trace").doesNotExist());
            }
            mvc.perform(get(endpoint).param("page", "1001").param("size", "100"))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(service);
    }

    @Test void rejectsDuplicateAndInapplicableParameters() throws Exception {
        mvc.perform(get("/api/brands").param("size", "20", "50"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(get("/api/categories").param("q", "milk"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Unknown metadata parameter"));
        mvc.perform(get("/api/brands").param("categoryId", "22"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test void metadataEndpointsDoNotAcceptWriteMethods() throws Exception {
        mvc.perform(post("/api/brands")).andExpect(status().isMethodNotAllowed());
        mvc.perform(delete("/api/categories")).andExpect(status().isMethodNotAllowed());
        verifyNoInteractions(service);
    }
}
