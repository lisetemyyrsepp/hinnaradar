package ee.hinnaradar.backend.persistence.entity;

final class GtinValidator {

    private GtinValidator() {
    }

    static String normalize(String value) {
        EntityValidation.requiredText(value, "identifierValue");

        String digits = value.strip();

        if (!digits.matches("[0-9]+")) {
            throw new IllegalArgumentException(
                    "GTIN must contain only ASCII digits");
        }

        int length = digits.length();

        if (length != 8 && length != 12
                && length != 13 && length != 14) {
            throw new IllegalArgumentException(
                    "GTIN must contain 8, 12, 13 or 14 digits");
        }

        if (!hasValidChecksum(digits)) {
            throw new IllegalArgumentException(
                    "Invalid GTIN checksum");
        }

        return "0".repeat(14 - length) + digits;
    }

    private static boolean hasValidChecksum(String digits) {
        int sum = 0;
        int weight = 3;

        for (int i = digits.length() - 2; i >= 0; i--) {
            sum += (digits.charAt(i) - '0') * weight;
            weight = weight == 3 ? 1 : 3;
        }

        int expected = (10 - sum % 10) % 10;
        int actual = digits.charAt(digits.length() - 1) - '0';

        return expected == actual;
    }
}
