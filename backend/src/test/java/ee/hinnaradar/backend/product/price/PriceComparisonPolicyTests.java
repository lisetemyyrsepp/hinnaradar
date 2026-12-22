package ee.hinnaradar.backend.product.price;

import ee.hinnaradar.backend.persistence.enums.AvailabilityStatus;
import ee.hinnaradar.backend.persistence.enums.CollectionStatus;
import ee.hinnaradar.backend.persistence.enums.PriceBasis;
import ee.hinnaradar.backend.persistence.enums.QuantityUnit;
import ee.hinnaradar.backend.product.price.PriceComparisonPolicy.CanonicalPackage;
import ee.hinnaradar.backend.product.price.PriceComparisonPolicy.Decision;
import ee.hinnaradar.backend.product.price.PriceComparisonPolicy.Evidence;
import ee.hinnaradar.backend.product.price.PriceComparisonPolicy.Freshness;
import ee.hinnaradar.backend.product.price.PriceComparisonPolicy.Reason;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PriceComparisonPolicyTests {
    private static final Instant NOW = Instant.parse("2026-12-22T12:00:00Z");
    private static final Instant RECENT = NOW.minusSeconds(60);
    private final PriceComparisonPolicy policy =
            new PriceComparisonPolicy(PriceComparisonPolicy.DEFAULT_MAX_AGE);

    private static class Fixture {
        CanonicalPackage product = new CanonicalPackage(10L, new BigDecimal("1.0"), QuantityUnit.L, 1, false);
        Long historicalProductId = 10L;
        BigDecimal quantity = new BigDecimal("1.0000");
        QuantityUnit unit = QuantityUnit.L;
        Integer pack = 1;
        PriceBasis basis = PriceBasis.PACKAGE;
        BigDecimal selling = new BigDecimal("1.49");
        String currency = "EUR";
        AvailabilityStatus availability = AvailabilityStatus.IN_STOCK;
        Instant observed = RECENT;
        Instant verified = RECENT;
        Instant seen = RECENT;
        CollectionStatus run = CollectionStatus.SUCCESS;
        String promotion;
        Instant promotionStart;
        Instant promotionEnd;
        boolean partial;

        Evidence evidence() {
            return new Evidence(historicalProductId, quantity, unit, pack, basis, selling,
                    currency, availability, observed, verified, run, promotion,
                    promotionStart, promotionEnd, partial);
        }
    }

    private Decision evaluate(Fixture f) {
        return policy.evaluate(f.product, f.evidence(), f.seen, NOW);
    }

    private void excluded(Fixture f, Reason... reasons) {
        var result = evaluate(f);
        assertFalse(result.comparable());
        assertEquals(List.of(reasons), result.reasons());
    }

    @Test void freshKnownOrdinaryPackagePriceIsComparable() {
        var result = evaluate(new Fixture());
        assertTrue(result.comparable());
        assertEquals(Freshness.FRESH, result.freshness());
        assertTrue(result.reasons().isEmpty());
    }

    @Test void missingObservationIsNotAZeroPrice() {
        var f = new Fixture();
        var result = policy.evaluate(f.product, null, f.seen, NOW);
        assertEquals(Freshness.UNKNOWN, result.freshness());
        assertEquals(List.of(Reason.NO_OBSERVATION), result.reasons());
        assertFalse(result.comparable());
    }

    @Test void historicalIdentityMustBePresent() {
        var f = new Fixture();
        f.historicalProductId = null;
        excluded(f, Reason.IDENTITY_UNCONFIRMED);
    }

    @Test void relinkedListingCannotReuseAnotherProductsPrice() {
        var f = new Fixture();
        f.historicalProductId = 11L;
        excluded(f, Reason.IDENTITY_MISMATCH);
    }

    @Test void variableWeightIsNotRankedAsAFixedPackage() {
        var f = new Fixture();
        f.product = new CanonicalPackage(10L, BigDecimal.ONE, QuantityUnit.L, 1, true);
        excluded(f, Reason.VARIABLE_WEIGHT);
    }

    @Test void missingCanonicalPackageIsUnknown() {
        var f = new Fixture();
        f.product = new CanonicalPackage(10L, null, null, 1, false);
        excluded(f, Reason.PACKAGE_CONTEXT_UNKNOWN);
    }

    @Test void missingHistoricalQuantityOrUnitIsUnknown() {
        var f = new Fixture();
        f.quantity = null;
        excluded(f, Reason.PACKAGE_CONTEXT_UNKNOWN);
        f.quantity = BigDecimal.ONE;
        f.unit = null;
        excluded(f, Reason.PACKAGE_CONTEXT_UNKNOWN);
    }

    @Test void missingHistoricalPackCountIsNotAssumedToBeOne() {
        var f = new Fixture();
        f.pack = null;
        excluded(f, Reason.PACKAGE_CONTEXT_UNKNOWN);
    }

    @Test void nonpositivePackageContextIsUnknown() {
        var f = new Fixture();
        f.pack = 0;
        excluded(f, Reason.PACKAGE_CONTEXT_UNKNOWN);
        f.pack = 1;
        f.quantity = BigDecimal.ZERO;
        excluded(f, Reason.PACKAGE_CONTEXT_UNKNOWN);
    }

    @Test void quantityMustMatchWithoutRounding() {
        var f = new Fixture();
        f.quantity = new BigDecimal("1.0001");
        excluded(f, Reason.PACKAGE_CONTEXT_MISMATCH);
    }

    @Test void quantityUnitsMustMatch() {
        var f = new Fixture();
        f.unit = QuantityUnit.KG;
        excluded(f, Reason.PACKAGE_CONTEXT_MISMATCH);
    }

    @Test void equalTotalQuantityWithDifferentPackCountsIsNotComparable() {
        var f = new Fixture();
        f.pack = 2;
        excluded(f, Reason.PACKAGE_CONTEXT_MISMATCH);
    }

    @Test void compatibleMultipackUsesTotalQuantityWithoutMultiplyingAgain() {
        var f = new Fixture();
        f.product = new CanonicalPackage(10L, new BigDecimal("2"), QuantityUnit.L, 2, false);
        f.quantity = new BigDecimal("2.0000");
        f.pack = 2;
        assertTrue(evaluate(f).comparable());
    }

    @Test void unitAndUnknownPriceBasesAreNotPackagePrices() {
        var f = new Fixture();
        for (var basis : List.of(PriceBasis.KG, PriceBasis.L, PriceBasis.PCS, PriceBasis.UNKNOWN)) {
            f.basis = basis;
            excluded(f, Reason.UNSUPPORTED_PRICE_BASIS);
        }
        f.basis = null;
        excluded(f, Reason.UNSUPPORTED_PRICE_BASIS);
    }

    @Test void unsupportedOrMissingCurrencyIsExcluded() {
        var f = new Fixture();
        f.currency = "USD";
        excluded(f, Reason.UNSUPPORTED_CURRENCY);
        f.currency = null;
        excluded(f, Reason.UNSUPPORTED_CURRENCY);
    }

    @Test void missingSellingPriceIsNotSubstituted() {
        var f = new Fixture();
        f.selling = null;
        excluded(f, Reason.MISSING_SELLING_PRICE);
    }

    @Test void explicitZeroIsDifferentFromMissingAndNegativePrice() {
        var f = new Fixture();
        f.selling = BigDecimal.ZERO;
        assertTrue(evaluate(f).comparable());
        f.selling = new BigDecimal("-0.01");
        excluded(f, Reason.INVALID_SELLING_PRICE);
    }

    @Test void outOfStockAndUnavailableAreExcluded() {
        var f = new Fixture();
        f.availability = AvailabilityStatus.OUT_OF_STOCK;
        excluded(f, Reason.UNAVAILABLE);
        f.availability = AvailabilityStatus.UNAVAILABLE;
        excluded(f, Reason.UNAVAILABLE);
    }

    @Test void unknownAvailabilityIsNotAssumedInStock() {
        var f = new Fixture();
        f.availability = AvailabilityStatus.UNKNOWN;
        excluded(f, Reason.AVAILABILITY_UNKNOWN);
        f.availability = null;
        excluded(f, Reason.AVAILABILITY_UNKNOWN);
    }

    @Test void freshVerificationOfOldObservationIsFresh() {
        var f = new Fixture();
        f.observed = NOW.minus(Duration.ofDays(90));
        assertEquals(Freshness.FRESH, evaluate(f).freshness());
        assertTrue(evaluate(f).comparable());
    }

    @Test void exactFreshnessBoundaryIsStale() {
        var f = new Fixture();
        f.observed = f.verified = f.seen = NOW.minus(Duration.ofHours(24));
        excluded(f, Reason.STALE);
        assertEquals(Freshness.STALE, evaluate(f).freshness());
        f.observed = f.verified = f.seen = f.verified.plusNanos(1000);
        assertTrue(evaluate(f).comparable());
        f.observed = f.verified = f.seen = f.verified.minusNanos(2000);
        excluded(f, Reason.STALE);
    }

    @Test void customMaximumAgeIsApplied() {
        var f = new Fixture();
        var custom = new PriceComparisonPolicy(Duration.ofSeconds(30));
        assertEquals(Duration.ofSeconds(30), custom.maxAge());
        assertEquals(List.of(Reason.STALE), custom.evaluate(f.product, f.evidence(), f.seen, NOW).reasons());
    }

    @Test void invalidMaximumAgeIsRejected() {
        for (var age : List.of(Duration.ZERO, Duration.ofSeconds(-1), Duration.ofDays(31))) {
            assertThrows(IllegalArgumentException.class, () -> new PriceComparisonPolicy(age));
        }
    }

    @Test void observationAndVerificationTimestampsMustBePresentAndOrdered() {
        var f = new Fixture();
        f.observed = null;
        excluded(f, Reason.INVALID_TIMESTAMPS);
        f.observed = RECENT;
        f.verified = null;
        excluded(f, Reason.INVALID_TIMESTAMPS);
        f.verified = RECENT;
        f.seen = null;
        excluded(f, Reason.INVALID_TIMESTAMPS);
        f.seen = RECENT.minusSeconds(1);
        f.verified = RECENT.minusSeconds(1);
        excluded(f, Reason.INVALID_TIMESTAMPS);
    }

    @Test void futureVerificationAndListingSeenAreInvalid() {
        var f = new Fixture();
        f.verified = NOW.plusSeconds(1);
        excluded(f, Reason.INVALID_TIMESTAMPS);
        f.verified = RECENT;
        f.seen = NOW.plusSeconds(1);
        excluded(f, Reason.INVALID_TIMESTAMPS, Reason.LATER_SEEN_WITHOUT_PRICE_VERIFICATION);
    }

    @Test void subsequentIncompleteListingUpdateInvalidatesEarlierPrice() {
        var f = new Fixture();
        f.seen = RECENT.plusNanos(1000);
        excluded(f, Reason.LATER_SEEN_WITHOUT_PRICE_VERIFICATION);
        // A subsequent successful verification restores comparability.
        f.verified = f.seen;
        assertTrue(evaluate(f).comparable());
    }

    @Test void onlySuccessfulOrPartiallySuccessfulVerificationRunsAreEligible() {
        var f = new Fixture();
        f.run = CollectionStatus.PARTIAL_SUCCESS;
        assertTrue(evaluate(f).comparable());
        for (var run : List.of(CollectionStatus.RUNNING, CollectionStatus.FAILED, CollectionStatus.CANCELLED)) {
            f.run = run;
            excluded(f, Reason.VERIFICATION_RUN_NOT_SUCCESSFUL);
        }
        f.run = null;
        excluded(f, Reason.VERIFICATION_RUN_NOT_SUCCESSFUL);
    }

    @Test void freeFormPromotionTermsCannotProveUnconditionalSellingPrice() {
        var f = new Fixture();
        f.promotion = "With loyalty card";
        excluded(f, Reason.PROMOTION_TERMS_UNCONFIRMED);
        f.promotion = " ";
        assertTrue(evaluate(f).comparable());
    }

    @Test void datedPromotionsAreExcludedEvenWithinTheWindow() {
        var f = new Fixture();
        f.promotionStart = NOW.minusSeconds(600);
        f.promotionEnd = NOW.plusSeconds(600);
        excluded(f, Reason.PROMOTION_TERMS_UNCONFIRMED);
        f.promotionEnd = NOW.minusSeconds(1);
        excluded(f, Reason.PROMOTION_TERMS_UNCONFIRMED);
        f.promotionStart = NOW.plusSeconds(600);
        f.promotionEnd = NOW.plusSeconds(1200);
        excluded(f, Reason.PROMOTION_TERMS_UNCONFIRMED);
    }

    @Test void partialCoverageDoesNotInventOptionalFieldsOrDisqualifyKnownOrdinaryPrice() {
        var f = new Fixture();
        f.partial = true;
        assertTrue(evaluate(f).comparable());
        // Partial coverage does not waive other safeguards.
        f.pack = null;
        excluded(f, Reason.PACKAGE_CONTEXT_UNKNOWN);
    }

    @Test void multipleExclusionsAreReportedInStableOrderAndImmutable() {
        var f = new Fixture();
        f.historicalProductId = null;
        f.pack = null;
        f.selling = null;
        f.availability = AvailabilityStatus.UNAVAILABLE;
        var result = evaluate(f);
        assertEquals(List.of(Reason.IDENTITY_UNCONFIRMED, Reason.PACKAGE_CONTEXT_UNKNOWN,
                Reason.MISSING_SELLING_PRICE, Reason.UNAVAILABLE), result.reasons());
        assertThrows(UnsupportedOperationException.class, () -> result.reasons().clear());
    }
}
