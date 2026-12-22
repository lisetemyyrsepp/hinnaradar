package ee.hinnaradar.backend.matching.candidate;

import ee.hinnaradar.backend.matching.normalization.ProductAttributeNormalizer;
import ee.hinnaradar.backend.matching.normalization.ProductAttributeNormalizer.Attributes;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import static ee.hinnaradar.backend.matching.candidate.AttributeCandidateRanker.BrandAgreement;
import static ee.hinnaradar.backend.matching.candidate.AttributeCandidateRanker.QuantityAgreement;
import static ee.hinnaradar.backend.matching.candidate.AttributeCandidateRanker.NumericAgreement;
import static org.junit.jupiter.api.Assertions.*;

class AttributeCandidateRankerTests {
    private final ProductAttributeNormalizer normalizer = new ProductAttributeNormalizer();
    private final AttributeCandidateRanker ranker = new AttributeCandidateRanker();

    private Attributes attrs(String name, String brand, String quantity) {
        return normalizer.normalize(name, brand, quantity);
    }
    private AttributeCandidateRanker.Candidate candidate(long id, String name, String brand, String quantity) {
        return new AttributeCandidateRanker.Candidate(id, attrs(name, brand, quantity));
    }
    private static void score(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual));
        assertEquals(4, actual.scale());
    }

    @Test void equivalentMassAndVolumeRepresentationsDoNotPenalizeName() {
        var query = attrs("Piim ALMA 2,5%, 500 ml", "ALMA", null);
        var assessment = ranker.assess(query, candidate(1, "Piim alma 2.5% 0,5 L", "alma", null));
        score("1", assessment.nameSimilarity());
        score("0.9", assessment.score());
        assertTrue(assessment.sameNameAfterPackageRemoval());
        assertEquals(BrandAgreement.SAME, assessment.brand());
        assertEquals(QuantityAgreement.SAME_TOTAL, assessment.quantity());
        assertEquals(NumericAgreement.SAME, assessment.numbers());
        var grams = ranker.assess(attrs("Või FARMI 200g", "Farmi", null),
                candidate(2, "Või Farmi 0.2kg", "FARMI", null));
        score("1", grams.nameSimilarity());
        score("0.9", grams.score());
    }

    @Test void explicitEquivalentMultipackReceivesFullPackageEvidence() {
        var assessment = ranker.assess(attrs("Piim Alma 2x500 ml", "Alma", null),
                candidate(1, "Piim ALMA 2 × 0,5L", "alma", null));
        assertEquals(QuantityAgreement.SAME_PACKAGE, assessment.quantity());
        score("1", assessment.score());
        assertTrue(assessment.sameNameAfterPackageRemoval());
    }

    @Test void unknownPackCountIsNotFullPackageAgreement() {
        var assessment = ranker.assess(attrs("Piim Alma 2x500ml", "Alma", null),
                candidate(1, "Piim Alma 1L", "Alma", null));
        assertEquals(QuantityAgreement.SAME_TOTAL, assessment.quantity());
        score("0.9", assessment.score());
        assertFalse(assessment.hardConflict());
    }

    @Test void conflictingPackCountsAreExcludedDespiteEqualTotal() {
        var query = attrs("Piim 2x500ml", "Alma", null);
        var candidate = candidate(1, "Piim 4x250ml", "Alma", null);
        var assessment = ranker.assess(query, candidate);
        assertEquals(QuantityAgreement.CONFLICT, assessment.quantity());
        score("0", assessment.score());
        assertTrue(assessment.hardConflict());
        assertTrue(ranker.rank(query, List.of(candidate)).candidates().isEmpty());
    }

    @Test void conflictingQuantityDimensionsAndSizesAreExcluded() {
        var query = attrs("Piim 1L", "Alma", null);
        var result = ranker.rank(query, List.of(
                candidate(1, "Piim 500ml", "Alma", null),
                candidate(2, "Piim 1kg", "Alma", null)));
        assertEquals(2, result.hardConflictCount());
        assertTrue(result.candidates().isEmpty());
    }

    @Test void differentExplicitBrandsExcludeOtherwiseSameName() {
        var query = attrs("Piim 1L", "Alma", null);
        var candidate = candidate(1, "Piim 1L", "Farmi", null);
        var assessment = ranker.assess(query, candidate);
        assertEquals(BrandAgreement.CONFLICT, assessment.brand());
        assertTrue(assessment.hardConflict());
        assertEquals(0, ranker.rank(query, List.of(candidate)).eligibleCount());
    }

    @Test void missingAttributesReceiveNoImplicitAgreement() {
        var query = attrs("Piim", null, null);
        var assessment = ranker.assess(query, candidate(1, "Piim", null, null));
        score("0.6", assessment.score());
        assertEquals(BrandAgreement.UNKNOWN, assessment.brand());
        assertEquals(QuantityAgreement.UNKNOWN, assessment.quantity());
        assertEquals(NumericAgreement.NONE, assessment.numbers());
    }

    @Test void missingBrandDoesNotInventBrandFromProductName() {
        var query = attrs("Piim Alma 2,5%, 1L", null, null);
        var assessment = ranker.assess(query, candidate(1, "Piim Alma 2.5% 1L", "Alma", null));
        assertEquals(BrandAgreement.UNKNOWN, assessment.brand());
        score("0.7", assessment.score());
    }

    @Test void ambiguousOrContradictoryQuantityIsUnsafe() {
        var normal = candidate(1, "Piim Alma 1L", "Alma", null);
        for (var query : List.of(attrs("Piim Alma 500ml + 500ml", "Alma", null),
                                 attrs("Piim Alma 1L", "Alma", "500ml"),
                                 attrs("Piim Alma 1L", "Alma", "0ml"))) {
            var assessment = ranker.assess(query, normal);
            assertEquals(QuantityAgreement.UNSAFE, assessment.quantity());
            assertTrue(assessment.hardConflict());
            assertTrue(ranker.rank(query, List.of(normal)).candidates().isEmpty());
        }
    }

    @Test void differingFatPercentagesAndVariantNumbersAreHardConflicts() {
        assertEquals(NumericAgreement.CONFLICT,
                ranker.assess(attrs("Piim Alma 2,5% 1L", "Alma", null),
                        candidate(1, "Piim Alma 3,2% 1L", "Alma", null)).numbers());
        assertEquals(NumericAgreement.CONFLICT,
                ranker.assess(attrs("Piim A2 1L", "Alma", null),
                        candidate(2, "Piim A1 1L", "Alma", null)).numbers());
        assertTrue(ranker.assess(attrs("Täispiim 3.6-4.2% 1L", null, null),
                candidate(3, "Täispiim 3.6-4.4% 1L", null, null)).hardConflict());
    }

    @Test void missingPercentIsNotTreatedAsNumericAgreement() {
        var assessment = ranker.assess(attrs("Piim Alma 2.5% 1L", "Alma", null),
                candidate(1, "Piim Alma 1L", "Alma", null));
        assertEquals(NumericAgreement.MISSING, assessment.numbers());
        assertFalse(assessment.sameNameAfterPackageRemoval());
        assertFalse(assessment.hardConflict());
        assertTrue(assessment.score().compareTo(new BigDecimal("0.9")) < 0);
    }

    @Test void variantWordsAreRetainedEvenWithHighNameSimilarity() {
        var assessment = ranker.assess(attrs("Piim Alma 2.5% 1L", "Alma", null),
                candidate(1, "Piim Alma laktoosivaba 2.5% 1L", "Alma", null));
        assertFalse(assessment.sameNameAfterPackageRemoval());
        assertTrue(assessment.nameSimilarity().compareTo(BigDecimal.ONE) < 0);
        // Candidate only: final policy must not assume equivalent flavor/processing.
    }

    @Test void tokenOverlapIsMultisetAndOrderInsensitiveButExactNameIsNot() {
        var a = ranker.assess(attrs("Piim Alma Alma 1L", null, null),
                candidate(1, "Alma Piim 1L", null, null));
        score("0.8", a.nameSimilarity());
        assertFalse(a.sameNameAfterPackageRemoval());
        var b = ranker.assess(attrs("Piim Alma 1L", null, null),
                candidate(2, "Alma Piim 1L", null, null));
        score("1", b.nameSimilarity());
        assertFalse(b.sameNameAfterPackageRemoval());
    }

    @Test void rankOrdersByScoreAndUsesStableProductIdForTies() {
        var query = attrs("Piim Alma 1L", "Alma", null);
        var a = candidate(3, "Piim Alma 1L", "Alma", null);
        var b = candidate(2, "Piim Alma 1L", "Alma", null);
        var c = candidate(1, "Piim Alma 1L", null, null);
        var result = ranker.rank(query, List.of(c, a, b));
        assertEquals(List.of(2L, 3L, 1L), result.candidates().stream()
                .map(AttributeCandidateRanker.Assessment::productId).toList());
        assertEquals(3, result.evaluatedCount());
        assertEquals(3, result.eligibleCount());
    }

    @Test void configurableThresholdsAndResultLimitAreRespected() {
        var strict = new AttributeCandidateRanker(new AttributeCandidateRanker.Policy(
                new BigDecimal("0.9"), new BigDecimal("0.85"), 1));
        var query = attrs("Piim Alma 1L", "Alma", null);
        var result = strict.rank(query, List.of(
                candidate(2, "Piim Alma 1L", "Alma", null),
                candidate(3, "Piim Alma 1L", null, null),
                candidate(1, "Piim Alma 1L", "Alma", null)));
        assertEquals(2, result.eligibleCount());
        assertEquals(List.of(1L), result.candidates().stream().map(AttributeCandidateRanker.Assessment::productId).toList());
        assertTrue(result.truncated());
        assertThrows(IllegalArgumentException.class, () -> new AttributeCandidateRanker.Policy(
                new BigDecimal("1.01"), BigDecimal.ZERO, 1));
    }

    @Test void noLexicalOverlapIsNeverRankedEvenIfOtherAttributesMatch() {
        var lenient = new AttributeCandidateRanker(new AttributeCandidateRanker.Policy(
                BigDecimal.ZERO, BigDecimal.ZERO, 20));
        var result = lenient.rank(attrs("Piim 1L", "Alma", null),
                List.of(candidate(1, "Keefir 1L", "Alma", null)));
        assertTrue(result.candidates().isEmpty());
        assertEquals(0, result.eligibleCount());
    }

    @Test void duplicateSameProductIsDeduplicatedAndConflictingRowsRejected() {
        var query = attrs("Piim Alma 1L", "Alma", null);
        var same = candidate(1, "Piim Alma 1L", "Alma", null);
        assertEquals(1, ranker.rank(query, List.of(same, same)).evaluatedCount());
        assertThrows(IllegalArgumentException.class, () -> ranker.rank(query, List.of(
                same, candidate(1, "Piim Alma 2L", "Alma", null))));
    }

    @Test void rankingResultIsImmutableAndEmptyInputIsValid() {
        var query = attrs("Piim Alma 1L", "Alma", null);
        var result = ranker.rank(query, List.of());
        assertEquals(0, result.evaluatedCount());
        assertFalse(result.truncated());
        var populated = ranker.rank(query, List.of(candidate(1, "Piim Alma 1L", "Alma", null)));
        assertThrows(UnsupportedOperationException.class, () -> populated.candidates().clear());
    }
}
