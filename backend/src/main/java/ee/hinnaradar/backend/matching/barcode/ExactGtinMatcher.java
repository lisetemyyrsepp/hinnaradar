package ee.hinnaradar.backend.matching.barcode;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;

/**
 * Finds exact canonical product identifier candidates. No database changes,
 * automatic association, identifier verification or heuristic fallback.
 */
public final class ExactGtinMatcher {
    public enum Provenance {
        VERIFIED_GLOBAL_GTIN, UNVERIFIED, RETAILER_SPECIFIC, VARIABLE_WEIGHT
    }

    /**
     * VERIFIED_GLOBAL_GTIN must come from trusted evidence of the identifier's
     * global product assignment, not a numeric retailer ID or checksum alone.
     */
    public record BarcodeEvidence(String value, Provenance provenance) {
        public BarcodeEvidence { Objects.requireNonNull(provenance, "provenance"); }
    }

    public record Candidate(long productId, BarcodeEvidence barcode) {
        public Candidate {
            if (productId <= 0) throw new IllegalArgumentException("Invalid product ID");
            Objects.requireNonNull(barcode, "barcode");
        }
    }

    public enum Decision { EXACT_CANDIDATE, NO_MATCH, NOT_ELIGIBLE, AMBIGUOUS }

    /**
     * The candidate list is distinct, immutable and sorted by product ID.
     * EXACT_CANDIDATE is not a persisted match decision.
     */
    public record Result(Decision decision, GtinValidator.Status validationStatus,
                         String canonicalGtin, List<Long> productIds) {
        public Result { productIds = List.copyOf(productIds); }
    }

    public Result match(BarcodeEvidence query, Collection<Candidate> candidates) {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(candidates, "candidates");
        var validation = GtinValidator.validate(query.value());
        if (query.provenance() != Provenance.VERIFIED_GLOBAL_GTIN || !validation.eligible()) {
            return new Result(Decision.NOT_ELIGIBLE, validation.status(), null, List.of());
        }
        String key = validation.canonicalGtin();
        var matches = new TreeSet<Long>();
        for (var candidate : candidates) {
            Objects.requireNonNull(candidate, "candidate");
            if (candidate.barcode().provenance() != Provenance.VERIFIED_GLOBAL_GTIN) continue;
            var candidateGtin = GtinValidator.validate(candidate.barcode().value());
            if (candidateGtin.eligible() && key.equals(candidateGtin.canonicalGtin())) {
                matches.add(candidate.productId());
            }
        }
        Decision decision = switch (matches.size()) {
            case 0 -> Decision.NO_MATCH;
            case 1 -> Decision.EXACT_CANDIDATE;
            default -> Decision.AMBIGUOUS;
        };
        return new Result(decision, validation.status(), key, new ArrayList<>(matches));
    }
}
