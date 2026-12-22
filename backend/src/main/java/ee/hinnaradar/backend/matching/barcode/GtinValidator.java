package ee.hinnaradar.backend.matching.barcode;

/**
 * Structural validation only; this cannot establish assignment by GS1 or
 * prove that a barcode belongs to a particular product.
 */
public final class GtinValidator {
    private GtinValidator() {}

    public enum Status {
        STRUCTURALLY_VALID, MISSING, INVALID_FORMAT, INVALID_CHECK_DIGIT,
        RESTRICTED_OR_UNSUPPORTED
    }

    /** The canonical key is exposed only for structurally eligible identifiers. */
    public record Validation(Status status, String canonicalGtin) {
        public boolean eligible() { return status == Status.STRUCTURALLY_VALID; }
    }

    public static Validation validate(String raw) {
        if (raw == null || raw.isBlank()) return rejected(Status.MISSING);
        String digits = raw.strip();
        int length = digits.length();
        if ((length != 8 && length != 12 && length != 13 && length != 14)
                || !digits.matches("[0-9]+")) {
            return rejected(Status.INVALID_FORMAT);
        }
        // Exclude the supplied check digit and weight remaining digits from the
        // right by 3, 1, 3, 1 ... before left-padding the validated identifier.
        int sum = 0;
        int weight = 3;
        for (int i = length - 2; i >= 0; i--) {
            sum += (digits.charAt(i) - '0') * weight;
            weight = 4 - weight;
        }
        int expected = (10 - sum % 10) % 10;
        if (expected != digits.charAt(length - 1) - '0') {
            return rejected(Status.INVALID_CHECK_DIGIT);
        }
        String canonical = "0".repeat(14 - length) + digits;
        if (restrictedOrUnsupported(canonical)) {
            return rejected(Status.RESTRICTED_OR_UNSUPPORTED);
        }
        return new Validation(Status.STRUCTURALLY_VALID, canonical);
    }

    /**
     * Conservative MVP exclusions based on GS1 General Specifications prefix
     * allocation tables (GS1 Prefix and GS1-8 Prefix). The rules are not an
     * exhaustive GS1 allocation or ownership check.
     *
     * Evaluate the canonical representation so padding cannot turn a
     * restricted identifier into an eligible one.
     */
    private static boolean restrictedOrUnsupported(String canonical) {
        // Variable-measure GTIN-14 indicator. Fixed package identity only here.
        if (canonical.charAt(0) == '9') return true;
        if (canonical.startsWith("000000")) {
            int prefix = Integer.parseInt(canonical.substring(6, 9));
            // RCN-8, demonstration and reserved GS1-8 ranges.
            return prefix < 100 || (prefix >= 200 && prefix <= 299)
                    || prefix == 952 || prefix >= 977;
        }
        String companyIdentity = canonical.substring(1);
        String firstTwo = companyIdentity.substring(0, 2);
        int prefix = Integer.parseInt(companyIdentity.substring(0, 3));
        // Known RCN ranges, internal allocation, examples and non-product codes.
        return firstTwo.equals("02") || firstTwo.equals("04")
                || firstTwo.charAt(0) == '2'
                || companyIdentity.startsWith("0000000")
                || prefix == 951 || prefix == 952 || prefix >= 980;
    }

    private static Validation rejected(Status status) {
        return new Validation(status, null);
    }
}
