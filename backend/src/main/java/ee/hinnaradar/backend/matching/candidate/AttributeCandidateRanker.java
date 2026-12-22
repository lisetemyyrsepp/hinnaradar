package ee.hinnaradar.backend.matching.candidate;

import ee.hinnaradar.backend.matching.normalization.ProductAttributeNormalizer;
import ee.hinnaradar.backend.matching.normalization.ProductAttributeNormalizer.Attributes;
import ee.hinnaradar.backend.matching.normalization.ProductAttributeNormalizer.QuantityEvidence;
import ee.hinnaradar.backend.matching.normalization.ProductAttributeNormalizer.QuantityStatus;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/** Deterministic attribute candidate ranking, not an automatic match decision. */
public final class AttributeCandidateRanker {
    private static final BigDecimal ZERO = new BigDecimal("0.0000");
    private static final BigDecimal NAME_WEIGHT = new BigDecimal("0.60");
    private static final BigDecimal BRAND_WEIGHT = new BigDecimal("0.20");
    private static final BigDecimal PACKAGE_WEIGHT = new BigDecimal("0.20");
    private static final BigDecimal TOTAL_ONLY_WEIGHT = new BigDecimal("0.10");
    private static final int MAX_INPUT_CANDIDATES = 10_000;

    // Preserve punctuation that may change the meaning of variant words or numbers.
    private static final Pattern TOKEN = Pattern.compile(
            "[\\p{L}\\p{M}\\p{N}]+(?:[./+\\-][\\p{L}\\p{M}\\p{N}]+)*%?|[%+/&-]");
    private static final Pattern DIGIT = Pattern.compile("[\\p{N}]");
    private static final Pattern PACKAGE = Pattern.compile(
            "(?<![\\p{L}\\p{N}])(?<![0-9][.,])(?:[0-9]{1,4}\\s*x\\s*)?"
            + "[0-9]{1,8}(?:[.,][0-9]{1,4})?\\s*(?:kg|ml|g|l|tk|pcs)"
            + "(?:\\s*x\\s*[0-9]{1,4})?(?![\\p{L}\\p{N}])");

    private final ProductAttributeNormalizer normalizer = new ProductAttributeNormalizer();
    private final Policy policy;

    public record Policy(BigDecimal minimumNameSimilarity, BigDecimal minimumScore, int maxResults) {
        public Policy {
            minimumNameSimilarity = threshold(minimumNameSimilarity);
            minimumScore = threshold(minimumScore);
            if (maxResults < 1 || maxResults > 100)
                throw new IllegalArgumentException("Invalid result limit");
        }
        public static Policy defaults() {
            return new Policy(new BigDecimal("0.50"), new BigDecimal("0.45"), 20);
        }
        private static BigDecimal threshold(BigDecimal value) {
            Objects.requireNonNull(value, "threshold");
            if (value.signum() < 0 || value.compareTo(BigDecimal.ONE) > 0
                    || value.stripTrailingZeros().scale() > 4)
                throw new IllegalArgumentException("Threshold must be between 0 and 1, at most four decimal places");
            return value.setScale(4);
        }
    }

    /** Candidate identity is a canonical products-table ID, not a retailer identifier. */
    public record Candidate(long productId, Attributes attributes) {
        public Candidate {
            if (productId <= 0) throw new IllegalArgumentException("Invalid product ID");
            validate(attributes);
        }
    }
    public enum BrandAgreement { SAME, UNKNOWN, CONFLICT }
    public enum QuantityAgreement { SAME_PACKAGE, SAME_TOTAL, UNKNOWN, CONFLICT, UNSAFE }
    public enum NumericAgreement { SAME, NONE, MISSING, CONFLICT }

    /** Scores are ranking signals; even 1.0000 is not a verified match. */
    public record Assessment(long productId, BigDecimal score, BigDecimal nameSimilarity,
            BrandAgreement brand, QuantityAgreement quantity, NumericAgreement numbers,
            boolean sameNameAfterPackageRemoval) {
        public boolean hardConflict() {
            return brand == BrandAgreement.CONFLICT || quantity == QuantityAgreement.CONFLICT
                    || quantity == QuantityAgreement.UNSAFE || numbers == NumericAgreement.CONFLICT;
        }
    }
    public record Ranking(List<Assessment> candidates, int evaluatedCount, int hardConflictCount,
                          int eligibleCount) {
        public Ranking { candidates = List.copyOf(candidates); }
        public boolean truncated() { return eligibleCount > candidates.size(); }
    }

    public AttributeCandidateRanker() { this(Policy.defaults()); }
    public AttributeCandidateRanker(Policy policy) { this.policy = Objects.requireNonNull(policy); }

    /**
     * Assess separately from ranking thresholds, so later decision policies can
     * evaluate even exact barcode candidates for contradictory attributes.
     */
    public Assessment assess(Attributes query, Candidate candidate) {
        validate(query);
        Objects.requireNonNull(candidate, "candidate");
        return assess(query, signature(query), candidate);
    }

    public Ranking rank(Attributes query, Collection<Candidate> input) {
        validate(query);
        Objects.requireNonNull(input, "input");
        if (input.size() > MAX_INPUT_CANDIDATES) throw new IllegalArgumentException("Candidate limit exceeded");
        // Deduplicate repeated join rows; contradictory rows for one identity are not safe to rank.
        Map<Long, Candidate> distinct = new TreeMap<>();
        for (Candidate candidate : input) {
            Objects.requireNonNull(candidate, "candidate");
            var previous = distinct.putIfAbsent(candidate.productId(), candidate);
            if (previous != null && !previous.equals(candidate))
                throw new IllegalArgumentException("Conflicting attributes for one product ID");
        }
        var querySignature = signature(query);
        var eligible = new ArrayList<Assessment>();
        int conflicts = 0;
        for (Candidate candidate : distinct.values()) {
            var assessment = assess(query, querySignature, candidate);
            if (assessment.hardConflict()) {
                conflicts++;
            } else if (assessment.nameSimilarity().signum() > 0
                    && assessment.nameSimilarity().compareTo(policy.minimumNameSimilarity()) >= 0
                    && assessment.score().compareTo(policy.minimumScore()) >= 0) {
                eligible.add(assessment);
            }
        }
        eligible.sort(Comparator.comparing(Assessment::score).reversed()
                .thenComparing(Assessment::nameSimilarity, Comparator.reverseOrder())
                .thenComparingLong(Assessment::productId));
        int count = eligible.size();
        return new Ranking(eligible.subList(0, Math.min(count, policy.maxResults())),
                distinct.size(), conflicts, count);
    }

    private Assessment assess(Attributes query, Signature querySignature, Candidate candidate) {
        var attrs = candidate.attributes();
        var candidateSignature = signature(attrs);
        var nameScore = similarity(querySignature.tokens(), candidateSignature.tokens());
        var brand = brand(query.normalizedBrand(), attrs.normalizedBrand());
        var quantity = quantity(query.quantity(), attrs.quantity());
        var numbers = numbers(querySignature.numbers(), candidateSignature.numbers());
        boolean sameName = !querySignature.orderedTokens().isEmpty()
                && querySignature.orderedTokens().equals(candidateSignature.orderedTokens());
        boolean conflict = brand == BrandAgreement.CONFLICT || quantity == QuantityAgreement.CONFLICT
                || quantity == QuantityAgreement.UNSAFE || numbers == NumericAgreement.CONFLICT;
        BigDecimal score = ZERO;
        if (!conflict) {
            score = nameScore.multiply(NAME_WEIGHT);
            if (brand == BrandAgreement.SAME) score = score.add(BRAND_WEIGHT);
            if (quantity == QuantityAgreement.SAME_PACKAGE) score = score.add(PACKAGE_WEIGHT);
            else if (quantity == QuantityAgreement.SAME_TOTAL) score = score.add(TOTAL_ONLY_WEIGHT);
            score = score.setScale(4, RoundingMode.HALF_UP);
        }
        return new Assessment(candidate.productId(), score, nameScore, brand, quantity, numbers, sameName);
    }

    private static BrandAgreement brand(String a, String b) {
        if (a == null || b == null) return BrandAgreement.UNKNOWN;
        return a.equals(b) ? BrandAgreement.SAME : BrandAgreement.CONFLICT;
    }

    private static QuantityAgreement quantity(QuantityEvidence a, QuantityEvidence b) {
        if (unsafe(a.status()) || unsafe(b.status())) return QuantityAgreement.UNSAFE;
        if (a.status() != QuantityStatus.KNOWN || b.status() != QuantityStatus.KNOWN)
            return QuantityAgreement.UNKNOWN;
        var left = a.value();
        var right = b.value();
        if (left.unit() != right.unit() || left.total().compareTo(right.total()) != 0)
            return QuantityAgreement.CONFLICT;
        if (left.packCount() == null || right.packCount() == null) return QuantityAgreement.SAME_TOTAL;
        return left.packCount().equals(right.packCount()) ? QuantityAgreement.SAME_PACKAGE : QuantityAgreement.CONFLICT;
    }

    private static boolean unsafe(QuantityStatus status) {
        return status == QuantityStatus.AMBIGUOUS || status == QuantityStatus.INVALID
                || status == QuantityStatus.CONFLICT;
    }

    private static NumericAgreement numbers(Set<String> a, Set<String> b) {
        if (a.isEmpty() && b.isEmpty()) return NumericAgreement.NONE;
        if (a.isEmpty() || b.isEmpty()) return NumericAgreement.MISSING;
        return a.equals(b) ? NumericAgreement.SAME : NumericAgreement.CONFLICT;
    }

    private record Signature(List<String> orderedTokens, Map<String, Integer> tokens, Set<String> numbers) {}

    private Signature signature(Attributes attributes) {
        String name = stripKnownPackage(attributes);
        var ordered = new ArrayList<String>();
        var tokens = new HashMap<String, Integer>();
        var numbers = new HashSet<String>();
        var matcher = TOKEN.matcher(name);
        while (matcher.find()) {
            String token = matcher.group();
            ordered.add(token);
            tokens.merge(token, 1, Integer::sum);
            if (DIGIT.matcher(token).find()) numbers.add(token);
        }
        return new Signature(List.copyOf(ordered), Map.copyOf(tokens), Set.copyOf(numbers));
    }

    /**
     * Only remove an explicit package expression when independently recognized
     * by Batch A and consistent with the supplied normalized quantity.
     * This makes 500 ml and 0.5 L comparable while retaining fat percentages,
     * model numbers, flavor descriptions and other name tokens.
     */
    private String stripKnownPackage(Attributes attributes) {
        String name = attributes.normalizedName();
        if (attributes.quantity().status() != QuantityStatus.KNOWN) return name;
        var inName = normalizer.normalizeQuantity(name, null);
        var evidence = quantity(attributes.quantity(), inName);
        if (evidence != QuantityAgreement.SAME_PACKAGE && evidence != QuantityAgreement.SAME_TOTAL)
            return name;
        var matcher = PACKAGE.matcher(name);
        if (!matcher.find()) return name;
        int start = matcher.start(), end = matcher.end();
        if (matcher.find()) return name;
        return name.substring(0, start) + " " + name.substring(end);
    }

    /** Multiset Dice similarity; repeated tokens are not counted as unlimited matches. */
    private static BigDecimal similarity(Map<String, Integer> a, Map<String, Integer> b) {
        int left = a.values().stream().mapToInt(Integer::intValue).sum();
        int right = b.values().stream().mapToInt(Integer::intValue).sum();
        if (left == 0 || right == 0) return ZERO;
        int shared = 0;
        for (var entry : a.entrySet()) shared += Math.min(entry.getValue(), b.getOrDefault(entry.getKey(), 0));
        return BigDecimal.valueOf(shared * 2L)
                .divide(BigDecimal.valueOf((long) left + right), 4, RoundingMode.HALF_UP);
    }

    private static void validate(Attributes attrs) {
        Objects.requireNonNull(attrs, "attributes");
        if (attrs.normalizedName() == null || attrs.normalizedName().isBlank()
                || attrs.normalizedName().length() > 4096
                || (attrs.normalizedBrand() != null && attrs.normalizedBrand().isBlank()))
            throw new IllegalArgumentException("Expected normalized attributes");
        Objects.requireNonNull(attrs.quantity(), "quantity evidence");
    }
}
