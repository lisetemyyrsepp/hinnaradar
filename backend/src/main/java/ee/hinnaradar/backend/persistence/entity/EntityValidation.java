package ee.hinnaradar.backend.persistence.entity;

import java.math.BigDecimal;

final class EntityValidation {

    private EntityValidation() {
    }

    static String requiredText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(
                    field + " must not be blank");
        }

        return value;
    }

    static String requiredText(
            String value, String field, int maxLength) {

        requiredText(value, field);

        if (value.codePointCount(0, value.length()) > maxLength) {
            throw new IllegalArgumentException(
                    field + " must not exceed "
                            + maxLength + " characters");
        }

        return value;
    }

    static int positive(int value, String field) {
        if (value <= 0) {
            throw new IllegalArgumentException(
                    field + " must be positive");
        }

        return value;
    }

    static BigDecimal positiveQuantity(BigDecimal value) {
        if (value == null) {
            return null;
        }

        if (value.signum() <= 0) {
            throw new IllegalArgumentException(
                    "Quantity must be positive");
        }

        BigDecimal normalized = value.stripTrailingZeros();

        if (normalized.scale() > 4
                || (long) normalized.precision() - normalized.scale() > 8) {
            throw new IllegalArgumentException(
                    "Quantity must fit NUMERIC(12,4)");
        }

        return value;
    }

    static BigDecimal nonNegativeAmount(
            BigDecimal value, String field) {

        if (value == null) {
            return null;
        }

        if (value.signum() < 0) {
            throw new IllegalArgumentException(
                    field + " must not be negative");
        }

        BigDecimal normalized = value.stripTrailingZeros();

        if (normalized.scale() > 4
                || (long) normalized.precision()
                - normalized.scale() > 8) {
            throw new IllegalArgumentException(
                    field + " must fit NUMERIC(12,4)");
        }

        return value;
    }

    static <T> T required(T value, String field) {
        if (value == null) {
            throw new IllegalArgumentException(
                    field + " must not be null");
        }

        return value;
    }
}
