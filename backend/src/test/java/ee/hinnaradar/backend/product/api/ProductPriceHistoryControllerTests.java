package ee.hinnaradar.backend.product.api;

import ee.hinnaradar.backend.persistence.enums.AvailabilityStatus;
import ee.hinnaradar.backend.persistence.enums.CollectionStatus;
import ee.hinnaradar.backend.persistence.enums.PriceBasis;
import ee.hinnaradar.backend.persistence.enums.QuantityUnit;
import ee.hinnaradar.backend.product.history.HistoricalPriceObservation;
import ee.hinnaradar.backend.product.history.HistoricalPriceObservation.RetailerSummary;
import ee.hinnaradar.backend.product.history.PriceHistoryValidationException;
import ee.hinnaradar.backend.product.history.ProductPriceHistory;
import ee.hinnaradar.backend.product.history.ProductPriceHistoryService;
import ee.hinnaradar.backend.product.price.ProductPriceComparison;
import ee.hinnaradar.backend.product.price.ProductPriceComparisonService;
import ee.hinnaradar.backend.product.search.ProductSearchService;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.util.LinkedMultiValueMap;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ProductPriceHistoryControllerTests {
    private static final long PRODUCT = 42L;
    private static final Instant NOW = Instant.parse("2026-12-26T14:00:00Z");
    private static final Instant FROM = NOW.minus(Duration.ofDays(30));
    private static final Instant MID = NOW.minus(Duration.ofDays(10));

    private ProductPriceHistoryService service;
    private ProductSearchService discovery;
    private ProductPriceComparisonService comparison;
    private MockMvc mvc;

    @BeforeEach void setup() {
        service = mock(ProductPriceHistoryService.class);
        discovery = mock(ProductSearchService.class);
        comparison = mock(ProductPriceComparisonService.class);
        mvc = MockMvcBuilders.standaloneSetup(
                        new ProductPriceHistoryController(service),
                        new ProductSearchController(discovery),
                        new ProductPriceComparisonController(comparison))
                .setControllerAdvice(new ProductApiExceptionHandler())
                .build();
    }

    private static BigDecimal money(String amount) {
        return new BigDecimal(amount);
    }

    private static HistoricalPriceObservation full() {
        return new HistoricalPriceObservation(101L, PRODUCT, 5L,
                new RetailerSummary(7L, "fixture", "Fixture Retailer"),
                money("0.5"), QuantityUnit.L, 2, PriceBasis.PACKAGE,
                money("1.49"), money("1.99"), money("1.29"), "EUR",
                money("2.98"), QuantityUnit.L, money("0.10"), AvailabilityStatus.IN_STOCK,
                "Fixture conditions", FROM, NOW.plusSeconds(1),
                MID, MID.plusSeconds(1), CollectionStatus.SUCCESS, CollectionStatus.PARTIAL_SUCCESS, true);
    }

    private static HistoricalPriceObservation unavailable() {
        return new HistoricalPriceObservation(102L, PRODUCT, 5L,
                new RetailerSummary(7L, "fixture", "Fixture Retailer"),
                null, null, null, PriceBasis.UNKNOWN,
                null, null, null, "EUR", null, null, null, AvailabilityStatus.UNAVAILABLE,
                null, null, null, MID, MID, CollectionStatus.FAILED, CollectionStatus.FAILED, true);
    }

    private void defaultResponse(List<HistoricalPriceObservation> items) {
        when(service.history(PRODUCT, null, null, null, 0, 20)).thenReturn(Optional.of(
                new ProductPriceHistory(PRODUCT, null, FROM, NOW, NOW, items,
                        0, 20, items.size(), items.isEmpty() ? 0 : 1, false, false)));
    }

    @Test void historyReturnsPublicEnvelopeAndRecordedFields() throws Exception {
        defaultResponse(List.of(full()));
        mvc.perform(get("/api/products/42/history").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.productId").value(42))
                .andExpect(jsonPath("$.retailerId").doesNotExist())
                .andExpect(jsonPath("$.fromInclusive").exists())
                .andExpect(jsonPath("$.toExclusive").exists())
                .andExpect(jsonPath("$.asOf").exists())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.hasNext").value(false))
                .andExpect(jsonPath("$.hasPrevious").value(false))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].observationId").value(101))
                .andExpect(jsonPath("$.items[0].productIdAtObservation").value(42))
                .andExpect(jsonPath("$.items[0].listingId").value(5))
                .andExpect(jsonPath("$.items[0].retailer.id").value(7))
                .andExpect(jsonPath("$.items[0].retailer.code").value("fixture"))
                .andExpect(jsonPath("$.items[0].retailer.name").value("Fixture Retailer"))
                .andExpect(jsonPath("$.items[0].quantityAtObservation").value(0.5))
                .andExpect(jsonPath("$.items[0].quantityUnitAtObservation").value("L"))
                .andExpect(jsonPath("$.items[0].packCountAtObservation").value(2))
                .andExpect(jsonPath("$.items[0].priceBasis").value("PACKAGE"))
                .andExpect(jsonPath("$.items[0].sellingPrice").value(1.49))
                .andExpect(jsonPath("$.items[0].regularPrice").value(1.99))
                .andExpect(jsonPath("$.items[0].loyaltyPrice").value(1.29))
                .andExpect(jsonPath("$.items[0].currency").value("EUR"))
                .andExpect(jsonPath("$.items[0].unitPrice").value(2.98))
                .andExpect(jsonPath("$.items[0].unitPriceUnit").value("L"))
                .andExpect(jsonPath("$.items[0].depositAmount").value(0.10))
                .andExpect(jsonPath("$.items[0].availability").value("IN_STOCK"))
                .andExpect(jsonPath("$.items[0].promotionDescription").value("Fixture conditions"))
                .andExpect(jsonPath("$.items[0].promotionStartAt").exists())
                .andExpect(jsonPath("$.items[0].promotionEndAt").exists())
                .andExpect(jsonPath("$.items[0].observedAt").exists())
                .andExpect(jsonPath("$.items[0].lastVerifiedAt").exists())
                .andExpect(jsonPath("$.items[0].observationRunStatus").value("SUCCESS"))
                .andExpect(jsonPath("$.items[0].verificationRunStatus").value("PARTIAL_SUCCESS"))
                .andExpect(jsonPath("$.items[0].partialCoverage").value(true))
                .andExpect(jsonPath("$.items[0].comparableSellingPrice").doesNotExist())
                .andExpect(jsonPath("$.items[0].productUrl").doesNotExist());
        verify(service).history(PRODUCT, null, null, null, 0, 20);
        verifyNoMoreInteractions(service);
        verifyNoInteractions(discovery, comparison);
    }

    @Test void missingValuesAndFailedRunRemainRawHistoryRatherThanLivePrice() throws Exception {
        defaultResponse(List.of(unavailable()));
        mvc.perform(get("/api/products/42/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].availability").value("UNAVAILABLE"))
                .andExpect(jsonPath("$.items[0].priceBasis").value("UNKNOWN"))
                .andExpect(jsonPath("$.items[0].sellingPrice").doesNotExist())
                .andExpect(jsonPath("$.items[0].regularPrice").doesNotExist())
                .andExpect(jsonPath("$.items[0].loyaltyPrice").doesNotExist())
                .andExpect(jsonPath("$.items[0].unitPrice").doesNotExist())
                .andExpect(jsonPath("$.items[0].quantityAtObservation").doesNotExist())
                .andExpect(jsonPath("$.items[0].packCountAtObservation").doesNotExist())
                .andExpect(jsonPath("$.items[0].observationRunStatus").value("FAILED"))
                .andExpect(jsonPath("$.items[0].verificationRunStatus").value("FAILED"))
                .andExpect(jsonPath("$.items[0].partialCoverage").value(true));
    }

    @Test void validProductWithoutObservationsReturnsEmptyArray() throws Exception {
        defaultResponse(List.of());
        mvc.perform(get("/api/products/42/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0))
                .andExpect(jsonPath("$.hasNext").value(false));
    }

    @Test void explicitOffsetTimestampsFilterAndPageReachService() throws Exception {
        var from = Instant.parse("2026-12-01T00:00:00Z");
        var to = Instant.parse("2026-12-21T00:00:00Z");
        var items = List.of(full());
        when(service.history(PRODUCT, 7L, from, to, 1, 1)).thenReturn(Optional.of(
                new ProductPriceHistory(PRODUCT, 7L, from, to, NOW, items,
                        1, 1, 3, 3, true, true)));
        mvc.perform(get("/api/products/42/history").param("retailerId", "7")
                        .param("from", "2026-12-01T02:00:00+02:00")
                        .param("to", "2026-12-21T00:00:00Z").param("page", "1").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.retailerId").value(7))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.hasNext").value(true))
                .andExpect(jsonPath("$.hasPrevious").value(true));
        verify(service).history(PRODUCT, 7L, from, to, 1, 1);
    }

    @Test void missingOrInactiveProductReturnsSafe404() throws Exception {
        when(service.history(PRODUCT, null, null, null, 0, 20)).thenReturn(Optional.empty());
        mvc.perform(get("/api/products/42/history"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Product not found"))
                .andExpect(jsonPath("$.trace").doesNotExist());
    }

    @Test void invalidPathIdsRejectedBeforeService() throws Exception {
        for (String id : List.of("0", "-1", "abc", "1.5", "9223372036854775808")) {
            mvc.perform(get("/api/products/{id}/history", id))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        verifyNoInteractions(service, discovery, comparison);
    }

    @Test void unknownAndRepeatedQueriesAreRejectedBeforeService() throws Exception {
        mvc.perform(get("/api/products/42/history").param("sort", "price"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(get("/api/products/42/history").param("size", "20", "20"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        verifyNoInteractions(service, discovery, comparison);
    }

    @Test void invalidNumbersAndDateSyntaxAreRejectedBeforeService() throws Exception {
        for (String[] param : List.of(new String[]{"retailerId", "0"},
                new String[]{"page", "-1"}, new String[]{"size", "101"},
                new String[]{"from", "2026-12-01"}, new String[]{"to", "2026-12-01T00:00:00.1234567Z"})) {
            mvc.perform(get("/api/products/42/history").param(param[0], param[1]))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        verifyNoInteractions(service, discovery, comparison);
    }

    @Test void excessivePaginationOffsetIsRejectedBeforeService() throws Exception {
        mvc.perform(get("/api/products/42/history").param("page", "1001").param("size", "100"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("Pagination offset must not exceed 100000"));
        verifyNoInteractions(service, discovery, comparison);
    }

    @Test void deliberateSemanticValidationFailureIsMappedToSafe400() throws Exception {
        var future = NOW.plusSeconds(1);
        when(service.history(PRODUCT, null, null, future, 0, 20))
                .thenThrow(new PriceHistoryValidationException("to must not be in the future"));
        mvc.perform(get("/api/products/42/history").param("to", future.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("to must not be in the future"))
                .andExpect(jsonPath("$.trace").doesNotExist());
    }

    @Test void unexpectedServerIllegalArgumentIsNotMislabeledAsClientError() {
        when(service.history(PRODUCT, null, null, null, 0, 20))
                .thenThrow(new IllegalArgumentException("unexpected database argument"));
        var controller = new ProductPriceHistoryController(service);
        assertThrows(IllegalArgumentException.class,
                () -> controller.history("42", new LinkedMultiValueMap<>()));
    }

    @Test void unexpectedServerInvariantFailureIsNotMislabeledAsClientError() {
        when(service.history(PRODUCT, null, null, null, 0, 20))
                .thenThrow(new IllegalStateException("unexpected history row"));
        var controller = new ProductPriceHistoryController(service);
        assertThrows(IllegalStateException.class,
                () -> controller.history("42", new LinkedMultiValueMap<>()));
    }

    @Test void writeMethodsAreNotExposed() throws Exception {
        mvc.perform(post("/api/products/42/history")).andExpect(status().isMethodNotAllowed());
        mvc.perform(delete("/api/products/42/history")).andExpect(status().isMethodNotAllowed());
        verifyNoInteractions(service, discovery, comparison);
    }

    @Test void historyDetailsAndComparisonUseDistinctRoutes() throws Exception {
        defaultResponse(List.of());
        when(discovery.details(PRODUCT)).thenReturn(Optional.empty());
        when(comparison.compare(PRODUCT)).thenReturn(Optional.of(new ProductPriceComparison(
                PRODUCT, NOW, 86400, "EUR", 0, 0, null, List.of())));
        mvc.perform(get("/api/products/42")).andExpect(status().isNotFound());
        mvc.perform(get("/api/products/42/prices")).andExpect(status().isOk())
                .andExpect(jsonPath("$.offers.length()").value(0));
        mvc.perform(get("/api/products/42/history")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));
        verify(discovery).details(PRODUCT);
        verify(comparison).compare(PRODUCT);
        verify(service).history(PRODUCT, null, null, null, 0, 20);
        verifyNoMoreInteractions(service, discovery, comparison);
    }
}
