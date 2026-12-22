package ee.hinnaradar.backend.matching.barcode;

import java.util.List;
import org.junit.jupiter.api.Test;
import static ee.hinnaradar.backend.matching.barcode.ExactGtinMatcher.Decision.*;
import static ee.hinnaradar.backend.matching.barcode.ExactGtinMatcher.Provenance.*;
import static org.junit.jupiter.api.Assertions.*;

class ExactGtinMatcherTests {
    private final ExactGtinMatcher matcher = new ExactGtinMatcher();

    private static ExactGtinMatcher.BarcodeEvidence verified(String value) {
        return new ExactGtinMatcher.BarcodeEvidence(value, VERIFIED_GLOBAL_GTIN);
    }
    private static ExactGtinMatcher.Candidate candidate(long id, String barcode) {
        return new ExactGtinMatcher.Candidate(id, verified(barcode));
    }

    @Test void matchesVerifiedCanonicalEquivalenceAcrossDifferentLengths() {
        var result = matcher.match(verified("036000291452"), List.of(
                candidate(7, "4006381333931"),
                candidate(42, "00036000291452")));
        assertEquals(EXACT_CANDIDATE, result.decision());
        assertEquals("00036000291452", result.canonicalGtin());
        assertEquals(List.of(42L), result.productIds());
    }

    @Test void duplicateEvidenceForSameProductIsNotAmbiguity() {
        var result = matcher.match(verified("036000291452"), List.of(
                candidate(42, "036000291452"),
                candidate(42, "00036000291452")));
        assertEquals(EXACT_CANDIDATE, result.decision());
        assertEquals(List.of(42L), result.productIds());
    }

    @Test void multipleDistinctProductIdentitiesAreAmbiguous() {
        var result = matcher.match(verified("036000291452"), List.of(
                candidate(42, "036000291452"), candidate(5, "00036000291452")));
        assertEquals(AMBIGUOUS, result.decision());
        assertEquals(List.of(5L, 42L), result.productIds());
    }

    @Test void noExactMatchNeverSubstitutesAnotherValidBarcode() {
        var result = matcher.match(verified("036000291452"), List.of(candidate(42, "4006381333931")));
        assertEquals(NO_MATCH, result.decision());
        assertTrue(result.productIds().isEmpty());
        assertEquals("00036000291452", result.canonicalGtin());
    }

    @Test void syntacticallyValidButUnverifiedRetailerEvidenceCannotMatch() {
        for (var provenance : new ExactGtinMatcher.Provenance[]{UNVERIFIED, RETAILER_SPECIFIC, VARIABLE_WEIGHT}) {
            var result = matcher.match(new ExactGtinMatcher.BarcodeEvidence("036000291452", provenance),
                    List.of(candidate(42, "036000291452")));
            assertEquals(NOT_ELIGIBLE, result.decision());
            assertEquals(GtinValidator.Status.STRUCTURALLY_VALID, result.validationStatus());
            assertNull(result.canonicalGtin());
            assertTrue(result.productIds().isEmpty());
        }
    }

    @Test void invalidMissingOrRestrictedQueryNeverMatchesEvenWithClaimedVerification() {
        for (String raw : new String[]{null, "036000291453", "925074", "000000000001191624",
                GtinValidatorTests.withCheckDigit("230123456789")}) {
            var result = matcher.match(verified(raw), List.of(candidate(42, raw)));
            assertEquals(NOT_ELIGIBLE, result.decision());
            assertNull(result.canonicalGtin());
            assertTrue(result.productIds().isEmpty());
        }
    }

    @Test void unverifiedOrInvalidCandidateEvidenceIsIgnored() {
        var claimed = new ExactGtinMatcher.Candidate(42,
                new ExactGtinMatcher.BarcodeEvidence("036000291452", UNVERIFIED));
        var result = matcher.match(verified("036000291452"),
                List.of(claimed, candidate(5, "036000291453")));
        assertEquals(NO_MATCH, result.decision());
        assertTrue(result.productIds().isEmpty());
    }

    @Test void packageIndicatorIsPartOfIdentity() {
        String caseCode = GtinValidatorTests.withCheckDigit("1400638133393");
        var result = matcher.match(verified(caseCode), List.of(candidate(42, "4006381333931")));
        assertEquals(NO_MATCH, result.decision());
        assertTrue(result.productIds().isEmpty());
    }

    @Test void resultCannotBeModifiedAndInvalidProductIdIsRejected() {
        var result = matcher.match(verified("036000291452"), List.of(candidate(42, "036000291452")));
        assertThrows(UnsupportedOperationException.class, () -> result.productIds().add(7L));
        assertThrows(IllegalArgumentException.class, () -> candidate(0, "036000291452"));
    }
}
