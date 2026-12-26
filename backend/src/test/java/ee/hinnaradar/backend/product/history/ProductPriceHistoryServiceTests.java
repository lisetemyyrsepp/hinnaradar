package ee.hinnaradar.backend.product.history;

import ee.hinnaradar.backend.collection.DatabaseClock;
import ee.hinnaradar.backend.persistence.entity.Product;
import ee.hinnaradar.backend.persistence.enums.AvailabilityStatus;
import ee.hinnaradar.backend.persistence.enums.CollectionStatus;
import ee.hinnaradar.backend.persistence.enums.PriceBasis;
import ee.hinnaradar.backend.persistence.enums.QuantityUnit;
import ee.hinnaradar.backend.persistence.repository.PriceObservationRepository;
import ee.hinnaradar.backend.persistence.repository.ProductRepository;
import ee.hinnaradar.backend.persistence.repository.projection.HistoricalPriceRow;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProductPriceHistoryServiceTests {

    private static final long PRODUCT = 42L;
    private static final long RETAILER = 7L;
    private static final Instant NOW = Instant.parse("2026-12-26T14:00:00.123456Z");
    private static final Instant FROM = NOW.minus(Duration.ofDays(30));
    private static final Instant MID = NOW.minus(Duration.ofDays(10));
    private static final PageRequest FIRST = PageRequest.of(0, 20);

    private final ProductRepository products = mock(ProductRepository.class);
    private final PriceObservationRepository observations = mock(PriceObservationRepository.class);
    private final DatabaseClock clock = mock(DatabaseClock.class);
    private final ProductPriceHistoryService service = new ProductPriceHistoryService(products, observations, clock);
    private Product product;

    @BeforeEach void setup() {
        product = Product.create("History fixture milk", "history fixture milk");
        product.setQuantity(new BigDecimal("3"), QuantityUnit.L);
        when(products.findByIdAndActiveTrue(PRODUCT)).thenReturn(Optional.of(product));
        when(clock.now()).thenReturn(NOW);
    }

    private static BigDecimal money(String amount) {
        return amount == null ? null : new BigDecimal(amount);
    }

    private static class Fixture {
        Long id = 101L;
        Long historical = PRODUCT;
        Long listing = 5L;
        Long retailer = RETAILER;
        String code = "rimi";
        String name = "Fixture retailer";
        BigDecimal quantity = BigDecimal.ONE;
        QuantityUnit quantityUnit = QuantityUnit.L;
        Integer pack = 1;
        PriceBasis basis = PriceBasis.PACKAGE;
        BigDecimal selling = money("1.4900");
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
        Instant observed = MID;
        Instant verified = MID;
        CollectionStatus originalRun = CollectionStatus.SUCCESS;
        CollectionStatus verificationRun = CollectionStatus.SUCCESS;
        Boolean partial = false;

        HistoricalPriceRow row() {
            return new HistoricalPriceRow(id, historical, listing, retailer, code, name,
                    quantity, quantityUnit, pack, basis, selling, regular, loyalty, currency,
                    unit, unitUnit, deposit, availability, promotion, promotionStart, promotionEnd,
                    observed, verified, originalRun, verificationRun, partial);
        }
    }

    private void rows(Fixture... fixtures) {
        var list = Arrays.stream(fixtures).map(Fixture::row).toList();
        when(observations.findHistoricalPriceRows(PRODUCT, 0L, FROM, NOW, FIRST))
                .thenReturn(new PageImpl<>(list, FIRST, list.size()));
    }

    private ProductPriceHistory result() {
        return service.history(PRODUCT, null, null, null, 0, 20).orElseThrow();
    }

    @Test void invalidProductIdDoesNotAccessAnyDependencies() {
        assertThrows(IllegalArgumentException.class, () -> service.history(0, null, null, null, 0, 20));
        assertThrows(IllegalArgumentException.class, () -> service.history(-1, null, null, null, 0, 20));
        verifyNoInteractions(products, observations, clock);
    }

    @Test void invalidRetailerPaginationAndRangeAreRejectedBeforeQueryingProductsOrHistory() {
        assertThrows(IllegalArgumentException.class, () -> service.history(PRODUCT, 0L, null, null, 0, 20));
        assertThrows(IllegalArgumentException.class, () -> service.history(PRODUCT, null, null, null, 0, 101));
        assertThrows(IllegalArgumentException.class, () -> service.history(PRODUCT, null, NOW, NOW, 0, 20));
        assertThrows(IllegalArgumentException.class,
                () -> service.history(PRODUCT, null, null, NOW.plusSeconds(1), 0, 20));
        verifyNoInteractions(products, observations);
    }

    @Test void missingOrInactiveProductDoesNotReadHistory() {
        when(products.findByIdAndActiveTrue(99L)).thenReturn(Optional.empty());
        assertTrue(service.history(99, null, null, null, 0, 20).isEmpty());
        verify(clock).now();
        verify(products).findByIdAndActiveTrue(99L);
        verifyNoInteractions(observations);
    }

    @Test void activeProductWithNoHistoryReturnsPresentEmptyPage() {
        rows();
        var result = result();
        assertEquals(PRODUCT, result.productId());
        assertNull(result.retailerId());
        assertEquals(FROM, result.fromInclusive());
        assertEquals(NOW, result.toExclusive());
        assertEquals(NOW, result.asOf());
        assertTrue(result.items().isEmpty());
        assertEquals(0, result.page());
        assertEquals(20, result.size());
        assertEquals(0L, result.totalElements());
        assertEquals(0, result.totalPages());
        assertFalse(result.hasNext());
        assertFalse(result.hasPrevious());
        verify(clock).now();
        verify(products).findByIdAndActiveTrue(PRODUCT);
        verify(observations).findHistoricalPriceRows(PRODUCT, 0L, FROM, NOW, FIRST);
        verifyNoMoreInteractions(clock, products, observations);
    }

    @Test void databaseTimeIsReadOnceAndResolvedToMicrosecondPrecision() {
        when(clock.now()).thenReturn(NOW.plusNanos(999));
        rows();
        var result = result();
        assertEquals(NOW, result.asOf());
        assertEquals(NOW, result.toExclusive());
        verify(clock).now();
    }

    @Test void explicitBoundsRetailerAndPaginationArePassedUnchangedToRepository() {
        var start = MID.minusSeconds(1);
        var end = MID.plusSeconds(1);
        var p = PageRequest.of(2, 1);
        var row = new Fixture().row();
        when(observations.findHistoricalPriceRows(PRODUCT, RETAILER, start, end, p))
                .thenReturn(new PageImpl<>(List.of(row), p, 5));
        var result = service.history(PRODUCT, RETAILER, start, end, 2, 1).orElseThrow();
        assertEquals(Long.valueOf(RETAILER), result.retailerId());
        assertEquals(start, result.fromInclusive());
        assertEquals(end, result.toExclusive());
        assertEquals(NOW, result.asOf());
        assertEquals(2, result.page());
        assertEquals(1, result.size());
        assertEquals(5L, result.totalElements());
        assertEquals(5, result.totalPages());
        assertTrue(result.hasNext());
        assertTrue(result.hasPrevious());
        assertEquals(1, result.items().size());
        verify(observations).findHistoricalPriceRows(PRODUCT, RETAILER, start, end, p);
        verify(clock).now();
    }

    @Test void explicitEndAnchorsDefaultStartInRepositoryQuery() {
        var end = NOW.minus(Duration.ofDays(3));
        var start = end.minus(Duration.ofDays(30));
        when(observations.findHistoricalPriceRows(PRODUCT, 0L, start, end, FIRST))
                .thenReturn(new PageImpl<>(List.of(), FIRST, 0));
        var result = service.history(PRODUCT, null, null, end, 0, 20).orElseThrow();
        assertEquals(start, result.fromInclusive());
        assertEquals(end, result.toExclusive());
    }

    @Test void explicitStartWithNoEndUsesDatabaseTime() {
        var start = NOW.minus(Duration.ofDays(90));
        when(observations.findHistoricalPriceRows(PRODUCT, 0L, start, NOW, FIRST))
                .thenReturn(new PageImpl<>(List.of(), FIRST, 0));
        var result = service.history(PRODUCT, null, start, null, 0, 20).orElseThrow();
        assertEquals(start, result.fromInclusive());
        assertEquals(NOW, result.toExclusive());
    }

    @Test void unknownRetailerProducesEmptyPageWithRequestedFilter() {
        when(observations.findHistoricalPriceRows(PRODUCT, 999L, FROM, NOW, FIRST))
                .thenReturn(new PageImpl<>(List.of(), FIRST, 0));
        var result = service.history(PRODUCT, 999L, null, null, 0, 20).orElseThrow();
        assertEquals(Long.valueOf(999L), result.retailerId());
        assertTrue(result.items().isEmpty());
        assertEquals(0L, result.totalElements());
    }

    @Test void outOfRangePagePreservesRepositoryCount() {
        var p = PageRequest.of(9, 20);
        when(observations.findHistoricalPriceRows(PRODUCT, 0L, FROM, NOW, p))
                .thenReturn(new PageImpl<>(List.of(), p, 12));
        var result = service.history(PRODUCT, null, null, null, 9, 20).orElseThrow();
        assertTrue(result.items().isEmpty());
        assertEquals(12L, result.totalElements());
        assertEquals(1, result.totalPages());
        assertFalse(result.hasNext());
        assertTrue(result.hasPrevious());
    }

    @Test void mapsAllStoredFieldsWithoutCurrentCanonicalPackageReplacement() {
        var f = new Fixture();
        f.quantity = money("0.5000");
        f.pack = 2;
        f.regular = money("1.9900");
        f.loyalty = money("1.2900");
        f.unit = money("2.9800");
        f.unitUnit = QuantityUnit.L;
        f.deposit = money("0.1000");
        f.promotion = "Fixture conditions";
        f.promotionStart = FROM;
        f.promotionEnd = NOW.plusSeconds(20);
        f.verified = MID.plusSeconds(100);
        f.originalRun = CollectionStatus.PARTIAL_SUCCESS;
        f.verificationRun = CollectionStatus.SUCCESS;
        f.partial = true;
        rows(f);
        var item = result().items().getFirst();
        assertEquals(101L, item.observationId());
        assertEquals(PRODUCT, item.productIdAtObservation());
        assertEquals(5L, item.listingId());
        assertEquals(RETAILER, item.retailer().id());
        assertEquals("rimi", item.retailer().code());
        assertEquals("Fixture retailer", item.retailer().name());
        assertEquals(f.quantity, item.quantityAtObservation());
        assertEquals(f.quantityUnit, item.quantityUnitAtObservation());
        assertEquals(Integer.valueOf(2), item.packCountAtObservation());
        assertEquals(f.basis, item.priceBasis());
        assertEquals(f.selling, item.sellingPrice());
        assertEquals(f.regular, item.regularPrice());
        assertEquals(f.loyalty, item.loyaltyPrice());
        assertEquals("EUR", item.currency());
        assertEquals(f.unit, item.unitPrice());
        assertEquals(f.unitUnit, item.unitPriceUnit());
        assertEquals(f.deposit, item.depositAmount());
        assertEquals(f.availability, item.availability());
        assertEquals(f.promotion, item.promotionDescription());
        assertEquals(f.promotionStart, item.promotionStartAt());
        assertEquals(f.promotionEnd, item.promotionEndAt());
        assertEquals(f.observed, item.observedAt());
        assertEquals(f.verified, item.lastVerifiedAt());
        assertEquals(f.originalRun, item.observationRunStatus());
        assertEquals(f.verificationRun, item.verificationRunStatus());
        assertEquals(Boolean.TRUE, item.partialCoverage());
    }

    @Test void unknownPackageAndPricesRemainNull() {
        var f = new Fixture();
        f.selling = null;
        f.quantity = null;
        f.quantityUnit = null;
        f.pack = null;
        f.basis = PriceBasis.UNKNOWN;
        f.availability = AvailabilityStatus.UNKNOWN;
        f.partial = true;
        rows(f);
        var item = result().items().getFirst();
        assertNull(item.quantityAtObservation());
        assertNull(item.quantityUnitAtObservation());
        assertNull(item.packCountAtObservation());
        assertNull(item.sellingPrice());
        assertNull(item.regularPrice());
        assertNull(item.loyaltyPrice());
        assertNull(item.unitPrice());
        assertNull(item.unitPriceUnit());
        assertNull(item.depositAmount());
        assertNull(item.promotionDescription());
        assertNull(item.promotionStartAt());
        assertNull(item.promotionEndAt());
        assertEquals(PriceBasis.UNKNOWN, item.priceBasis());
        assertEquals(AvailabilityStatus.UNKNOWN, item.availability());
        assertEquals(Boolean.TRUE, item.partialCoverage());
    }

    @Test void regularLoyaltyAndUnitAmountsNeverSubstituteForMissingSellingPrice() {
        var f = new Fixture();
        f.selling = null;
        f.regular = money("1.99");
        f.loyalty = money("1.29");
        f.unit = money("2.98");
        f.unitUnit = QuantityUnit.L;
        rows(f);
        var item = result().items().getFirst();
        assertNull(item.sellingPrice());
        assertEquals(f.regular, item.regularPrice());
        assertEquals(f.loyalty, item.loyaltyPrice());
        assertEquals(f.unit, item.unitPrice());
    }

    @Test void zeroPriceAndNonPackageBasisAreReturnedWithoutConversion() {
        var f = new Fixture();
        f.selling = money("0.0000");
        f.basis = PriceBasis.KG;
        rows(f);
        var item = result().items().getFirst();
        assertEquals(f.selling, item.sellingPrice());
        assertEquals(PriceBasis.KG, item.priceBasis());
    }

    @Test void unavailableLatestRowDoesNotEraseOlderRecordedPrice() {
        var older = new Fixture();
        older.id = 100L;
        older.observed = older.verified = MID.minusSeconds(200);
        var unavailable = new Fixture();
        unavailable.selling = null;
        unavailable.availability = AvailabilityStatus.UNAVAILABLE;
        rows(unavailable, older);
        var items = result().items();
        assertEquals(2, items.size());
        assertEquals(AvailabilityStatus.UNAVAILABLE, items.getFirst().availability());
        assertNull(items.getFirst().sellingPrice());
        assertEquals(older.selling, items.getLast().sellingPrice());
    }

    @Test void failedAndCancelledRunsAndTheirRawEvidenceAreNotHidden() {
        var failed = new Fixture();
        failed.originalRun = CollectionStatus.FAILED;
        failed.verificationRun = CollectionStatus.CANCELLED;
        rows(failed);
        var item = result().items().getFirst();
        assertEquals(CollectionStatus.FAILED, item.observationRunStatus());
        assertEquals(CollectionStatus.CANCELLED, item.verificationRunStatus());
        assertEquals(failed.selling, item.sellingPrice());
    }

    @Test void verificationAfterSelectedEndIsPreservedButDoesNotCreateAdditionalItem() {
        var f = new Fixture();
        var end = MID.plusSeconds(1);
        f.verified = end.plusSeconds(100);
        when(observations.findHistoricalPriceRows(PRODUCT, 0L, FROM, end, FIRST))
                .thenReturn(new PageImpl<>(List.of(f.row()), FIRST, 1));
        var result = service.history(PRODUCT, null, FROM, end, 0, 20).orElseThrow();
        assertEquals(1, result.items().size());
        assertEquals(1L, result.totalElements());
        assertEquals(MID, result.items().getFirst().observedAt());
        assertEquals(f.verified, result.items().getFirst().lastVerifiedAt());
    }

    @Test void preservesDatabaseOrderingAndSeparateListingsEvenForSameRetailer() {
        var a = new Fixture();
        a.id = 103L;
        var b = new Fixture();
        b.id = 102L;
        b.listing = 6L;
        var c = new Fixture();
        c.id = 101L;
        c.observed = c.verified = MID.minusSeconds(20);
        rows(a, b, c);
        assertEquals(List.of(103L, 102L, 101L),
                result().items().stream().map(HistoricalPriceObservation::observationId).toList());
        assertEquals(List.of(5L, 6L, 5L),
                result().items().stream().map(HistoricalPriceObservation::listingId).toList());
    }

    @Test void unexpectedHistoricalIdentityFailsClosed() {
        var f = new Fixture();
        f.historical = 99L;
        rows(f);
        assertThrows(IllegalStateException.class, this::result);
        f.historical = null;
        rows(f);
        assertThrows(IllegalStateException.class, this::result);
    }

    @Test void unexpectedRetailerFailsClosed() {
        var f = new Fixture();
        f.retailer = 99L;
        when(observations.findHistoricalPriceRows(PRODUCT, RETAILER, FROM, NOW, FIRST))
                .thenReturn(new PageImpl<>(List.of(f.row()), FIRST, 1));
        assertThrows(IllegalStateException.class,
                () -> service.history(PRODUCT, RETAILER, null, null, 0, 20));
    }

    @Test void acceptsObservationAtInclusiveStart() {
        var f = new Fixture();
        f.observed = f.verified = FROM;
        rows(f);
        assertEquals(FROM, result().items().getFirst().observedAt());
    }

    @Test void rejectsUnexpectedObservationOutsideRangeOrWithMissingDate() {
        var f = new Fixture();
        f.observed = NOW;
        rows(f);
        assertThrows(IllegalStateException.class, this::result);
        f.observed = FROM.minusNanos(1000);
        rows(f);
        assertThrows(IllegalStateException.class, this::result);
        f.observed = null;
        rows(f);
        assertThrows(IllegalStateException.class, this::result);
    }

    @Test void returnedItemsAreImmutableAndPageConstructorMakesDefensiveCopy() {
        rows(new Fixture());
        var result = result();
        assertThrows(UnsupportedOperationException.class, () -> result.items().clear());
        var mutable = new ArrayList<>(result.items());
        var copy = new ProductPriceHistory(PRODUCT, null, FROM, NOW, NOW, mutable,
                0, 20, 1, 1, false, false);
        mutable.clear();
        assertEquals(1, copy.items().size());
        assertThrows(UnsupportedOperationException.class, () -> copy.items().clear());
    }
}
