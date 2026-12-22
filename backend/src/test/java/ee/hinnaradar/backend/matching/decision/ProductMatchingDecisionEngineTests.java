package ee.hinnaradar.backend.matching.decision;

import ee.hinnaradar.backend.matching.barcode.ExactGtinMatcher.BarcodeEvidence;
import ee.hinnaradar.backend.matching.barcode.ExactGtinMatcher.Provenance;
import ee.hinnaradar.backend.matching.candidate.AttributeCandidateRanker;
import ee.hinnaradar.backend.matching.normalization.ProductAttributeNormalizer;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import static ee.hinnaradar.backend.matching.decision.ProductMatchingDecisionEngine.Outcome.*;
import static ee.hinnaradar.backend.matching.decision.ProductMatchingDecisionEngine.Reason.*;
import static org.junit.jupiter.api.Assertions.*;

class ProductMatchingDecisionEngineTests {
    private static final String GTIN = "036000291452";
    private static final String OTHER = "4006381333931";
    private final ProductAttributeNormalizer normalizer = new ProductAttributeNormalizer();
    private final ProductMatchingDecisionEngine engine = new ProductMatchingDecisionEngine();

    private BarcodeEvidence verified(String raw) {
        return new BarcodeEvidence(raw, Provenance.VERIFIED_GLOBAL_GTIN);
    }
    private BarcodeEvidence unverified(String raw) {
        return new BarcodeEvidence(raw, Provenance.UNVERIFIED);
    }
    private ProductMatchingDecisionEngine.Query query(String name, String brand, String quantity, BarcodeEvidence barcode) {
        return new ProductMatchingDecisionEngine.Query(normalizer.normalize(name, brand, quantity), barcode, false);
    }
    private ProductMatchingDecisionEngine.Candidate candidate(long id, String name, String brand, String quantity,
                                                            BarcodeEvidence... barcodes) {
        return new ProductMatchingDecisionEngine.Candidate(id, normalizer.normalize(name, brand, quantity),
                List.of(barcodes), false);
    }

    private void unresolved(ProductMatchingDecisionEngine.Result result,
                            ProductMatchingDecisionEngine.Outcome outcome,
                            ProductMatchingDecisionEngine.Reason reason) {
        assertEquals(outcome, result.outcome());
        assertEquals(reason, result.reason());
        assertNull(result.productId());
        assertNull(result.method());
        assertNull(result.confidence());
    }

    @Test void verifiedCanonicalGtinWithCorroboratedAttributesMatches() {
        var result = engine.decide(query("Piim Alma 2,5%, 500ml", "ALMA", null, verified(GTIN)),
                List.of(candidate(12, "Piim Alma 2.5% 0.5L", "alma", null, verified("00036000291452"))));
        assertEquals(MATCHED, result.outcome());
        assertEquals(VERIFIED_GTIN_CORROBORATED, result.reason());
        assertEquals(Long.valueOf(12), result.productId());
        assertEquals(ProductMatchingDecisionEngine.Method.GTIN, result.method());
        assertEquals(new BigDecimal("1.0000"), result.confidence());
        assertEquals(List.of(12L), result.candidateIds());
    }

    @Test void missingBrandOnlyPermittedForCorroboratedVerifiedGtin() {
        var result = engine.decide(query("Piim Alma 1L", null, null, verified(GTIN)),
                List.of(candidate(12, "Piim Alma 1L", "Alma", null, verified(GTIN))));
        assertEquals(MATCHED, result.outcome());
        assertEquals(Long.valueOf(12), result.productId());
    }

    @Test void exactIdentifierDoesNotOverrideBrandSizeUnitOrNumericVariantConflicts() {
        var query = query("Piim Alma 2.5% 1L", "Alma", null, verified(GTIN));
        for (var c : List.of(
                candidate(1, "Piim Alma 2.5% 1L", "Farmi", null, verified(GTIN)),
                candidate(1, "Piim Alma 2.5% 500ml", "Alma", null, verified(GTIN)),
                candidate(1, "Piim Alma 2.5% 1kg", "Alma", null, verified(GTIN)),
                candidate(1, "Piim Alma 3.2% 1L", "Alma", null, verified(GTIN)))) {
            var result = engine.decide(query, List.of(c));
            unresolved(result, REVIEW_REQUIRED, GTIN_ATTRIBUTE_CONFLICT);
            assertEquals(List.of(1L), result.candidateIds());
            assertTrue(result.attributeAssessments().getFirst().hardConflict());
        }
    }

    @Test void equivalentTotalDoesNotHideConflictingMultipacks() {
        var query = query("Piim Alma 2x500ml", "Alma", null, verified(GTIN));
        unresolved(engine.decide(query, List.of(
                candidate(1, "Piim Alma 4x250ml", "Alma", null, verified(GTIN)))),
                REVIEW_REQUIRED, GTIN_ATTRIBUTE_CONFLICT);
        unresolved(engine.decide(query, List.of(
                candidate(1, "Piim Alma 1L", "Alma", null, verified(GTIN)))),
                REVIEW_REQUIRED, GTIN_INSUFFICIENT_CORROBORATION);
        assertEquals(MATCHED, engine.decide(query, List.of(
                candidate(1, "Piim Alma 2x0.5L", "Alma", null, verified(GTIN)))).outcome());
    }

    @Test void changedFlavorProcessingAndMissingVariantRequireReview() {
        var query = query("Piim Alma 2.5% 1L", "Alma", null, verified(GTIN));
        for (String name : List.of("Piim Alma laktoosivaba 2.5% 1L",
                "Piim Alma UHT 2.5% 1L", "Piim Alma vanilje 2.5% 1L", "Piim Alma 1L",
                "Alma Piim 2.5% 1L", "Keefir Alma 2.5% 1L")) {
            unresolved(engine.decide(query, List.of(candidate(1, name, "Alma", null, verified(GTIN)))),
                    REVIEW_REQUIRED, GTIN_INSUFFICIENT_CORROBORATION);
        }
    }

    @Test void missingOrUnsafeQuantityCannotAutomaticallyMatch() {
        unresolved(engine.decide(query("Piim Alma", "Alma", null, verified(GTIN)),
                List.of(candidate(1, "Piim Alma", "Alma", null, verified(GTIN)))),
                REVIEW_REQUIRED, GTIN_INSUFFICIENT_CORROBORATION);
        unresolved(engine.decide(query("Piim Alma 1L", "Alma", "500ml", verified(GTIN)),
                List.of(candidate(1, "Piim Alma 1L", "Alma", null, verified(GTIN)))),
                REVIEW_REQUIRED, GTIN_ATTRIBUTE_CONFLICT);
    }

    @Test void conflictingVerifiedGtinCannotFallBackToPerfectAttributeMatch() {
        var result = engine.decide(query("Piim Alma 1L", "Alma", null, verified(GTIN)),
                List.of(candidate(1, "Piim Alma 1L", "Alma", null, verified(OTHER))));
        unresolved(result, UNMATCHED, VERIFIED_GTIN_NOT_FOUND);
        assertTrue(result.candidateIds().isEmpty());
    }

    @Test void invalidVerifiedEvidenceDoesNotFallBackToAttributes() {
        for (String raw : new String[]{null, "925074", "036000291453", "000000000001191624"}) {
            unresolved(engine.decide(query("Piim Alma 1L", "Alma", null, verified(raw)),
                    List.of(candidate(1, "Piim Alma 1L", "Alma", null, verified(GTIN)))),
                    REVIEW_REQUIRED, INVALID_VERIFIED_GTIN);
        }
    }

    @Test void multipleVerifiedProductIdsAreAmbiguousEvenWhenOneNameFitsBetter() {
        var result = engine.decide(query("Piim Alma 1L", "Alma", null, verified(GTIN)),
                List.of(candidate(2, "Piim Alma 1L", "Alma", null, verified(GTIN)),
                        candidate(1, "Keefir Alma 1L", "Alma", null, verified("00036000291452"))));
        unresolved(result, AMBIGUOUS, MULTIPLE_VERIFIED_GTIN_CANDIDATES);
        assertEquals(List.of(1L, 2L), result.candidateIds());
    }

    @Test void multipleVerifiedIdentifiersForSameProductAreNotMultipleProducts() {
        var result = engine.decide(query("Piim Alma 1L", "Alma", null, verified(GTIN)),
                List.of(candidate(12, "Piim Alma 1L", "Alma", null,
                        verified(GTIN), verified("00036000291452"), verified(OTHER))));
        assertEquals(MATCHED, result.outcome());
        assertEquals(Long.valueOf(12), result.productId());
    }

    @Test void verifiedQueryCannotMatchUnverifiedCandidateBarcode() {
        unresolved(engine.decide(query("Piim Alma 1L", "Alma", null, verified(GTIN)),
                List.of(candidate(1, "Piim Alma 1L", "Alma", null, unverified(GTIN)))),
                UNMATCHED, VERIFIED_GTIN_NOT_FOUND);
    }

    @Test void perfectAttributeScoreAndUnverifiedBarcodeStillRequireReview() {
        var result = engine.decide(query("Piim Alma 2x500ml", "Alma", null, unverified(GTIN)),
                List.of(candidate(1, "Piim Alma 2x500ml", "Alma", null, verified(GTIN))));
        unresolved(result, REVIEW_REQUIRED, ATTRIBUTE_REVIEW_ONLY);
        assertEquals(List.of(1L), result.candidateIds());
        assertEquals(new BigDecimal("1.0000"), result.attributeAssessments().getFirst().score());
    }

    @Test void retailerSpecificIdentifierCannotActAsVerifiedGtin() {
        var barcode = new BarcodeEvidence(GTIN, Provenance.RETAILER_SPECIFIC);
        unresolved(engine.decide(query("Piim Alma 1L", "Alma", null, barcode),
                List.of(candidate(1, "Piim Alma 1L", "Alma", null, verified(GTIN)))),
                REVIEW_REQUIRED, ATTRIBUTE_REVIEW_ONLY);
    }

    @Test void equallyRankedAttributeCandidatesAreAmbiguousNotArbitrarilySelected() {
        var result = engine.decide(query("Piim Alma 1L", "Alma", null, unverified(null)),
                List.of(candidate(9, "Piim Alma 1L", "Alma", null),
                        candidate(3, "Piim Alma 1L", "Alma", null)));
        unresolved(result, AMBIGUOUS, CLOSE_ATTRIBUTE_CANDIDATES);
        assertEquals(List.of(3L, 9L), result.candidateIds());
    }

    @Test void configurableMarginAndTruncatedRankingFailSafely() {
        var query = query("Piim Alma 1L", "Alma", null, unverified(null));
        var candidates = List.of(candidate(1, "Piim Alma 1L", "Alma", null),
                candidate(2, "Piim Alma 1L", null, null));
        unresolved(engine.decide(query, candidates), REVIEW_REQUIRED, ATTRIBUTE_REVIEW_ONLY);
        var wide = new ProductMatchingDecisionEngine(new ProductMatchingDecisionEngine.Policy(
                AttributeCandidateRanker.Policy.defaults(), new BigDecimal("0.20")));
        unresolved(wide.decide(query, candidates), AMBIGUOUS, CLOSE_ATTRIBUTE_CANDIDATES);
        var limitOne = new ProductMatchingDecisionEngine(new ProductMatchingDecisionEngine.Policy(
                new AttributeCandidateRanker.Policy(new BigDecimal("0.50"), new BigDecimal("0.45"), 1),
                new BigDecimal("0.05")));
        unresolved(limitOne.decide(query, candidates), AMBIGUOUS, TRUNCATED_CANDIDATE_LIST);
        assertThrows(IllegalArgumentException.class, () -> new ProductMatchingDecisionEngine.Policy(
                AttributeCandidateRanker.Policy.defaults(), new BigDecimal("-0.01")));
    }

    @Test void variableWeightNeverReceivesFixedPackageAssociation() {
        var attrs = normalizer.normalize("Kala 1kg", "Test", null);
        var fixed = candidate(1, "Kala 1kg", "Test", null, verified(GTIN));
        var variable = new ProductMatchingDecisionEngine.Candidate(1, attrs, List.of(verified(GTIN)), true);
        unresolved(engine.decide(new ProductMatchingDecisionEngine.Query(attrs, verified(GTIN), true),
                List.of(fixed)), UNMATCHED, VARIABLE_WEIGHT_UNSUPPORTED);
        unresolved(engine.decide(new ProductMatchingDecisionEngine.Query(attrs,
                new BarcodeEvidence(GTIN, Provenance.VARIABLE_WEIGHT), false), List.of(fixed)),
                UNMATCHED, VARIABLE_WEIGHT_UNSUPPORTED);
        unresolved(engine.decide(new ProductMatchingDecisionEngine.Query(attrs, verified(GTIN), false),
                List.of(variable)), REVIEW_REQUIRED, VARIABLE_WEIGHT_UNSUPPORTED);
        unresolved(engine.decide(new ProductMatchingDecisionEngine.Query(attrs, unverified(null), false),
                List.of(variable)), UNMATCHED, NO_PLAUSIBLE_CANDIDATE);
    }

    @Test void noPlausibleCandidateProducesUnmatchedWithoutIdentity() {
        var query = query("Piim Alma 1L", "Alma", null, unverified(null));
        unresolved(engine.decide(query, List.of(candidate(1, "Kohv 1kg", "Other", null))),
                UNMATCHED, NO_PLAUSIBLE_CANDIDATE);
        unresolved(engine.decide(query, List.of()), UNMATCHED, NO_PLAUSIBLE_CANDIDATE);
    }

    @Test void duplicatedInputsAreDeduplicatedButConflictingProfilesRejected() {
        var query = query("Piim Alma 1L", "Alma", null, verified(GTIN));
        var candidate = candidate(1, "Piim Alma 1L", "Alma", null, verified(GTIN));
        assertEquals(MATCHED, engine.decide(query, List.of(candidate, candidate)).outcome());
        assertThrows(IllegalArgumentException.class, () -> engine.decide(query, List.of(candidate,
                candidate(1, "Piim Alma 2L", "Alma", null, verified(GTIN)))));
    }

    @Test void unresolvedReviewEvidenceIsImmutable() {
        var result = engine.decide(query("Piim Alma 1L", "Alma", null, unverified(null)),
                List.of(candidate(1, "Piim Alma 1L", "Alma", null)));
        assertThrows(UnsupportedOperationException.class, () -> result.candidateIds().clear());
        assertThrows(UnsupportedOperationException.class, () -> result.attributeAssessments().clear());
    }
}
