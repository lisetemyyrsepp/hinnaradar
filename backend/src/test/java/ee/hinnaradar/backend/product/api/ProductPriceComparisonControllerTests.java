package ee.hinnaradar.backend.product.api;

import ee.hinnaradar.backend.persistence.enums.AvailabilityStatus;
import ee.hinnaradar.backend.persistence.enums.PriceBasis;
import ee.hinnaradar.backend.persistence.enums.QuantityUnit;
import ee.hinnaradar.backend.product.price.ObservedRetailerPrice;
import ee.hinnaradar.backend.product.price.PriceComparisonLimitException;
import ee.hinnaradar.backend.product.price.PriceComparisonPolicy.Freshness;
import ee.hinnaradar.backend.product.price.PriceComparisonPolicy.Reason;
import ee.hinnaradar.backend.product.price.ProductPriceComparison;
import ee.hinnaradar.backend.product.price.ProductPriceComparisonService;
import ee.hinnaradar.backend.product.price.RetailerPriceOffer;
import ee.hinnaradar.backend.product.price.RetailerPriceOffer.RetailerSummary;
import ee.hinnaradar.backend.product.search.ProductSearchService;
import java.math.BigDecimal;
import java.time.Instant;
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

class ProductPriceComparisonControllerTests {
    private static final Instant NOW = Instant.parse("2026-12-22T12:00:00Z");
    private static final Instant RECENT = NOW.minusSeconds(30);
    private ProductPriceComparisonService service;
    private ProductSearchService discovery;
    private MockMvc mvc;

    @BeforeEach void setup() {
        service = mock(ProductPriceComparisonService.class);
        discovery = mock(ProductSearchService.class);
        mvc = MockMvcBuilders.standaloneSetup(
                        new ProductPriceComparisonController(service),
                        new ProductSearchController(discovery))
                .setControllerAdvice(new ProductApiExceptionHandler())
                .build();
    }

    private static BigDecimal money(String amount) {
        return new BigDecimal(amount);
    }

    private static ObservedRetailerPrice observed(boolean partial) {
        return new ObservedRetailerPrice(BigDecimal.ONE, QuantityUnit.L, 1, PriceBasis.PACKAGE,
                money("1.49"), money("1.99"), money("0.99"), "EUR",
                money("1.49"), QuantityUnit.L, partial ? null : money("0.10"),
                AvailabilityStatus.IN_STOCK, null, null, null, partial);
    }

    private static RetailerPriceOffer offer(Freshness freshness, boolean comparable, List<Reason> reasons,
                                            ObservedRetailerPrice price, Instant timestamp) {
        return new RetailerPriceOffer(21, new RetailerSummary(4, "fixture", "Fixture Retailer"),
                "https://example.invalid/product", RECENT, timestamp, timestamp,
                freshness, comparable, comparable ? money("1.49") : null, reasons, price);
    }

    private void response(List<RetailerPriceOffer> offers, long comparableCount, BigDecimal minimum) {
        when(service.compare(10)).thenReturn(Optional.of(new ProductPriceComparison(
                10, NOW, 86400, "EUR", offers.size(), comparableCount, minimum, offers)));
    }

    @Test void comparisonReturnsPublicEnvelopeAndDistinctPriceFields() throws Exception {
        response(List.of(offer(Freshness.FRESH, true, List.of(), observed(false), RECENT)), 1, money("1.49"));
        mvc.perform(get("/api/products/10/prices").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.productId").value(10))
                .andExpect(jsonPath("$.asOf").exists())
                .andExpect(jsonPath("$.maxAgeSeconds").value(86400))
                .andExpect(jsonPath("$.currency").value("EUR"))
                .andExpect(jsonPath("$.totalListings").value(1))
                .andExpect(jsonPath("$.comparableOfferCount").value(1))
                .andExpect(jsonPath("$.lowestComparableSellingPrice").value(1.49))
                .andExpect(jsonPath("$.offers.length()").value(1))
                .andExpect(jsonPath("$.offers[0].listingId").value(21))
                .andExpect(jsonPath("$.offers[0].retailer.id").value(4))
                .andExpect(jsonPath("$.offers[0].retailer.code").value("fixture"))
                .andExpect(jsonPath("$.offers[0].retailer.name").value("Fixture Retailer"))
                .andExpect(jsonPath("$.offers[0].productUrl").value("https://example.invalid/product"))
                .andExpect(jsonPath("$.offers[0].freshness").value("FRESH"))
                .andExpect(jsonPath("$.offers[0].comparable").value(true))
                .andExpect(jsonPath("$.offers[0].comparableSellingPrice").value(1.49))
                .andExpect(jsonPath("$.offers[0].reasons.length()").value(0))
                .andExpect(jsonPath("$.offers[0].observedPrice.quantity").value(1))
                .andExpect(jsonPath("$.offers[0].observedPrice.quantityUnit").value("L"))
                .andExpect(jsonPath("$.offers[0].observedPrice.packCount").value(1))
                .andExpect(jsonPath("$.offers[0].observedPrice.priceBasis").value("PACKAGE"))
                .andExpect(jsonPath("$.offers[0].observedPrice.sellingPrice").value(1.49))
                .andExpect(jsonPath("$.offers[0].observedPrice.regularPrice").value(1.99))
                .andExpect(jsonPath("$.offers[0].observedPrice.loyaltyPrice").value(0.99))
                .andExpect(jsonPath("$.offers[0].observedPrice.unitPrice").value(1.49))
                .andExpect(jsonPath("$.offers[0].observedPrice.unitPriceUnit").value("L"))
                .andExpect(jsonPath("$.offers[0].observedPrice.depositAmount").value(0.10))
                .andExpect(jsonPath("$.offers[0].observedPrice.availability").value("IN_STOCK"))
                .andExpect(jsonPath("$.offers[0].observedPrice.partialCoverage").value(false))
                .andExpect(jsonPath("$.offers[0].lastVerifiedAt").exists())
                .andExpect(jsonPath("$.offers[0].productIdAtObservation").doesNotExist())
                .andExpect(jsonPath("$.offers[0].verificationRunStatus").doesNotExist())
                .andExpect(jsonPath("$.offers[0].observationId").doesNotExist())
                .andExpect(jsonPath("$.offers[0].matchingConfidence").doesNotExist());
        verify(service).compare(10L);
        verifyNoMoreInteractions(service);
        verifyNoInteractions(discovery);
    }

    @Test void staleObservedPriceDoesNotBecomeComparableSellingPrice() throws Exception {
        response(List.of(offer(Freshness.STALE, false, List.of(Reason.STALE),
                observed(false), NOW.minusSeconds(86400))), 0, null);
        mvc.perform(get("/api/products/10/prices"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.comparableOfferCount").value(0))
                .andExpect(jsonPath("$.lowestComparableSellingPrice").doesNotExist())
                .andExpect(jsonPath("$.offers[0].comparable").value(false))
                .andExpect(jsonPath("$.offers[0].freshness").value("STALE"))
                .andExpect(jsonPath("$.offers[0].comparableSellingPrice").doesNotExist())
                .andExpect(jsonPath("$.offers[0].observedPrice.sellingPrice").value(1.49))
                .andExpect(jsonPath("$.offers[0].reasons[0]").value("STALE"));
    }

    @Test void unknownAndMismatchedObservationsHaveNoPriceDetails() throws Exception {
        for (Reason reason : List.of(Reason.NO_OBSERVATION, Reason.IDENTITY_UNCONFIRMED, Reason.IDENTITY_MISMATCH)) {
            response(List.of(offer(Freshness.UNKNOWN, false, List.of(reason), null, null)), 0, null);
            mvc.perform(get("/api/products/10/prices"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.offers[0].reasons[0]").value(reason.name()))
                    .andExpect(jsonPath("$.offers[0].observedPrice").doesNotExist())
                    .andExpect(jsonPath("$.offers[0].comparableSellingPrice").doesNotExist())
                    .andExpect(jsonPath("$.offers[0].observedAt").doesNotExist())
                    .andExpect(jsonPath("$.offers[0].lastVerifiedAt").doesNotExist());
        }
    }

    @Test void partialCoverageAndMissingDepositRemainExplicit() throws Exception {
        response(List.of(offer(Freshness.FRESH, true, List.of(), observed(true), RECENT)), 1, money("1.49"));
        mvc.perform(get("/api/products/10/prices"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.offers[0].comparable").value(true))
                .andExpect(jsonPath("$.offers[0].observedPrice.partialCoverage").value(true))
                .andExpect(jsonPath("$.offers[0].observedPrice.depositAmount").doesNotExist());
    }

    @Test void validProductWithoutListingsHasEmptyComparison() throws Exception {
        response(List.of(), 0, null);
        mvc.perform(get("/api/products/10/prices"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.offers").isArray())
                .andExpect(jsonPath("$.offers.length()").value(0))
                .andExpect(jsonPath("$.totalListings").value(0))
                .andExpect(jsonPath("$.comparableOfferCount").value(0))
                .andExpect(jsonPath("$.lowestComparableSellingPrice").doesNotExist());
    }

    @Test void missingOrInactiveProductReturnsSafe404() throws Exception {
        when(service.compare(10L)).thenReturn(Optional.empty());
        mvc.perform(get("/api/products/10/prices"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Product not found"))
                .andExpect(jsonPath("$.trace").doesNotExist());
    }

    @Test void malformedPathIdsAreRejectedBeforeServiceAccess() throws Exception {
        for (String id : List.of("0", "-1", "abc", "1.5", "9223372036854775808")) {
            mvc.perform(get("/api/products/{id}/prices", id))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        verifyNoInteractions(service, discovery);
    }

    @Test void queryParametersCannotChangeComparisonPolicyOrTruncateResults() throws Exception {
        for (String key : List.of("page", "size", "maxAge", "sort", "retailerId", "includeStale", "q")) {
            mvc.perform(get("/api/products/10/prices").param(key, "1"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                    .andExpect(jsonPath("$.message").value("Price comparison does not accept query parameters"));
        }
        verifyNoInteractions(service, discovery);
    }

    @Test void excessiveListingCountReturnsConflictWithoutPartialPrices() throws Exception {
        when(service.compare(10L)).thenThrow(new PriceComparisonLimitException());
        mvc.perform(get("/api/products/10/prices"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("COMPARISON_TOO_LARGE"))
                .andExpect(jsonPath("$.message").value("Product has too many matched listings for a complete price comparison"))
                .andExpect(jsonPath("$.offers").doesNotExist())
                .andExpect(jsonPath("$.lowestComparableSellingPrice").doesNotExist())
                .andExpect(jsonPath("$.trace").doesNotExist());
    }

    @Test void writeMethodsAreNotExposed() throws Exception {
        mvc.perform(post("/api/products/10/prices")).andExpect(status().isMethodNotAllowed());
        mvc.perform(delete("/api/products/10/prices")).andExpect(status().isMethodNotAllowed());
        verifyNoInteractions(service, discovery);
    }

    @Test void discoveryDetailsAndPriceComparisonUseDistinctRoutes() throws Exception {
        when(discovery.details(10L)).thenReturn(Optional.empty());
        response(List.of(), 0, null);
        mvc.perform(get("/api/products/10"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"));
        mvc.perform(get("/api/products/10/prices"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productId").value(10));
        verify(discovery).details(10L);
        verify(service).compare(10L);
        verifyNoMoreInteractions(service, discovery);
    }
}
