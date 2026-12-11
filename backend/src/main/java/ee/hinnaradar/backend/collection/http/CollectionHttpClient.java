package ee.hinnaradar.backend.collection.http;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.net.ssl.SSLException;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static ee.hinnaradar.backend.collection.http.CollectionHttpException.Reason;

@Service
public class CollectionHttpClient {

    private static final Logger log =
            LoggerFactory.getLogger(CollectionHttpClient.class);

    private final HttpClient client;
    private final CollectionHttpProperties properties;
    private final RetailerRateLimiter rateLimiter;
    private final HttpRetryPolicy retryPolicy;

    public CollectionHttpClient(
            @Qualifier("collectionJavaHttpClient")
            HttpClient client,
            CollectionHttpProperties properties,
            RetailerRateLimiter rateLimiter,
            HttpRetryPolicy retryPolicy) {

        this.client = Objects.requireNonNull(client);
        this.properties = Objects.requireNonNull(properties);
        this.rateLimiter = Objects.requireNonNull(rateLimiter);
        this.retryPolicy = Objects.requireNonNull(retryPolicy);
    }

    /**
     * Executes a trusted collector GET request.
     *
     * The caller must select an authorized retailer endpoint.
     * This method must not be exposed as an arbitrary URL proxy.
     */
    public CollectionHttpResponse get(
            CollectionHttpRequest request)
            throws CollectionHttpException, InterruptedException {

        Objects.requireNonNull(request, "request");

        if (TransactionSynchronizationManager
                .isActualTransactionActive()) {

            throw new IllegalStateException(
                    "HTTP collection must run outside database transactions");
        }

        checkInterrupted();

        long deadline = System.nanoTime()
                + properties.overallTimeout().toNanos();

        String retailer = request.retailerCode();

        for (int attempt = 1;
                attempt <= properties.maxAttempts();
                attempt++) {

            HttpResponse<byte[]> response;

            try {
                response = executeAttempt(
                        request, deadline, attempt);

            } catch (IOException failure) {

                if (findCause(
                        failure,
                        BoundedBodySubscriber
                                .ResponseTooLargeException.class)
                        != null) {

                    throw new CollectionHttpException(
                            Reason.RESPONSE_TOO_LARGE,
                            null,
                            attempt,
                            "HTTP response exceeded size limit",
                            failure);
                }

                IOException classified =
                        classifyNetworkFailure(failure);

                Reason reason =
                        classified instanceof HttpTimeoutException
                                ? Reason.TIMEOUT
                                : Reason.NETWORK_FAILURE;

                if (!retryPolicy.isRetryableException(classified)
                        || !retryPolicy.canRetry(attempt)) {

                    throw new CollectionHttpException(
                            reason,
                            null,
                            attempt,
                            "HTTP network request failed",
                            failure);
                }

                log.warn(
                        "HTTP retry: retailer={}, attempt={}, reason={}",
                        retailer, attempt, reason);

                waitBeforeRetry(
                        retryPolicy.backoff(attempt),
                        deadline,
                        attempt,
                        null);

                continue;
            }

            int status = response.statusCode();

            log.debug(
                    "HTTP response: retailer={}, attempt={}, status={}",
                    retailer, attempt, status);

            if (status >= 200 && status < 300) {
                return new CollectionHttpResponse(
                        response.uri(),
                        status,
                        response.headers(),
                        response.body(),
                        attempt);
            }

            Duration retryAfter = response.headers()
                    .allValues("Retry-After")
                    .stream()
                    .flatMap(value -> RetryAfterParser.parse(
                            value, Instant.now()).stream())
                    .max(Duration::compareTo)
                    .orElse(null);

            // Publish server-directed cooldowns even when this
            // request has exhausted its own retry attempts.
            if (status == 429 || status == 503) {

                Duration cooldown = retryAfter != null
                        ? retryAfter
                        : retryPolicy.backoff(attempt);

                rateLimiter.defer(retailer, cooldown);

                if (retryAfter != null
                        && !retryPolicy.acceptsRetryAfter(retryAfter)) {

                    throw new CollectionHttpException(
                            Reason.RETRY_AFTER_EXCEEDS_LIMIT,
                            status,
                            attempt,
                            "Server requested an excessive retry delay");
                }
            }

            if (!retryPolicy.isRetryableStatus(status)
                    || !retryPolicy.canRetry(attempt)) {

                throw new CollectionHttpException(
                        Reason.HTTP_STATUS,
                        status,
                        attempt,
                        "HTTP request returned status " + status);
            }

            if (retryAfter != null
                    && !retryPolicy.acceptsRetryAfter(retryAfter)) {

                rateLimiter.defer(retailer, retryAfter);

                throw new CollectionHttpException(
                        Reason.RETRY_AFTER_EXCEEDS_LIMIT,
                        status,
                        attempt,
                        "Server requested an excessive retry delay");
            }

            Duration delay = retryPolicy.retryDelay(
                    attempt, retryAfter);

            log.warn(
                    "HTTP retry: retailer={}, attempt={}, status={}, delayMs={}",
                    retailer, attempt, status, delay.toMillis());

            waitBeforeRetry(
                    delay, deadline, attempt, status);
        }

        throw new IllegalStateException(
                "HTTP retry loop ended unexpectedly");
    }

    private HttpResponse<byte[]> executeAttempt(
            CollectionHttpRequest request,
            long deadline,
            int attempt)
            throws IOException,
            CollectionHttpException,
            InterruptedException {

        URI original = request.uri();
        URI current = original;
        int redirects = 0;

        while (true) {
            checkInterrupted();

            Duration remaining = remainingTime(
                    deadline, attempt, null);

            if (!rateLimiter.acquire(
                    request.retailerCode(), remaining)) {

                throw new CollectionHttpException(
                        Reason.RETAILER_COOLDOWN,
                        null,
                        attempt,
                        "Rate limiter wait exceeds request budget");
            }

            remaining = remainingTime(
                    deadline, attempt, null);

            Duration timeout = minimum(
                    remaining, properties.requestTimeout());

            HttpRequest httpRequest = HttpRequest
                    .newBuilder(current)
                    .timeout(timeout)
                    .header("User-Agent", properties.userAgent())
                    .header("Accept", "*/*")
                    .header("Accept-Encoding", "identity")
                    .GET()
                    .build();

            HttpResponse<byte[]> response =
                    send(httpRequest, deadline, attempt);

            int status = response.statusCode();

            if (!isRedirect(status)) {
                return response;
            }

            if (redirects >= properties.maxRedirects()) {
                throw new CollectionHttpException(
                        Reason.REDIRECT_LIMIT_EXCEEDED,
                        status,
                        attempt,
                        "HTTP redirect limit exceeded");
            }

            String location = response.headers()
                    .firstValue("Location")
                    .orElse(null);

            if (location == null || location.isBlank()) {
                throw new CollectionHttpException(
                        Reason.INVALID_REDIRECT,
                        status,
                        attempt,
                        "HTTP redirect has no valid Location");
            }

            URI destination;

            try {
                destination = current.resolve(location);

                CollectionHttpRequest.validateUri(destination);

            } catch (IllegalArgumentException failure) {
                throw new CollectionHttpException(
                        Reason.INVALID_REDIRECT,
                        status,
                        attempt,
                        "Invalid HTTP redirect destination",
                        failure);
            }

            if (!sameOrigin(original, destination)) {
                throw new CollectionHttpException(
                        Reason.INVALID_REDIRECT,
                        status,
                        attempt,
                        "Cross-origin HTTP redirect rejected");
            }

            redirects++;

            log.debug(
                    "HTTP redirect: retailer={}, attempt={}, redirect={}",
                    request.retailerCode(), attempt, redirects);

            current = destination;
        }
    }

    private HttpResponse<byte[]> send(
            HttpRequest request,
            long deadline,
            int attempt)
            throws IOException,
            CollectionHttpException,
            InterruptedException {

        checkInterrupted();

        long requestDeadline = System.nanoTime()
                + request.timeout().orElseThrow().toNanos();

        CompletableFuture<HttpResponse<byte[]>> pending =
                client.sendAsync(
                        request,
                        BoundedBodySubscriber.handler(
                                properties.maxResponseBytes()));

        try {
            long now = System.nanoTime();

            long waitNanos = Math.min(
                    deadline - now,
                    requestDeadline - now);

            if (waitNanos <= 0) {
                throw new TimeoutException();
            }

            HttpResponse<byte[]> response =
                    pending.get(waitNanos, TimeUnit.NANOSECONDS);

            remainingTime(deadline, attempt, null);

            if (requestDeadline - System.nanoTime() <= 0) {
                throw new TimeoutException();
            }

            return response;

        } catch (TimeoutException failure) {

            pending.cancel(true);

            if (deadline - System.nanoTime() <= 0) {
                throw new CollectionHttpException(
                        Reason.DEADLINE_EXCEEDED,
                        null,
                        attempt,
                        "Overall HTTP deadline exceeded",
                        failure);
            }

            HttpTimeoutException timeout =
                    new HttpTimeoutException(
                            "HTTP response deadline exceeded");

            timeout.initCause(failure);
            throw timeout;

        } catch (InterruptedException failure) {

            pending.cancel(true);
            Thread.currentThread().interrupt();
            throw failure;

        } catch (ExecutionException failure) {

            Throwable cause = failure.getCause();

            if (cause instanceof IOException ioFailure) {
                throw ioFailure;
            }

            throw new IOException(
                    "HTTP execution failed", cause);
        }
    }

    private static IOException classifyNetworkFailure(
            IOException failure) {

        SSLException sslFailure =
                findCause(failure, SSLException.class);

        if (sslFailure != null) {
            return sslFailure;
        }

        Throwable current = failure;

        for (int depth = 0;
                current != null && depth < 32;
                depth++, current = current.getCause()) {

            if (current instanceof HttpTimeoutException
                    || current instanceof java.net.SocketException
                    || current instanceof java.net.SocketTimeoutException
                    || current instanceof java.io.EOFException) {

                return (IOException) current;
            }
        }

        return failure;
    }

    private static <T extends Throwable> T findCause(
            Throwable failure,
            Class<T> type) {

        Throwable current = failure;

        for (int depth = 0;
                current != null && depth < 32;
                depth++, current = current.getCause()) {

            if (type.isInstance(current)) {
                return type.cast(current);
            }
        }

        return null;
    }

    private static boolean isRedirect(int status) {
        return switch (status) {
            case 301, 302, 303, 307, 308 -> true;
            default -> false;
        };
    }

    static boolean sameOrigin(URI first, URI second) {
        return first.getScheme().equalsIgnoreCase(
                        second.getScheme())
                && first.getHost().equalsIgnoreCase(
                        second.getHost())
                && effectivePort(first)
                        == effectivePort(second);
    }

    private static int effectivePort(URI uri) {
        if (uri.getPort() != -1) {
            return uri.getPort();
        }

        return uri.getScheme().equalsIgnoreCase("https")
                ? 443
                : 80;
    }

    private static Duration remainingTime(
            long deadline,
            int attempt,
            Integer status)
            throws CollectionHttpException {

        long remaining = deadline - System.nanoTime();

        if (remaining <= 0) {
            throw new CollectionHttpException(
                    Reason.DEADLINE_EXCEEDED,
                    status,
                    attempt,
                    "Overall HTTP deadline exceeded");
        }

        return Duration.ofNanos(remaining);
    }

    private static Duration minimum(
            Duration first,
            Duration second) {

        return first.compareTo(second) <= 0
                ? first
                : second;
    }

    private static void waitBeforeRetry(
            Duration delay,
            long deadline,
            int attempt,
            Integer status)
            throws CollectionHttpException, InterruptedException {

        Duration remaining = remainingTime(
                deadline, attempt, status);

        if (delay.compareTo(remaining) >= 0) {
            throw new CollectionHttpException(
                    Reason.DEADLINE_EXCEEDED,
                    status,
                    attempt,
                    "Retry delay exceeds remaining request budget");
        }

        try {
            TimeUnit.NANOSECONDS.sleep(delay.toNanos());

        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw failure;
        }
    }

    private static void checkInterrupted()
            throws InterruptedException {

        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException(
                    "HTTP collection interrupted");
        }
    }
}
