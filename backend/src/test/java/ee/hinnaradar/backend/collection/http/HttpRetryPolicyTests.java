package ee.hinnaradar.backend.collection.http;

import org.junit.jupiter.api.Test;

import javax.net.ssl.SSLException;
import java.io.EOFException;
import java.io.IOException;
import java.net.ConnectException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class HttpRetryPolicyTests {

    private final HttpRetryPolicy policy =
            new HttpRetryPolicy(
                    CollectionHttpModelTests.properties());

    private final Instant now =
            Instant.parse("2026-01-01T12:00:00Z");

    @Test
    void transientStatusesAreRetryable() {
        for (int status : new int[]{
                408, 429, 500, 502, 503, 504}) {

            assertTrue(policy.isRetryableStatus(status));
        }
    }

    @Test
    void permanentStatusesAreNotRetryable() {
        for (int status : new int[]{
                200, 301, 400, 401, 403, 404, 501}) {

            assertFalse(policy.isRetryableStatus(status));
        }
    }

    @Test
    void transientNetworkExceptionsAreRetryable() {
        assertTrue(policy.isRetryableException(
                new ConnectException()));

        assertTrue(policy.isRetryableException(
                new HttpTimeoutException("timeout")));

        assertTrue(policy.isRetryableException(
                new EOFException()));
    }

    @Test
    void tlsAndUnknownIoFailuresAreNotRetryable() {
        assertFalse(policy.isRetryableException(
                new SSLException("TLS failure")));

        assertFalse(policy.isRetryableException(
                new IOException("Unknown failure")));
    }

    @Test
    void retryBudgetIncludesInitialAttempt() {
        assertTrue(policy.canRetry(1));
        assertTrue(policy.canRetry(2));
        assertFalse(policy.canRetry(3));
        assertFalse(policy.canRetry(4));
    }

    @Test
    void exponentialBackoffRemainsWithinJitterBounds() {
        for (int i = 0; i < 100; i++) {
            assertRange(policy.backoff(1), 10, 20);
            assertRange(policy.backoff(2), 20, 40);
            assertRange(policy.backoff(3), 40, 80);
            assertRange(policy.backoff(10), 50, 100);
        }
    }

    @Test
    void serverDelayTakesPrecedenceOverBackoff() {
        assertEquals(
                Duration.ofSeconds(1),
                policy.retryDelay(
                        1, Duration.ofSeconds(1)));
    }

    @Test
    void excessiveRetryAfterIsRejected() {
        assertTrue(policy.acceptsRetryAfter(
                Duration.ofSeconds(2)));

        assertFalse(policy.acceptsRetryAfter(
                Duration.ofSeconds(3)));
    }

    @Test
    void numericRetryAfterIsParsed() {
        assertEquals(
                Duration.ofSeconds(15),
                RetryAfterParser.parse("15", now).orElseThrow());
    }

    @Test
    void dateRetryAfterIsParsed() {
        assertEquals(
                Duration.ofSeconds(30),
                RetryAfterParser.parse(
                        "Thu, 1 Jan 2026 12:00:30 GMT",
                        now).orElseThrow());
    }

    @Test
    void pastRetryAfterDateReturnsZero() {
        assertEquals(
                Duration.ZERO,
                RetryAfterParser.parse(
                        "Thu, 1 Jan 2026 11:59:00 GMT",
                        now).orElseThrow());
    }

    @Test
    void invalidRetryAfterValuesAreIgnored() {
        assertTrue(RetryAfterParser.parse(null, now).isEmpty());
        assertTrue(RetryAfterParser.parse("", now).isEmpty());
        assertTrue(RetryAfterParser.parse("-5", now).isEmpty());
        assertTrue(RetryAfterParser.parse("invalid", now).isEmpty());
    }

    @Test
    void extremelyLargeRetryAfterDoesNotOverflow() {
        assertEquals(
                RetryAfterParser.MAX_SUPPORTED_DELAY,
                RetryAfterParser.parse(
                        "999999999999999999999999",
                        now).orElseThrow());
    }

    private static void assertRange(
            Duration actual,
            long minimumMs,
            long maximumMs) {

        assertTrue(actual.compareTo(
                Duration.ofMillis(minimumMs)) >= 0);

        assertTrue(actual.compareTo(
                Duration.ofMillis(maximumMs)) <= 0);
    }
}
