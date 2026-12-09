package ee.hinnaradar.backend.persistence.entity;

import ee.hinnaradar.backend.persistence.enums.*;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class PriceObservationEntityTests {

    private static final Instant START =
            Instant.parse("2026-01-01T10:00:00Z");

    private final Retailer retailer = Retailer.create(
            "Rimi", "RIMI", "https://www.rimi.ee");

    private final RetailerProduct listing = RetailerProduct.create(
            retailer, "12345", "Milk 1 L", START);

    private final CollectionRun run = CollectionRun.start(
            retailer,
            CollectionTriggerType.MANUAL,
            START,
            START.plusSeconds(300));

    private PriceObservation.Builder builder() {
        return PriceObservation.builder(
                listing, run, PriceBasis.PACKAGE, START);
    }

    @Test
    void observationInitializesRequiredFieldsAndDefaults() {
        PriceObservation observation = builder().build();

        assertSame(retailer, observation.getRetailer());
        assertSame(listing, observation.getRetailerProduct());
        assertSame(run, observation.getCollectionRun());
        assertSame(run, observation.getLastVerifiedCollectionRun());
        assertEquals(PriceBasis.PACKAGE, observation.getPriceBasis());
        assertEquals("EUR", observation.getCurrency());
        assertEquals(AvailabilityStatus.UNKNOWN,
                observation.getAvailabilityStatus());
        assertEquals(START, observation.getObservedAt());
        assertEquals(START, observation.getLastVerifiedAt());
        assertNull(observation.getSellingPrice());
        assertNull(observation.getProductAtObservation());
        assertNull(observation.getId());
    }

    @Test
    void observationRejectsMissingRequiredFields() {
        assertThrows(IllegalArgumentException.class,
                () -> PriceObservation.builder(
                        null, run, PriceBasis.PACKAGE, START));

        assertThrows(IllegalArgumentException.class,
                () -> PriceObservation.builder(
                        listing, null, PriceBasis.PACKAGE, START));

        assertThrows(IllegalArgumentException.class,
                () -> PriceObservation.builder(
                        listing, run, null, START));

        assertThrows(IllegalArgumentException.class,
                () -> PriceObservation.builder(
                        listing, run, PriceBasis.PACKAGE, null));
    }

    @Test
    void observationPreservesCompletePriceState() {
        PriceObservation observation = builder()
                .sellingPrice(new BigDecimal("1.4900"))
                .regularPrice(new BigDecimal("1.7900"))
                .loyaltyPrice(new BigDecimal("1.2900"))
                .unitPrice(new BigDecimal("1.4900"), QuantityUnit.L)
                .depositAmount(new BigDecimal("0.1000"))
                .availability(AvailabilityStatus.IN_STOCK)
                .build();

        assertEquals(new BigDecimal("1.4900"),
                observation.getSellingPrice());
        assertEquals(new BigDecimal("1.7900"),
                observation.getRegularPrice());
        assertEquals(new BigDecimal("1.2900"),
                observation.getLoyaltyPrice());
        assertEquals(new BigDecimal("1.4900"),
                observation.getUnitPrice());
        assertEquals(QuantityUnit.L, observation.getUnitPriceUnit());
        assertEquals(new BigDecimal("0.1000"),
                observation.getDepositAmount());
        assertEquals(AvailabilityStatus.IN_STOCK,
                observation.getAvailabilityStatus());
    }

    @Test
    void observationDistinguishesMissingAndZeroPrices() {
        PriceObservation missing = builder().build();

        PriceObservation zero = builder()
                .sellingPrice(BigDecimal.ZERO)
                .build();

        assertNull(missing.getSellingPrice());
        assertEquals(BigDecimal.ZERO, zero.getSellingPrice());
    }

    @Test
    void observationRejectsNegativeMonetaryValues() {
        BigDecimal negative = new BigDecimal("-0.01");

        assertThrows(IllegalArgumentException.class,
                () -> builder().sellingPrice(negative));

        assertThrows(IllegalArgumentException.class,
                () -> builder().regularPrice(negative));

        assertThrows(IllegalArgumentException.class,
                () -> builder().loyaltyPrice(negative));

        assertThrows(IllegalArgumentException.class,
                () -> builder().unitPrice(negative, QuantityUnit.KG));

        assertThrows(IllegalArgumentException.class,
                () -> builder().depositAmount(negative));
    }

    @Test
    void observationEnforcesMonetaryPrecision() {
        assertThrows(IllegalArgumentException.class,
                () -> builder().sellingPrice(
                        new BigDecimal("0.00001")));

        assertThrows(IllegalArgumentException.class,
                () -> builder().sellingPrice(
                        new BigDecimal("100000000")));

        PriceObservation observation = builder()
                .sellingPrice(new BigDecimal("99999999.9999"))
                .build();

        assertEquals(new BigDecimal("99999999.9999"),
                observation.getSellingPrice());
    }

    @Test
    void observationRequiresCompleteUnitPricePair() {
        assertThrows(IllegalArgumentException.class,
                () -> builder().unitPrice(BigDecimal.ONE, null));

        assertThrows(IllegalArgumentException.class,
                () -> builder().unitPrice(null, QuantityUnit.KG));
    }

    @Test
    void observationPreservesHistoricalProductContext() {
        Product product = Product.create("Milk", "milk");
        product.setQuantity(BigDecimal.ONE, QuantityUnit.L);

        listing.updateMatching(
                MatchingStatus.MATCHED,
                product, "GTIN", BigDecimal.ONE);

        PriceObservation observation = builder()
                .productContext(
                        product,
                        product.getQuantity(),
                        product.getQuantityUnit(),
                        product.getPackCount())
                .build();

        product.setQuantity(
                new BigDecimal("2"), QuantityUnit.L);

        listing.updateMatching(
                MatchingStatus.UNMATCHED, null, null, null);

        assertSame(product, observation.getProductAtObservation());
        assertEquals(BigDecimal.ONE,
                observation.getQuantityAtObservation());
        assertEquals(QuantityUnit.L,
                observation.getQuantityUnitAtObservation());
        assertEquals(Integer.valueOf(1),
                observation.getPackCountAtObservation());
        assertNull(listing.getProduct());
    }

    @Test
    void observationSupportsQuantityWithoutMatchedProduct() {
        PriceObservation observation = builder()
                .productContext(
                        null, BigDecimal.ONE, QuantityUnit.KG, null)
                .build();

        assertNull(observation.getProductAtObservation());
        assertEquals(BigDecimal.ONE,
                observation.getQuantityAtObservation());
        assertEquals(QuantityUnit.KG,
                observation.getQuantityUnitAtObservation());
        assertNull(observation.getPackCountAtObservation());
    }

    @Test
    void observationRejectsInvalidHistoricalContext() {
        assertThrows(IllegalArgumentException.class,
                () -> builder().productContext(
                        null, BigDecimal.ONE, null, null));

        assertThrows(IllegalArgumentException.class,
                () -> builder().productContext(
                        null, null, QuantityUnit.KG, null));

        assertThrows(IllegalArgumentException.class,
                () -> builder().productContext(
                        null, BigDecimal.ZERO, QuantityUnit.KG, null));

        assertThrows(IllegalArgumentException.class,
                () -> builder().productContext(
                        null, null, null, 0));
    }

    @Test
    void observationSupportsPromotionPeriods() {
        Instant end = START.plusSeconds(3600);

        PriceObservation observation = builder()
                .promotion("Special offer", START, end)
                .build();

        assertEquals("Special offer",
                observation.getPromotionDescription());
        assertEquals(START, observation.getPromotionStartAt());
        assertEquals(end, observation.getPromotionEndAt());
    }

    @Test
    void observationRejectsInvalidPromotionPeriods() {
        assertThrows(IllegalArgumentException.class,
                () -> builder().promotion(
                        "Offer", START, START));

        assertThrows(IllegalArgumentException.class,
                () -> builder().promotion(
                        "Offer", START, START.minusSeconds(1)));
    }

    @Test
    void observationRejectsCrossRetailerCollectionRun() {
        Retailer other = Retailer.create(
                "Selver", "SELVER", "https://www.selver.ee");

        CollectionRun otherRun = CollectionRun.start(
                other,
                CollectionTriggerType.MANUAL,
                START,
                START.plusSeconds(300));

        assertThrows(IllegalArgumentException.class,
                () -> PriceObservation.builder(
                        listing, otherRun, PriceBasis.PACKAGE, START)
                        .build());
    }

    @Test
    void observationRejectsExpiredCollectionLease() {
        assertThrows(IllegalStateException.class,
                () -> PriceObservation.builder(
                        listing,
                        run,
                        PriceBasis.PACKAGE,
                        START.plusSeconds(300))
                        .build());
    }

    @Test
    void verificationUpdatesOnlyVerificationMetadata() {
        PriceObservation observation = builder()
                .sellingPrice(new BigDecimal("1.49"))
                .build();

        run.complete(
                CollectionStatus.SUCCESS,
                START.plusSeconds(60), null);

        Instant verifiedAt = START.plusSeconds(600);

        CollectionRun nextRun = CollectionRun.start(
                retailer,
                CollectionTriggerType.SCHEDULED,
                verifiedAt,
                verifiedAt.plusSeconds(300));

        observation.verify(nextRun, verifiedAt);

        assertSame(run, observation.getCollectionRun());
        assertSame(nextRun,
                observation.getLastVerifiedCollectionRun());
        assertEquals(START, observation.getObservedAt());
        assertEquals(verifiedAt, observation.getLastVerifiedAt());
        assertEquals(new BigDecimal("1.49"),
                observation.getSellingPrice());
    }

    @Test
    void verificationRejectsBackwardsTimestamps() {
        PriceObservation observation = builder().build();

        observation.verify(run, START.plusSeconds(60));

        assertThrows(IllegalArgumentException.class,
                () -> observation.verify(run, START));

        assertEquals(START.plusSeconds(60),
                observation.getLastVerifiedAt());
    }

    @Test
    void verificationRejectsCrossRetailerRun() {
        PriceObservation observation = builder().build();

        Retailer other = Retailer.create(
                "Selver", "SELVER", "https://www.selver.ee");

        CollectionRun otherRun = CollectionRun.start(
                other,
                CollectionTriggerType.MANUAL,
                START,
                START.plusSeconds(300));

        assertThrows(IllegalArgumentException.class,
                () -> observation.verify(otherRun, START));

        assertSame(run, observation.getLastVerifiedCollectionRun());
    }

    @Test
    void verificationRejectsExpiredAndTerminalRuns() {
        PriceObservation observation = builder().build();

        assertThrows(IllegalStateException.class,
                () -> observation.verify(
                        run, START.plusSeconds(300)));

        run.complete(
                CollectionStatus.SUCCESS,
                START.plusSeconds(60), null);

        assertThrows(IllegalStateException.class,
                () -> observation.verify(
                        run, START.plusSeconds(60)));
    }

    @Test
    void historicalObservationExposesNoPublicSetters() {
        boolean hasPublicSetters = Arrays.stream(
                        PriceObservation.class.getMethods())
                .anyMatch(method ->
                        method.getName().startsWith("set"));

        assertFalse(hasPublicSetters);
    }

    @Test
    void builderReuseDoesNotModifyExistingObservation() {
        PriceObservation.Builder builder = builder()
                .sellingPrice(new BigDecimal("1.49"));

        PriceObservation first = builder.build();

        PriceObservation second = builder
                .sellingPrice(new BigDecimal("1.29"))
                .build();

        assertNotSame(first, second);

        assertEquals(new BigDecimal("1.49"),
                first.getSellingPrice());

        assertEquals(new BigDecimal("1.29"),
                second.getSellingPrice());
    }
}
