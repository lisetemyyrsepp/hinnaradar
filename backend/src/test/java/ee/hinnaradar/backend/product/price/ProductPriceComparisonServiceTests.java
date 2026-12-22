package ee.hinnaradar.backend.product.price;

import ee.hinnaradar.backend.collection.DatabaseClock;
import ee.hinnaradar.backend.persistence.entity.Product;
import ee.hinnaradar.backend.persistence.enums.AvailabilityStatus;
import ee.hinnaradar.backend.persistence.enums.CollectionStatus;
import ee.hinnaradar.backend.persistence.enums.PriceBasis;
import ee.hinnaradar.backend.persistence.enums.QuantityUnit;
import ee.hinnaradar.backend.persistence.repository.ProductRepository;
import ee.hinnaradar.backend.persistence.repository.RetailerProductRepository;
import ee.hinnaradar.backend.persistence.repository.projection.LatestPriceComparisonRow;
import ee.hinnaradar.backend.product.price.PriceComparisonPolicy.Freshness;
import ee.hinnaradar.backend.product.price.PriceComparisonPolicy.Reason;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProductPriceComparisonServiceTests {
    private static final Instant NOW = Instant.parse("2026-12-22T12:00:00Z");
    private static final Instant RECENT = NOW.minusSeconds(60);
    private static final PageRequest PAGE = PageRequest.of(0, ProductPriceComparisonService.MAX_LISTINGS);
    private final ProductRepository products = mock(ProductRepository.class);
    private final RetailerProductRepository listings = mock(RetailerProductRepository.class);
    private final DatabaseClock clock = mock(DatabaseClock.class);
    private final ProductPriceComparisonService service = new ProductPriceComparisonService(products, listings, clock, 1440);
    private Product product;

    @BeforeEach void setup() {
        product = Product.create("Fixture milk", "fixture milk");
        product.setQuantity(BigDecimal.ONE, QuantityUnit.L);
        when(products.findByIdAndActiveTrue(10L)).thenReturn(Optional.of(product));
        when(clock.now()).thenReturn(NOW);
    }

    private static BigDecimal money(String amount) {
        return amount == null ? null : new BigDecimal(amount);
    }

    private static class Fixture {
        long listing = 1;
        long retailer = 11;
        String code = "rimi";
        String name = "Fixture retailer";
        String url = "https://example.invalid/product";
        Instant seen = RECENT;
        Long observation = 101L;
        Long historical = 10L;
        BigDecimal quantity = BigDecimal.ONE;
        QuantityUnit quantityUnit = QuantityUnit.L;
        Integer pack = 1;
        PriceBasis basis = PriceBasis.PACKAGE;
        BigDecimal selling = money("1.49");
        BigDecimal regular;
        BigDecimal loyalty;
        String currency = "EUR";
        BigDecimal unit;
        QuantityUnit unitUnit;
        BigDecimal deposit;
        AvailabilityStatus availability = AvailabilityStatus.IN_STOCK;
        String promotion;
        Instant promotionStart;
        Instant promotionEnd;
        Instant observed = RECENT;
        Instant verified = RECENT;
        CollectionStatus run = CollectionStatus.SUCCESS;
        Boolean partial = false;

        LatestPriceComparisonRow row() {
            return new LatestPriceComparisonRow(listing, retailer, code, name, url, seen,
                    observation, historical, quantity, quantityUnit, pack, basis, selling,
                    regular, loyalty, currency, unit, unitUnit, deposit, availability, promotion,
                    promotionStart, promotionEnd, observed, verified, run, partial);
        }
    }

    private Fixture fixture(long listing, String code, String amount) {
        var f = new Fixture();
        f.listing = listing;
        f.code = code;
        f.selling = money(amount);
        return f;
    }

    private void rows(Fixture... fixtures) {
        var rows = java.util.Arrays.stream(fixtures).map(Fixture::row).toList();
        when(listings.findLatestComparisonRows(10L, PAGE))
                .thenReturn(new PageImpl<>(rows, PAGE, rows.size()));
    }

    private ProductPriceComparison result() {
        return service.compare(10L).orElseThrow();
    }

    @Test void missingOrInactiveProductDoesNotReadPriceRowsOrClock() {
        when(products.findByIdAndActiveTrue(99L)).thenReturn(Optional.empty());
        assertTrue(service.compare(99).isEmpty());
        verifyNoInteractions(listings, clock);
    }

    @Test void invalidIdIsRejectedBeforeDatabaseAccess() {
        assertThrows(IllegalArgumentException.class, () -> service.compare(0));
        assertThrows(IllegalArgumentException.class, () -> service.compare(-1));
        verifyNoInteractions(products, listings, clock);
    }

    @Test void existingProductWithoutListingsReturnsCompleteEmptyComparison() {
        rows();
        var result = result();
        assertEquals(10L, result.productId());
        assertEquals(NOW, result.asOf());
        assertEquals(86_400L, result.maxAgeSeconds());
        assertEquals("EUR", result.currency());
        assertEquals(0L, result.totalListings());
        assertEquals(0L, result.comparableOfferCount());
        assertNull(result.lowestComparableSellingPrice());
        assertTrue(result.offers().isEmpty());
        verify(products).findByIdAndActiveTrue(10L);
        verify(clock).now();
        verify(listings).findLatestComparisonRows(10L, PAGE);
        verifyNoMoreInteractions(products, clock, listings);
    }

    @Test void comparableOffersSortByExactSellingPriceAheadOfExcludedRows() {
        var a = fixture(1, "rimi", "1.2001");
        var b = fixture(2, "maxima", "1.2000");
        var excluded = fixture(3, "coop", "0.01");
        excluded.availability = AvailabilityStatus.UNAVAILABLE;
        rows(excluded, a, b);
        var result = result();
        assertEquals(3L, result.totalListings());
        assertEquals(2L, result.comparableOfferCount());
        assertEquals(money("1.2000"), result.lowestComparableSellingPrice());
        assertEquals(List.of(2L, 1L, 3L), result.offers().stream().map(RetailerPriceOffer::listingId).toList());
        assertNull(result.offers().getLast().comparableSellingPrice());
        assertEquals(money("0.01"), result.offers().getLast().observedPrice().sellingPrice());
        verify(clock).now();
    }

    @Test void equalPricesUseRetailerCodeThenListingIdWithoutDeduplicatingRetailers() {
        var a = fixture(3, "rimi", "1.49");
        var b = fixture(2, "maxima", "1.4900");
        var c = fixture(1, "maxima", "1.49");
        rows(a, b, c);
        assertEquals(List.of(1L, 2L, 3L),
                result().offers().stream().map(RetailerPriceOffer::listingId).toList());
    }

    @Test void listingsWithoutObservationsDoNotInventMoneyOrAvailability() {
        var f = new Fixture();
        f.observation = null;
        rows(f);
        var offer = result().offers().getFirst();
        assertFalse(offer.comparable());
        assertEquals(Freshness.UNKNOWN, offer.freshness());
        assertEquals(List.of(Reason.NO_OBSERVATION), offer.reasons());
        assertNull(offer.observedPrice());
        assertNull(offer.observedAt());
        assertNull(offer.lastVerifiedAt());
        assertNull(offer.comparableSellingPrice());
    }

    @Test void mismatchedAndUnconfirmedHistoricalIdentitySuppressAllPriceDetails() {
        var a = fixture(1, "a", "1.00");
        a.historical = 99L;
        a.availability = AvailabilityStatus.UNAVAILABLE;
        var b = fixture(2, "b", "0.50");
        b.historical = null;
        rows(a, b);
        var offers = result().offers();
        assertEquals(List.of(Reason.IDENTITY_MISMATCH), offers.getFirst().reasons());
        assertEquals(List.of(Reason.IDENTITY_UNCONFIRMED), offers.getLast().reasons());
        for (var o : offers) {
            assertFalse(o.comparable());
            assertEquals(Freshness.UNKNOWN, o.freshness());
            assertNull(o.observedPrice());
            assertNull(o.observedAt());
            assertNull(o.lastVerifiedAt());
            assertNull(o.comparableSellingPrice());
        }
    }

    @Test void stalePriceIsObservedContextNotAComparisonPrice() {
        var f = new Fixture();
        f.observed = f.verified = f.seen = NOW.minusSeconds(86_400);
        rows(f);
        var offer = result().offers().getFirst();
        assertEquals(Freshness.STALE, offer.freshness());
        assertEquals(List.of(Reason.STALE), offer.reasons());
        assertNull(offer.comparableSellingPrice());
        assertEquals(money("1.49"), offer.observedPrice().sellingPrice());
        assertEquals(f.verified, offer.lastVerifiedAt());
    }

    @Test void neverSubstitutesRegularLoyaltyOrUnitPriceForMissingSellingPrice() {
        var f = new Fixture();
        f.selling = null;
        f.regular = money("1.90");
        f.loyalty = money("0.50");
        f.unit = money("0.20");
        f.unitUnit = QuantityUnit.L;
        rows(f);
        var result = result();
        assertEquals(0L, result.comparableOfferCount());
        assertNull(result.lowestComparableSellingPrice());
        var offer = result.offers().getFirst();
        assertEquals(List.of(Reason.MISSING_SELLING_PRICE), offer.reasons());
        assertNull(offer.comparableSellingPrice());
        assertNull(offer.observedPrice().sellingPrice());
        assertEquals(f.regular, offer.observedPrice().regularPrice());
        assertEquals(f.loyalty, offer.observedPrice().loyaltyPrice());
        assertEquals(f.unit, offer.observedPrice().unitPrice());
    }

    @Test void partialCoverageRetainsNullsAndDoesNotInventDepositOrDiscount() {
        var f = new Fixture();
        f.partial = true;
        rows(f);
        var offer = result().offers().getFirst();
        assertTrue(offer.comparable());
        assertEquals(Boolean.TRUE, offer.observedPrice().partialCoverage());
        assertNull(offer.observedPrice().depositAmount());
        assertNull(offer.observedPrice().regularPrice());
        assertNull(offer.observedPrice().loyaltyPrice());
        assertNull(offer.observedPrice().unitPrice());
    }

    @Test void comparableSellingPriceExcludesLoyaltyPriceAndDeposit() {
        var f = new Fixture();
        f.loyalty = money("0.99");
        f.regular = money("1.99");
        f.deposit = money("0.10");
        rows(f);
        var offer = result().offers().getFirst();
        assertEquals(f.selling, offer.comparableSellingPrice());
        assertEquals(f.loyalty, offer.observedPrice().loyaltyPrice());
        assertEquals(f.deposit, offer.observedPrice().depositAmount());
    }

    @Test void promotionsStayObservedAndUnrankedWhenConditionsAreUnconfirmed() {
        var f = new Fixture();
        f.promotion = "Fixture card promotion";
        f.promotionStart = NOW.minusSeconds(300);
        f.promotionEnd = NOW.plusSeconds(300);
        rows(f);
        var offer = result().offers().getFirst();
        assertEquals(List.of(Reason.PROMOTION_TERMS_UNCONFIRMED), offer.reasons());
        assertNull(offer.comparableSellingPrice());
        assertEquals(f.promotion, offer.observedPrice().promotionDescription());
        assertEquals(f.promotionStart, offer.observedPrice().promotionStartAt());
        assertEquals(f.promotionEnd, offer.observedPrice().promotionEndAt());
    }

    @Test void incompatiblePackageAndBasisRemainUnrankedWithoutUnitConversion() {
        var f = new Fixture();
        f.quantity = money("2");
        f.pack = 2;
        f.basis = PriceBasis.L;
        rows(f);
        var offer = result().offers().getFirst();
        assertEquals(List.of(Reason.PACKAGE_CONTEXT_MISMATCH, Reason.UNSUPPORTED_PRICE_BASIS), offer.reasons());
        assertNull(offer.comparableSellingPrice());
        assertEquals(f.quantity, offer.observedPrice().quantity());
        assertEquals(f.pack, offer.observedPrice().packCount());
    }

    @Test void variableWeightCanonicalProductIsNotRanked() {
        product.setVariableWeight(true);
        rows(new Fixture());
        assertEquals(List.of(Reason.VARIABLE_WEIGHT), result().offers().getFirst().reasons());
    }

    @Test void laterUnverifiedListingAndNonSuccessRunCannotBeRanked() {
        var f = new Fixture();
        f.seen = RECENT.plusSeconds(1);
        f.run = CollectionStatus.FAILED;
        rows(f);
        var offer = result().offers().getFirst();
        assertEquals(List.of(Reason.LATER_SEEN_WITHOUT_PRICE_VERIFICATION,
                Reason.VERIFICATION_RUN_NOT_SUCCESSFUL), offer.reasons());
        assertEquals(f.seen, offer.listingLastSeenAt());
        assertFalse(offer.comparable());
    }

    @Test void freshnessLimitIsConfigurableAndValidated() {
        var custom = new ProductPriceComparisonService(products, listings, clock, 1);
        rows(new Fixture());
        var result = custom.compare(10L).orElseThrow();
        assertEquals(60L, result.maxAgeSeconds());
        assertEquals(Freshness.STALE, result.offers().getFirst().freshness());
        assertThrows(IllegalArgumentException.class, () -> new ProductPriceComparisonService(products, listings, clock, 0));
        assertThrows(IllegalArgumentException.class, () -> new ProductPriceComparisonService(products, listings, clock, 43_201));
    }

    @Test void tooManyListingsAreRejectedRatherThanReportingPartialMinimum() {
        @SuppressWarnings("unchecked")
        Page<LatestPriceComparisonRow> page = mock(Page.class);
        when(page.getTotalElements()).thenReturn(501L);
        when(listings.findLatestComparisonRows(10L, PAGE)).thenReturn(page);
        assertThrows(PriceComparisonLimitException.class, () -> service.compare(10L));
        verify(page).getTotalElements();
        verifyNoMoreInteractions(page);
    }

    @Test void allExcludedOffersHaveNoMinimumAndDeterministicOrder() {
        var a = fixture(3, "z", "0");
        var b = fixture(2, "a", "0.01");
        var c = fixture(1, "a", "0.02");
        a.availability = b.availability = c.availability = AvailabilityStatus.UNKNOWN;
        rows(a, b, c);
        var result = result();
        assertEquals(0L, result.comparableOfferCount());
        assertNull(result.lowestComparableSellingPrice());
        assertEquals(List.of(1L, 2L, 3L), result.offers().stream().map(RetailerPriceOffer::listingId).toList());
    }

    @Test void invalidProductLinksAreOmittedWithoutFetchingThem() {
        for (String url : List.of("javascript:alert(1)", "http://example.invalid/product",
                "//example.invalid/product", "https://user:pass@example.invalid/product",
                "https://example.invalid:444/product", "not a URL")) {
            var f = new Fixture();
            f.url = url;
            rows(f);
            assertNull(result().offers().getFirst().productUrl());
        }
        var valid = new Fixture();
        rows(valid);
        assertEquals(valid.url, result().offers().getFirst().productUrl());
    }

    @Test void offerCollectionsAreImmutable() {
        rows(new Fixture());
        var result = result();
        assertThrows(UnsupportedOperationException.class, () -> result.offers().clear());
        assertThrows(UnsupportedOperationException.class, () -> result.offers().getFirst().reasons().clear());
        var list = new ArrayList<>(result.offers());
        var copy = new ProductPriceComparison(10, NOW, 86400, "EUR", 1, 1, money("1.49"), list);
        list.clear();
        assertEquals(1, copy.offers().size());
    }
}
