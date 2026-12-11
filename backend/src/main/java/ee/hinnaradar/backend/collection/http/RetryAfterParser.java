package ee.hinnaradar.backend.collection.http;

import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Objects;
import java.util.Optional;

public final class RetryAfterParser {

    public static final Duration MAX_SUPPORTED_DELAY =
            Duration.ofDays(3650);

    private RetryAfterParser() {
    }

    public static Optional<Duration> parse(
            String header,
            Instant now) {

        Objects.requireNonNull(now, "now");

        if (header == null || header.isBlank()) {
            return Optional.empty();
        }

        String value = header.trim();

        if (value.matches("[0-9]+")) {
            BigInteger seconds = new BigInteger(value);

            BigInteger maximum = BigInteger.valueOf(
                    MAX_SUPPORTED_DELAY.toSeconds());

            if (seconds.compareTo(maximum) > 0) {
                return Optional.of(MAX_SUPPORTED_DELAY);
            }

            return Optional.of(
                    Duration.ofSeconds(seconds.longValueExact()));
        }

        try {
            Instant retryAt = ZonedDateTime.parse(
                    value,
                    DateTimeFormatter.RFC_1123_DATE_TIME)
                    .toInstant();

            Duration delay = Duration.between(now, retryAt);

            if (delay.isNegative()) {
                return Optional.of(Duration.ZERO);
            }

            if (delay.compareTo(MAX_SUPPORTED_DELAY) > 0) {
                return Optional.of(MAX_SUPPORTED_DELAY);
            }

            return Optional.of(delay);

        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }
}
