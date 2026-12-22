package ee.hinnaradar.backend.matching.decision;

import ee.hinnaradar.backend.matching.barcode.ExactGtinMatcher;
import ee.hinnaradar.backend.matching.barcode.ExactGtinMatcher.BarcodeEvidence;
import ee.hinnaradar.backend.matching.barcode.ExactGtinMatcher.Provenance;
import ee.hinnaradar.backend.matching.candidate.AttributeCandidateRanker;
import ee.hinnaradar.backend.matching.candidate.AttributeCandidateRanker.Assessment;
import ee.hinnaradar.backend.matching.candidate.AttributeCandidateRanker.QuantityAgreement;
import ee.hinnaradar.backend.matching.normalization.ProductAttributeNormalizer.Attributes;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Conservative decision policy for fixed-package product identity.
 * Pure computation: a MATCHED result is a recommendation, not a database write.
 */
public final class ProductMatchingDecisionEngine {
    private static final BigDecimal EXACT_CONFIDENCE = new BigDecimal("1.0000");
    private static final int MAX_CANDIDATES = 10_000;
    private static final int MAX_IDENTIFIERS_PER_PRODUCT = 100;

    public record Policy(AttributeCandidateRanker.Policy ranking, BigDecimal ambiguityMargin) {
        public Policy {
            Objects.requireNonNull(ranking, "ranking policy");
            Objects.requireNonNull(ambiguityMargin, "ambiguity margin");
            if (ambiguityMargin.signum() < 0 || ambiguityMargin.compareTo(BigDecimal.ONE) > 0
                    || ambiguityMargin.stripTrailingZeros().scale() > 4)
                throw new IllegalArgumentException("Invalid ambiguity margin");
            ambiguityMargin = ambiguityMargin.setScale(4);
        }
        public static Policy defaults() {
            return new Policy(AttributeCandidateRanker.Policy.defaults(), new BigDecimal("0.05"));
        }
    }

    public record Query(Attributes attributes, BarcodeEvidence barcode, boolean variableWeight) {
        public Query {
            Objects.requireNonNull(attributes, "attributes");
            Objects.requireNonNull(barcode, "barcode evidence");
        }
    }

    /** Canonical product profile. Multiple verified identifiers may refer to a single product ID. */
    public record Candidate(long productId, Attributes attributes, List<BarcodeEvidence> barcodes,
                            boolean variableWeight) {
        public Candidate {
            // Validate the ID and attribute contract using the ranker's candidate type.
            new AttributeCandidateRanker.Candidate(productId, attributes);
            barcodes = List.copyOf(barcodes);
            if (barcodes.size() > MAX_IDENTIFIERS_PER_PRODUCT)
                throw new IllegalArgumentException("Too many product identifiers");
        }
    }

    public enum Outcome { MATCHED, UNMATCHED, AMBIGUOUS, REVIEW_REQUIRED }
    public enum Method { GTIN }

    public enum Reason {
        VERIFIED_GTIN_CORROBORATED,
        VERIFIED_GTIN_NOT_FOUND,
        INVALID_VERIFIED_GTIN,
        MULTIPLE_VERIFIED_GTIN_CANDIDATES,
        GTIN_ATTRIBUTE_CONFLICT,
        GTIN_INSUFFICIENT_CORROBORATION,
        VARIABLE_WEIGHT_UNSUPPORTED,
        ATTRIBUTE_REVIEW_ONLY,
        CLOSE_ATTRIBUTE_CANDIDATES,
        TRUNCATED_CANDIDATE_LIST,
        NO_PLAUSIBLE_CANDIDATE
    }

    public record Result(Outcome outcome, Reason reason, Long productId, Method method,
                         BigDecimal confidence, List<Long> candidateIds,
                         List<Assessment> attributeAssessments) {
        public Result {
            Objects.requireNonNull(outcome, "outcome");
            Objects.requireNonNull(reason, "reason");
            candidateIds = List.copyOf(candidateIds);
            attributeAssessments = List.copyOf(attributeAssessments);
            if (outcome == Outcome.MATCHED) {
                if (productId == null || productId <= 0 || method == null || confidence == null
                        || !candidateIds.equals(List.of(productId)))
                    throw new IllegalArgumentException("Match requires one confirmed candidate");
            } else if (productId != null || method != null || confidence != null) {
                throw new IllegalArgumentException("Unresolved decisions cannot assign products");
            }
        }
    }

    private final Policy policy;
    private final AttributeCandidateRanker ranker;
    private final ExactGtinMatcher gtin = new ExactGtinMatcher();

    public ProductMatchingDecisionEngine() { this(Policy.defaults()); }
    public ProductMatchingDecisionEngine(Policy policy) {
        this.policy = Objects.requireNonNull(policy, "policy");
        ranker = new AttributeCandidateRanker(policy.ranking());
    }

    public Result decide(Query query, Collection<Candidate> input) {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(input, "candidates");
        if (input.size() > MAX_CANDIDATES) throw new IllegalArgumentException("Candidate limit exceeded");
        Map<Long, Candidate> candidates = new TreeMap<>();
        for (Candidate candidate : input) {
            Objects.requireNonNull(candidate, "candidate");
            var previous = candidates.putIfAbsent(candidate.productId(), candidate);
            if (previous != null && !previous.equals(candidate))
                throw new IllegalArgumentException("Conflicting product profiles for one ID");
        }

        if (query.variableWeight() || query.barcode().provenance() == Provenance.VARIABLE_WEIGHT)
            return unresolved(Outcome.UNMATCHED, Reason.VARIABLE_WEIGHT_UNSUPPORTED, List.of(), List.of());

        if (query.barcode().provenance() == Provenance.VERIFIED_GLOBAL_GTIN)
            return decideVerified(query, candidates);
        return decideAttributes(query, candidates.values());
    }

    private Result decideVerified(Query query, Map<Long, Candidate> candidates) {
        var identifiers = new ArrayList<ExactGtinMatcher.Candidate>();
        for (Candidate candidate : candidates.values()) {
            for (BarcodeEvidence barcode : candidate.barcodes())
                identifiers.add(new ExactGtinMatcher.Candidate(candidate.productId(), barcode));
        }

        var exact = gtin.match(query.barcode(), identifiers);
        return switch (exact.decision()) {
            case NOT_ELIGIBLE -> unresolved(Outcome.REVIEW_REQUIRED, Reason.INVALID_VERIFIED_GTIN, List.of(), List.of());
            case NO_MATCH -> unresolved(Outcome.UNMATCHED, Reason.VERIFIED_GTIN_NOT_FOUND, List.of(), List.of());
            case AMBIGUOUS -> unresolved(Outcome.AMBIGUOUS, Reason.MULTIPLE_VERIFIED_GTIN_CANDIDATES,
                    exact.productIds(), List.of());
            case EXACT_CANDIDATE -> corroborate(query, candidates.get(exact.productIds().getFirst()));
        };
    }

    private Result corroborate(Query query, Candidate candidate) {
        var ids = List.of(candidate.productId());
        if (candidate.variableWeight())
            return unresolved(Outcome.REVIEW_REQUIRED, Reason.VARIABLE_WEIGHT_UNSUPPORTED, ids, List.of());

        var assessment = ranker.assess(query.attributes(), rankCandidate(candidate));
        var details = List.of(assessment);
        if (assessment.hardConflict())
            return unresolved(Outcome.REVIEW_REQUIRED, Reason.GTIN_ATTRIBUTE_CONFLICT, ids, details);

        // A verified identifier is strong evidence, but suspicious name or quantity
        // changes require review rather than silently accepting a possible source error.
        var quantity = assessment.quantity();
        boolean sameQuantity = quantity == QuantityAgreement.SAME_PACKAGE
                || quantity == QuantityAgreement.SAME_TOTAL;
        if (!sameQuantity || !assessment.sameNameAfterPackageRemoval())
            return unresolved(Outcome.REVIEW_REQUIRED, Reason.GTIN_INSUFFICIENT_CORROBORATION, ids, details);

        // Matching totals are insufficient if the package count is known on
        // only one side. Both unstated counts are allowed only with verified GTIN.
        var left = query.attributes().quantity().value();
        var right = candidate.attributes().quantity().value();
        if (!Objects.equals(left.packCount(), right.packCount()))
            return unresolved(Outcome.REVIEW_REQUIRED, Reason.GTIN_INSUFFICIENT_CORROBORATION, ids, details);

        return new Result(Outcome.MATCHED, Reason.VERIFIED_GTIN_CORROBORATED,
                candidate.productId(), Method.GTIN, EXACT_CONFIDENCE, ids, details);
    }

    private Result decideAttributes(Query query, Collection<Candidate> candidates) {
        // Variable-weight listings are outside the fixed-package matching policy.
        var fixed = candidates.stream().filter(c -> !c.variableWeight())
                .map(ProductMatchingDecisionEngine::rankCandidate).toList();
        var ranking = ranker.rank(query.attributes(), fixed);
        var ranked = ranking.candidates();
        if (ranked.isEmpty())
            return unresolved(Outcome.UNMATCHED, Reason.NO_PLAUSIBLE_CANDIDATE, List.of(), List.of());

        List<Long> ids = ranked.stream().map(Assessment::productId).toList();

        if (ranking.truncated() && ranked.size() == 1)
            return unresolved(Outcome.AMBIGUOUS, Reason.TRUNCATED_CANDIDATE_LIST, ids, ranked);

        if (ranked.size() >= 2 && ranked.get(0).score().subtract(ranked.get(1).score())
                .compareTo(policy.ambiguityMargin()) <= 0)
            return unresolved(Outcome.AMBIGUOUS, Reason.CLOSE_ATTRIBUTE_CANDIDATES, ids, ranked);

        // Similarity scores are not calibrated for automatic associations.
        // Even a sole candidate with a perfect score needs human verification.
        return unresolved(Outcome.REVIEW_REQUIRED, Reason.ATTRIBUTE_REVIEW_ONLY, ids, ranked);
    }

    private static AttributeCandidateRanker.Candidate rankCandidate(Candidate candidate) {
        return new AttributeCandidateRanker.Candidate(candidate.productId(), candidate.attributes());
    }

    private static Result unresolved(Outcome outcome, Reason reason, List<Long> ids,
                                     List<Assessment> details) {
        return new Result(outcome, reason, null, null, null, ids, details);
    }
}
