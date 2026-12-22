package ee.hinnaradar.backend.matching.normalization;

import ee.hinnaradar.backend.persistence.enums.QuantityUnit;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic, conservative matching inputs. No translation, brand inference,
 * fuzzy matching, barcode inference or persistence is performed here.
 */
public final class ProductAttributeNormalizer {
    private static final String NUMBER = "[0-9]{1,8}(?:[.,][0-9]{1,4})?";
    private static final String UNIT = "kg|ml|g|l|tk|pcs";
    private static final String MEASUREMENT =
            "(?:(?<packs>[0-9]{1,4})\\s*x\\s*)?"
            + "(?<amount>" + NUMBER + ")\\s*(?<unit>" + UNIT + ")"
            + "(?:\\s*x\\s*(?<reversePacks>[0-9]{1,4}))?";
    private static final Pattern EXACT = Pattern.compile("^" + MEASUREMENT + "$");
    private static final Pattern SCAN = Pattern.compile(
            "(?<![\\p{L}\\p{N}])(?<![0-9][.,])" + MEASUREMENT + "(?![\\p{L}\\p{N}])");
    private static final Pattern QUANTITY_LIKE = Pattern.compile(
            "[0-9]\\s*(?:" + UNIT + ")(?![\\p{L}\\p{N}])");
    private static final Pattern EXTRA_MULTIPLIER = Pattern.compile(
            "(?:[0-9]\\s*x\\s*(?:[0-9]|$)|(?:^|\\s)x\\s*[0-9])");
    private static final Pattern RANGE_PREFIX = Pattern.compile("[0-9]\\s*[-+/]\\s*$");
    private static final Pattern RANGE_SUFFIX = Pattern.compile("^\\s*[-+/]\\s*[0-9]");
    private static final Pattern APPROXIMATE = Pattern.compile(
            "(?:[~≈≤≥<>]|(?:^|\\s)(?:ca\\.?|u\\.|umbes|approx\\.?))\\s*$");
    private static final Pattern GROUPED_PREFIX = Pattern.compile("[0-9]\\s+$");
    private static final Pattern UNSUPPORTED_PACK = Pattern.compile(
            "[0-9]\\s*[- ]?\\s*(?:pack|pakk|pk|pakkides|pakki)(?![\\p{L}\\p{N}])");
    private static final Pattern RATE_SUFFIX = Pattern.compile("^\\s*/");
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cc}\\p{Cf}]");
    private static final BigDecimal MAX_TOTAL_EXCLUSIVE = new BigDecimal("100000000");
    private static final int MAX_INPUT_LENGTH = 4096;
    private static final int MAX_PACKS = 1000;

    public enum QuantityStatus { KNOWN, UNKNOWN, INVALID, AMBIGUOUS, CONFLICT }
    public enum QuantitySource { NONE, EXPLICIT, NAME, BOTH }

    /** Total mass, volume or number of pieces in the entire offered package. */
    public record Quantity(BigDecimal total, QuantityUnit unit, Integer packCount) {
        public Quantity {
            total = Objects.requireNonNull(total, "total").stripTrailingZeros();
            Objects.requireNonNull(unit, "unit");
            if (total.signum() <= 0 || total.scale() > 4
                    || total.compareTo(MAX_TOTAL_EXCLUSIVE) >= 0
                    || (unit == QuantityUnit.PCS && total.scale() > 0)
                    || (unit == QuantityUnit.PCS && packCount != null && packCount > 0
                        && total.remainder(BigDecimal.valueOf(packCount)).signum() != 0)
                    || (packCount != null && (packCount < 1 || packCount > MAX_PACKS))) {
                throw new IllegalArgumentException("Invalid package quantity");
            }
        }
    }

    /** Unsafe or missing quantities carry no usable amount. */
    public record QuantityEvidence(QuantityStatus status, QuantitySource source, Quantity value) {
        public QuantityEvidence {
            Objects.requireNonNull(status, "status");
            Objects.requireNonNull(source, "source");
            if ((status == QuantityStatus.KNOWN) != (value != null)
                    || (status == QuantityStatus.KNOWN) == (source == QuantitySource.NONE)) {
                throw new IllegalArgumentException("Inconsistent quantity evidence");
            }
        }
    }

    public record Attributes(String normalizedName, String normalizedBrand, QuantityEvidence quantity) {}

    public Attributes normalize(String originalName, String originalBrand, String originalQuantity) {
        return new Attributes(normalizeName(originalName), normalizeBrand(originalBrand),
                normalizeQuantity(originalName, originalQuantity));
    }

    public String normalizeName(String name) {
        String text = clean(name);
        if (text == null) throw new IllegalArgumentException("Product name is required");
        // Preserve meaningful tokens, punctuation, diacritics and variant numbers.
        // Commas between digits in Estonian names represent decimal separators.
        text = text.replaceAll("(?<=[0-9]),(?=[0-9])", ".")
                .replace(',', ' ')
                .replaceAll("(?<=[0-9])\\s+(?=(?:" + UNIT + ")(?![\\p{L}\\p{N}]))", "")
                .replaceAll("(?<=[0-9])\\s+%", "%")
                .replaceAll("(?<=[0-9])\\s*-\\s*(?=[0-9])", "-")
                .replaceAll("(?<=[0-9])\\s*x\\s*(?=[0-9])", "x")
                .replaceAll(" +", " ").strip();
        if (text.isBlank()) throw new IllegalArgumentException("Product name is required");
        return text;
    }

    public String normalizeBrand(String brand) {
        // Only normalize an explicit brand; a product name never implies one.
        return clean(brand);
    }

    public QuantityEvidence normalizeQuantity(String originalName, String originalQuantity) {
        String name = clean(originalName);
        String explicit = clean(originalQuantity);
        var fromName = fromName(name);
        if (explicit == null) return fromName;
        Matcher matcher = EXACT.matcher(explicit);
        Quantity declared = matcher.matches() ? parse(matcher) : null;
        if (declared == null) return problem(QuantityStatus.INVALID);
        if (fromName.status() == QuantityStatus.AMBIGUOUS
                || fromName.status() == QuantityStatus.INVALID) {
            return problem(QuantityStatus.AMBIGUOUS);
        }
        if (fromName.status() != QuantityStatus.KNOWN) {
            return known(declared, QuantitySource.EXPLICIT);
        }
        Quantity inferred = fromName.value();
        if (declared.unit() != inferred.unit()
                || declared.total().compareTo(inferred.total()) != 0
                || (declared.packCount() != null && inferred.packCount() != null
                    && !declared.packCount().equals(inferred.packCount()))) {
            return problem(QuantityStatus.CONFLICT);
        }
        Integer packs = declared.packCount() != null ? declared.packCount() : inferred.packCount();
        return known(new Quantity(declared.total(), declared.unit(), packs), QuantitySource.BOTH);
    }

    private static QuantityEvidence fromName(String name) {
        if (name == null) return problem(QuantityStatus.UNKNOWN);
        Matcher matcher = SCAN.matcher(name);
        if (!matcher.find()) {
            return problem(QUANTITY_LIKE.matcher(name).find() || EXTRA_MULTIPLIER.matcher(name).find()
                    || UNSUPPORTED_PACK.matcher(name).find()
                    ? QuantityStatus.AMBIGUOUS : QuantityStatus.UNKNOWN);
        }
        Quantity candidate = parse(matcher);
        String before = name.substring(0, matcher.start());
        String after = name.substring(matcher.end());
        if (candidate == null || matcher.find()
                || RANGE_PREFIX.matcher(before).find() || RANGE_SUFFIX.matcher(after).find()
                || GROUPED_PREFIX.matcher(before).find()
                || UNSUPPORTED_PACK.matcher(before).find() || UNSUPPORTED_PACK.matcher(after).find()
                || APPROXIMATE.matcher(before).find() || RATE_SUFFIX.matcher(after).find()
                || before.endsWith("-") || before.endsWith("/")
                || EXTRA_MULTIPLIER.matcher(before).find() || EXTRA_MULTIPLIER.matcher(after).find()
                || QUANTITY_LIKE.matcher(before).find() || QUANTITY_LIKE.matcher(after).find()) {
            return problem(QuantityStatus.AMBIGUOUS);
        }
        return known(candidate, QuantitySource.NAME);
    }

    private static Quantity parse(Matcher matcher) {
        try {
            String prefix = matcher.group("packs");
            String suffix = matcher.group("reversePacks");
            if (prefix != null && suffix != null) return null;
            String packText = prefix != null ? prefix : suffix;
            Integer packs = packText == null ? null : Integer.valueOf(packText);
            if (packs != null && (packs < 1 || packs > MAX_PACKS)) return null;

            BigDecimal amount = new BigDecimal(matcher.group("amount").replace(',', '.'));
            String unitText = matcher.group("unit");
            QuantityUnit unit = switch (unitText) {
                case "kg", "g" -> QuantityUnit.KG;
                case "l", "ml" -> QuantityUnit.L;
                case "tk", "pcs" -> QuantityUnit.PCS;
                default -> throw new IllegalArgumentException("Unsupported unit");
            };
            // A fractional number of individual pieces is not a valid count.
            if (unit == QuantityUnit.PCS && amount.stripTrailingZeros().scale() > 0) return null;
            if (unitText.equals("g") || unitText.equals("ml")) amount = amount.movePointLeft(3);
            if (packs != null) amount = amount.multiply(BigDecimal.valueOf(packs));
            return new Quantity(amount, unit, packs);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static QuantityEvidence known(Quantity value, QuantitySource source) {
        return new QuantityEvidence(QuantityStatus.KNOWN, source, value);
    }
    private static QuantityEvidence problem(QuantityStatus status) {
        return new QuantityEvidence(status, QuantitySource.NONE, null);
    }

    private static String clean(String input) {
        if (input == null) return null;
        if (input.length() > MAX_INPUT_LENGTH) throw new IllegalArgumentException("Input exceeds length limit");
        String text = Normalizer.normalize(input, Normalizer.Form.NFC)
                .toLowerCase(Locale.ROOT)
                .replaceAll("[\\p{Z}\\s]+", " ")
                .replaceAll("[\u2010-\u2015\u2212]", "-")
                .replace('\u00d7', 'x').strip();
        if (CONTROL.matcher(text).find()) throw new IllegalArgumentException("Unsupported control character");
        return text.isBlank() ? null : text;
    }
}
