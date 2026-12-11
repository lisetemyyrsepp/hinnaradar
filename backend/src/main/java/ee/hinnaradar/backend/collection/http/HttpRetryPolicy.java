package ee.hinnaradar.backend.collection.http;

import org.springframework.stereotype.Component;

import javax.net.ssl.SSLException;
import java.io.EOFException;
import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;

@Component
public class HttpRetryPolicy {

    private final CollectionHttpProperties properties;

    public HttpRetryPolicy(
            CollectionHttpProperties properties) {

        this.properties = Objects.requireNonNull(properties);
    }

    public boolean isRetryableStatus(int statusCode) {
        return switch (statusCode) {
            case 408, 429, 500, 502, 503, 504 -> true;
            default -> false;
        };
    }

    public boolean isRetryableException(IOException failure) {
        Objects.requireNonNull(failure, "failure");

        // Certificate and TLS failures must not be bypassed.
        if (failure instanceof SSLException) {
            return false;
        }

        return failure instanceof HttpTimeoutException
                || failure instanceof SocketTimeoutException
                || failure instanceof ConnectException
                || failure instanceof SocketException
                || failure instanceof EOFException;
    }

    public boolean canRetry(int completedAttempts) {
        if (completedAttempts < 1) {
            throw new IllegalArgumentException(
                    "Completed attempts must be positive");
        }

        return completedAttempts < properties.maxAttempts();
    }

    public Duration backoff(int failedAttempt) {
        if (failedAttempt < 1) {
            throw new IllegalArgumentException(
                    "Failed attempt must be positive");
        }

        long ceiling = properties.initialBackoff().toNanos();
        long maximum = properties.maxBackoff().toNanos();

        for (int i = 1;
                i < failedAttempt && ceiling < maximum;
                i++) {

            ceiling = Math.min(maximum, ceiling * 2);
        }

        // Equal jitter: random delay between 50% and 100%
        // of the capped exponential backoff.
        long minimum = ceiling / 2;

        long delay = ThreadLocalRandom.current()
                .nextLong(minimum, ceiling + 1);

        return Duration.ofNanos(delay);
    }

    public Duration retryDelay(
            int failedAttempt,
            Duration retryAfter) {

        Duration backoff = backoff(failedAttempt);

        if (retryAfter == null) {
            return backoff;
        }

        if (retryAfter.isNegative()) {
            throw new IllegalArgumentException(
                    "Retry-After cannot be negative");
        }

        return retryAfter.compareTo(backoff) > 0
                ? retryAfter
                : backoff;
    }

    public boolean acceptsRetryAfter(Duration retryAfter) {
        Objects.requireNonNull(retryAfter, "retryAfter");

        return !retryAfter.isNegative()
                && retryAfter.compareTo(
                        properties.maxRetryAfter()) <= 0;
    }
}
