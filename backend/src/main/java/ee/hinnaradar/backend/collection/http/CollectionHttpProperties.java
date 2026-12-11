package ee.hinnaradar.backend.collection.http;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;

@ConfigurationProperties(prefix = "hinnaradar.collection.http")
public record CollectionHttpProperties(
        @DefaultValue("10s") Duration connectTimeout,
        @DefaultValue("30s") Duration requestTimeout,
        @DefaultValue("5m") Duration overallTimeout,
        @DefaultValue("3") int maxAttempts,
        @DefaultValue("2s") Duration minRequestInterval,
        @DefaultValue("1s") Duration initialBackoff,
        @DefaultValue("30s") Duration maxBackoff,
        @DefaultValue("120s") Duration maxRetryAfter,
        @DefaultValue("3") int maxRedirects,
        @DefaultValue("10485760") int maxResponseBytes,
        @DefaultValue("HinnaRadar/0.1") String userAgent,
        Map<String, Duration> retailerIntervals) {

    public CollectionHttpProperties {
        requireDuration(
                connectTimeout, "connectTimeout",
                Duration.ofMinutes(2), false);

        requireDuration(
                requestTimeout, "requestTimeout",
                Duration.ofMinutes(5), false);

        requireDuration(
                overallTimeout, "overallTimeout",
                Duration.ofMinutes(30), false);

        requireDuration(
                minRequestInterval, "minRequestInterval",
                Duration.ofMinutes(10), false);

        requireDuration(
                initialBackoff, "initialBackoff",
                Duration.ofMinutes(5), false);

        requireDuration(
                maxBackoff, "maxBackoff",
                Duration.ofMinutes(5), false);

        requireDuration(
                maxRetryAfter, "maxRetryAfter",
                Duration.ofMinutes(30), true);

        if (connectTimeout.compareTo(requestTimeout) > 0) {
            throw new IllegalArgumentException(
                    "connectTimeout must not exceed requestTimeout");
        }

        if (requestTimeout.compareTo(overallTimeout) > 0) {
            throw new IllegalArgumentException(
                    "requestTimeout must not exceed overallTimeout");
        }

        if (initialBackoff.compareTo(maxBackoff) > 0) {
            throw new IllegalArgumentException(
                    "initialBackoff must not exceed maxBackoff");
        }

        if (maxAttempts < 1 || maxAttempts > 10) {
            throw new IllegalArgumentException(
                    "maxAttempts must be between 1 and 10");
        }

        if (maxRedirects < 0 || maxRedirects > 10) {
            throw new IllegalArgumentException(
                    "maxRedirects must be between 0 and 10");
        }

        if (maxResponseBytes < 1
                || maxResponseBytes > 64 * 1024 * 1024) {

            throw new IllegalArgumentException(
                    "maxResponseBytes must be between 1 and 64 MiB");
        }

        Objects.requireNonNull(userAgent, "userAgent");

        if (userAgent.isBlank()
                || userAgent.length() > 512
                || userAgent.chars().anyMatch(
                        c -> c < 32 || c > 126)) {

            throw new IllegalArgumentException(
                    "Invalid HTTP User-Agent");
        }

        retailerIntervals = retailerIntervals == null
                ? Map.of()
                : Map.copyOf(retailerIntervals);

        retailerIntervals.forEach((code, interval) -> {
            validateRetailerCode(code);

            requireDuration(
                    interval,
                    "retailerIntervals." + code,
                    Duration.ofMinutes(10),
                    false);
        });
    }

    public Duration intervalFor(String retailerCode) {
        validateRetailerCode(retailerCode);

        return retailerIntervals.getOrDefault(
                retailerCode, minRequestInterval);
    }

    static void validateRetailerCode(String code) {
        if (code == null
                || !code.matches("[a-z0-9][a-z0-9_-]{0,49}")) {

            throw new IllegalArgumentException(
                    "Invalid retailer code");
        }
    }

    private static void requireDuration(
            Duration value,
            String name,
            Duration maximum,
            boolean allowZero) {

        Objects.requireNonNull(value, name);

        if (value.isNegative()
                || (!allowZero && value.isZero())
                || value.compareTo(maximum) > 0) {

            throw new IllegalArgumentException(
                    "Invalid duration: " + name);
        }
    }
}
