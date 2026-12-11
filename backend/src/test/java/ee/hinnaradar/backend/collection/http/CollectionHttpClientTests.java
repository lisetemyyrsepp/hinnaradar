package ee.hinnaradar.backend.collection.http;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static ee.hinnaradar.backend.collection.http.CollectionHttpException.Reason;

@Timeout(15)
class CollectionHttpClientTests {

    private HttpServer server;
    private ExecutorService executor;
    private HttpClient transport;

    private CollectionHttpClient client;
    private RetailerRateLimiter limiter;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0), 0);

        executor = Executors.newCachedThreadPool();

        server.setExecutor(executor);
        server.start();

        configure(CollectionHttpModelTests.properties());
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }

        if (executor != null) {
            executor.shutdownNow();
        }

        if (transport != null) {
            transport.shutdownNow();
        }
    }

    private void configure(CollectionHttpProperties p) {
        if (transport != null) {
            transport.shutdownNow();
        }

        transport = HttpClient.newBuilder()
                .connectTimeout(p.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .version(HttpClient.Version.HTTP_1_1)
                .build();

        limiter = new RetailerRateLimiter(p);

        client = new CollectionHttpClient(
                transport,
                p,
                limiter,
                new HttpRetryPolicy(p));
    }

    private CollectionHttpProperties customProperties(
            int attempts,
            Duration requestTimeout,
            Duration overallTimeout) {

        return new CollectionHttpProperties(
                Duration.ofMillis(100),
                requestTimeout,
                overallTimeout,
                attempts,
                Duration.ofMillis(30),
                Duration.ofMillis(20),
                Duration.ofMillis(100),
                Duration.ofSeconds(2),
                3,
                1024,
                "HinnaRadar-Test/1.0",
                Map.of());
    }

    private URI uri(String path) {
        return URI.create(
                "http://127.0.0.1:"
                        + server.getAddress().getPort()
                        + path);
    }

    private CollectionHttpResponse get(String path)
            throws Exception {

        return client.get(
                new CollectionHttpRequest("rimi", uri(path)));
    }

    private static void respond(
            HttpExchange exchange,
            int status,
            String body) throws IOException {

        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);

        try (exchange) {
            exchange.sendResponseHeaders(
                    status, bytes.length);

            exchange.getResponseBody().write(bytes);
        }
    }

    private static void redirect(
            HttpExchange exchange,
            String location) throws IOException {

        try (exchange) {
            exchange.getResponseHeaders().set(
                    "Location", location);

            exchange.sendResponseHeaders(302, -1);
        }
    }

    @Test
    void successfulResponseIsReturned() throws Exception {
        server.createContext("/products", exchange ->
                respond(exchange, 200, "{\"products\":[]}"));

        CollectionHttpResponse response = get("/products");

        assertEquals(200, response.statusCode());
        assertEquals(1, response.attempts());
        assertEquals(
                "{\"products\":[]}",
                response.bodyAsString());
    }

    @Test
    void requestUsesGetAndConfiguredHeaders() throws Exception {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> agent = new AtomicReference<>();
        AtomicReference<String> encoding = new AtomicReference<>();

        server.createContext("/headers", exchange -> {
            method.set(exchange.getRequestMethod());

            agent.set(exchange.getRequestHeaders()
                    .getFirst("User-Agent"));

            encoding.set(exchange.getRequestHeaders()
                    .getFirst("Accept-Encoding"));

            respond(exchange, 200, "ok");
        });

        get("/headers");

        assertEquals("GET", method.get());
        assertEquals("HinnaRadar-Test/1.0", agent.get());
        assertEquals("identity", encoding.get());
    }

    @Test
    void transientFailureIsRetried() throws Exception {
        AtomicInteger requests = new AtomicInteger();

        server.createContext("/retry", exchange -> {
            int number = requests.incrementAndGet();

            respond(exchange,
                    number < 3 ? 503 : 200,
                    "response");
        });

        CollectionHttpResponse response = get("/retry");

        assertEquals(3, requests.get());
        assertEquals(3, response.attempts());
        assertEquals(200, response.statusCode());
    }

    @Test
    void retryAttemptsAreBounded() {
        AtomicInteger requests = new AtomicInteger();

        server.createContext("/failure", exchange -> {
            requests.incrementAndGet();
            respond(exchange, 500, "failure");
        });

        CollectionHttpException failure = assertThrows(
                CollectionHttpException.class,
                () -> get("/failure"));

        assertEquals(Reason.HTTP_STATUS, failure.getReason());
        assertEquals(500, failure.getStatusCode());
        assertEquals(3, failure.getAttempts());
        assertEquals(3, requests.get());
    }

    @Test
    void forbiddenResponseIsNotRetried() {
        AtomicInteger requests = new AtomicInteger();

        server.createContext("/forbidden", exchange -> {
            requests.incrementAndGet();
            respond(exchange, 403, "forbidden");
        });

        CollectionHttpException failure = assertThrows(
                CollectionHttpException.class,
                () -> get("/forbidden"));

        assertEquals(403, failure.getStatusCode());
        assertEquals(1, requests.get());
    }

    @Test
    void notFoundResponseIsNotRetried() {
        server.createContext("/missing", exchange ->
                respond(exchange, 404, "missing"));

        CollectionHttpException failure = assertThrows(
                CollectionHttpException.class,
                () -> get("/missing"));

        assertEquals(404, failure.getStatusCode());
        assertEquals(1, failure.getAttempts());
    }

    @Test
    void retryAfterDelayIsRespected() throws Exception {
        AtomicInteger requests = new AtomicInteger();

        AtomicReference<Long> first = new AtomicReference<>();
        AtomicReference<Long> second = new AtomicReference<>();

        server.createContext("/limited", exchange -> {
            if (requests.incrementAndGet() == 1) {
                first.set(System.nanoTime());

                exchange.getResponseHeaders().set(
                        "Retry-After", "1");

                respond(exchange, 429, "limited");
            } else {
                second.set(System.nanoTime());
                respond(exchange, 200, "ok");
            }
        });

        assertEquals(2, get("/limited").attempts());

        assertTrue(
                second.get() - first.get()
                        >= Duration.ofSeconds(1).toNanos());
    }

    @Test
    void excessiveRetryAfterAbortsAndPublishesCooldown()
            throws Exception {

        AtomicInteger requests = new AtomicInteger();

        server.createContext("/cooldown", exchange -> {
            requests.incrementAndGet();

            exchange.getResponseHeaders().set(
                    "Retry-After", "60");

            respond(exchange, 429, "limited");
        });

        CollectionHttpException failure = assertThrows(
                CollectionHttpException.class,
                () -> get("/cooldown"));

        assertEquals(
                Reason.RETRY_AFTER_EXCEEDS_LIMIT,
                failure.getReason());

        assertEquals(1, requests.get());

        assertFalse(limiter.acquire(
                "rimi", Duration.ofMillis(100)));
    }

    @Test
    void finalAttemptStillPublishesServerCooldown()
            throws Exception {

        configure(customProperties(
                1,
                Duration.ofSeconds(2),
                Duration.ofSeconds(5)));

        server.createContext("/final", exchange -> {
            exchange.getResponseHeaders().set(
                    "Retry-After", "2");

            respond(exchange, 429, "limited");
        });

        assertThrows(
                CollectionHttpException.class,
                () -> get("/final"));

        assertFalse(limiter.acquire(
                "rimi", Duration.ofMillis(100)));
    }

    @Test
    void sameOriginRedirectIsFollowed() throws Exception {
        server.createContext("/redirect", exchange ->
                redirect(exchange, "/target"));

        server.createContext("/target", exchange ->
                respond(exchange, 200, "target"));

        CollectionHttpResponse response = get("/redirect");

        assertEquals(uri("/target"), response.uri());
        assertEquals("target", response.bodyAsString());
        assertEquals(1, response.attempts());
    }

    @Test
    void crossOriginRedirectIsRejected() {
        AtomicInteger targetRequests = new AtomicInteger();

        server.createContext("/redirect", exchange ->
                redirect(exchange,
                        "http://localhost:"
                                + server.getAddress().getPort()
                                + "/target"));

        server.createContext("/target", exchange -> {
            targetRequests.incrementAndGet();
            respond(exchange, 200, "target");
        });

        CollectionHttpException failure = assertThrows(
                CollectionHttpException.class,
                () -> get("/redirect"));

        assertEquals(
                Reason.INVALID_REDIRECT,
                failure.getReason());

        assertEquals(0, targetRequests.get());
    }

    @Test
    void redirectLoopIsBounded() {
        AtomicInteger requests = new AtomicInteger();

        server.createContext("/loop", exchange -> {
            requests.incrementAndGet();
            redirect(exchange, "/loop");
        });

        CollectionHttpException failure = assertThrows(
                CollectionHttpException.class,
                () -> get("/loop"));

        assertEquals(
                Reason.REDIRECT_LIMIT_EXCEEDED,
                failure.getReason());

        assertEquals(4, requests.get());
    }

    @Test
    void redirectWithoutLocationIsRejected() {
        server.createContext("/invalid", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(302, -1);
            }
        });

        CollectionHttpException failure = assertThrows(
                CollectionHttpException.class,
                () -> get("/invalid"));

        assertEquals(
                Reason.INVALID_REDIRECT,
                failure.getReason());
    }

    @Test
    void declaredOversizedResponseIsRejected() {
        server.createContext("/large", exchange ->
                respond(exchange, 200, "x".repeat(2048)));

        CollectionHttpException failure = assertThrows(
                CollectionHttpException.class,
                () -> get("/large"));

        assertEquals(
                Reason.RESPONSE_TOO_LARGE,
                failure.getReason());

        assertEquals(1, failure.getAttempts());
    }

    @Test
    void chunkedOversizedResponseIsRejected() {
        server.createContext("/chunked", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(200, 0);

                exchange.getResponseBody().write(
                        new byte[2048]);
            }
        });

        CollectionHttpException failure = assertThrows(
                CollectionHttpException.class,
                () -> get("/chunked"));

        assertEquals(
                Reason.RESPONSE_TOO_LARGE,
                failure.getReason());
    }

    @Test
    void responseAtExactSizeLimitIsAccepted() throws Exception {
        server.createContext("/exact", exchange ->
                respond(exchange, 200, "x".repeat(1024)));

        assertEquals(1024, get("/exact").bodySize());
    }

    @Test
    void slowResponseBodyIsSubjectToTimeout() {
        configure(customProperties(
                1,
                Duration.ofMillis(500),
                Duration.ofSeconds(3)));

        server.createContext("/slow-body", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(200, 2);

                exchange.getResponseBody().write(65);
                exchange.getResponseBody().flush();

                try {
                    Thread.sleep(2000);
                } catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                    return;
                }

                exchange.getResponseBody().write(66);
            }
        });

        CollectionHttpException failure = assertThrows(
                CollectionHttpException.class,
                () -> get("/slow-body"));

        assertEquals(Reason.TIMEOUT, failure.getReason());
    }

    @Test
    void overallBudgetPreventsExcessiveWaiting() {
        configure(customProperties(
                3,
                Duration.ofMillis(200),
                Duration.ofMillis(500)));

        limiter.defer("rimi", Duration.ofSeconds(2));

        AtomicInteger requests = new AtomicInteger();

        server.createContext("/budget", exchange -> {
            requests.incrementAndGet();
            respond(exchange, 200, "ok");
        });

        CollectionHttpException failure = assertThrows(
                CollectionHttpException.class,
                () -> get("/budget"));

        assertEquals(
                Reason.RETAILER_COOLDOWN,
                failure.getReason());

        assertEquals(0, requests.get());
    }

    @Test
    void activeTransactionIsRejectedBeforeNetworkAccess() {
        AtomicInteger requests = new AtomicInteger();

        server.createContext("/transaction", exchange -> {
            requests.incrementAndGet();
            respond(exchange, 200, "ok");
        });

        TransactionSynchronizationManager
                .setActualTransactionActive(true);

        try {
            assertThrows(
                    IllegalStateException.class,
                    () -> get("/transaction"));

            assertEquals(0, requests.get());

        } finally {
            TransactionSynchronizationManager
                    .setActualTransactionActive(false);
        }
    }

    @Test
    void interruptedHttpRequestPreservesInterruptFlag()
            throws Exception {

        CountDownLatch requestReceived = new CountDownLatch(1);

        AtomicBoolean interrupted = new AtomicBoolean();
        AtomicBoolean flagPreserved = new AtomicBoolean();

        AtomicReference<Throwable> unexpected =
                new AtomicReference<>();

        server.createContext("/interrupt", exchange -> {
            requestReceived.countDown();

            try (exchange) {
                try {
                    Thread.sleep(5000);
                } catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                }
            }
        });

        Thread worker = new Thread(() -> {
            try {
                get("/interrupt");

            } catch (InterruptedException failure) {
                interrupted.set(true);
                flagPreserved.set(
                        Thread.currentThread().isInterrupted());

            } catch (Throwable failure) {
                unexpected.set(failure);
            }
        });

        try {
            worker.start();

            assertTrue(requestReceived.await(
                    3, TimeUnit.SECONDS));

            worker.interrupt();
            worker.join(2000);

            assertFalse(worker.isAlive());
            assertNull(unexpected.get());
            assertTrue(interrupted.get());
            assertTrue(flagPreserved.get());

        } finally {
            worker.interrupt();
        }
    }

    @Test
    void retriesPassThroughRateLimiter() throws Exception {
        AtomicInteger requests = new AtomicInteger();

        AtomicReference<Long> first = new AtomicReference<>();
        AtomicReference<Long> second = new AtomicReference<>();

        CollectionHttpProperties p =
                new CollectionHttpProperties(
                        Duration.ofSeconds(1),
                        Duration.ofSeconds(2),
                        Duration.ofSeconds(5),
                        3,
                        Duration.ofMillis(250),
                        Duration.ofMillis(10),
                        Duration.ofMillis(20),
                        Duration.ofSeconds(2),
                        3, 1024, "Test", Map.of());

        configure(p);

        server.createContext("/spacing", exchange -> {
            if (requests.incrementAndGet() == 1) {
                first.set(System.nanoTime());
                respond(exchange, 500, "retry");
            } else {
                second.set(System.nanoTime());
                respond(exchange, 200, "ok");
            }
        });

        assertEquals(2, get("/spacing").attempts());

        assertTrue(
                second.get() - first.get()
                        >= Duration.ofMillis(200).toNanos());
    }

    @Test
    void interruptionDuringRetryBackoffStopsCollection()
            throws Exception {

        CollectionHttpProperties p =
                new CollectionHttpProperties(
                        Duration.ofSeconds(1),
                        Duration.ofSeconds(2),
                        Duration.ofSeconds(10),
                        3,
                        Duration.ofMillis(30),
                        Duration.ofSeconds(4),
                        Duration.ofSeconds(4),
                        Duration.ofSeconds(2),
                        3, 1024, "Test", Map.of());

        configure(p);

        AtomicInteger requests = new AtomicInteger();

        CountDownLatch firstResponse = new CountDownLatch(1);

        AtomicBoolean interrupted = new AtomicBoolean();
        AtomicBoolean flagPreserved = new AtomicBoolean();

        AtomicReference<Throwable> unexpected =
                new AtomicReference<>();

        server.createContext("/backoff", exchange -> {
            requests.incrementAndGet();
            respond(exchange, 500, "retry");
            firstResponse.countDown();
        });

        Thread worker = new Thread(() -> {
            try {
                get("/backoff");

            } catch (InterruptedException failure) {
                interrupted.set(true);
                flagPreserved.set(
                        Thread.currentThread().isInterrupted());

            } catch (Throwable failure) {
                unexpected.set(failure);
            }
        });

        try {
            worker.start();

            assertTrue(firstResponse.await(
                    3, TimeUnit.SECONDS));

            long deadline = System.nanoTime()
                    + Duration.ofSeconds(1).toNanos();

            boolean inBackoff = false;

            while (System.nanoTime() < deadline) {
                for (StackTraceElement frame
                        : worker.getStackTrace()) {

                    if (frame.getMethodName()
                            .equals("waitBeforeRetry")) {

                        inBackoff = true;
                        break;
                    }
                }

                if (inBackoff) {
                    break;
                }

                Thread.sleep(10);
            }

            assertTrue(inBackoff,
                    "Worker did not enter retry backoff");

            worker.interrupt();
            worker.join(2000);

            assertFalse(worker.isAlive());
            assertNull(unexpected.get());
            assertTrue(interrupted.get());
            assertTrue(flagPreserved.get());
            assertEquals(1, requests.get());

        } finally {
            worker.interrupt();
            worker.join(2000);
        }
    }

    @Test
    void redirectRequestsPassThroughRateLimiter()
            throws Exception {

        CollectionHttpProperties p =
                new CollectionHttpProperties(
                        Duration.ofSeconds(1),
                        Duration.ofSeconds(2),
                        Duration.ofSeconds(5),
                        3,
                        Duration.ofMillis(300),
                        Duration.ofMillis(20),
                        Duration.ofMillis(100),
                        Duration.ofSeconds(2),
                        3, 1024, "Test", Map.of());

        configure(p);

        AtomicReference<Long> first = new AtomicReference<>();
        AtomicReference<Long> second = new AtomicReference<>();

        server.createContext("/redirect-spacing", exchange -> {
            first.set(System.nanoTime());
            redirect(exchange, "/redirect-target");
        });

        server.createContext("/redirect-target", exchange -> {
            second.set(System.nanoTime());
            respond(exchange, 200, "target");
        });

        CollectionHttpResponse response =
                get("/redirect-spacing");

        assertEquals(200, response.statusCode());
        assertEquals(1, response.attempts());

        assertTrue(
                second.get() - first.get()
                        >= Duration.ofMillis(200).toNanos());
    }

    @Test
    void overallDeadlineBoundsResponseBodyConsumption() {

        configure(customProperties(
                3,
                Duration.ofMillis(700),
                Duration.ofMillis(700)));

        AtomicInteger requests = new AtomicInteger();

        server.createContext("/overall-body", exchange -> {
            requests.incrementAndGet();

            try (exchange) {
                exchange.sendResponseHeaders(200, 2);

                exchange.getResponseBody().write(65);
                exchange.getResponseBody().flush();

                try {
                    Thread.sleep(3000);
                } catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                    return;
                }

                exchange.getResponseBody().write(66);
            }
        });

        CollectionHttpException failure = assertThrows(
                CollectionHttpException.class,
                () -> get("/overall-body"));

        assertEquals(
                Reason.DEADLINE_EXCEEDED,
                failure.getReason());

        assertEquals(1, requests.get());
    }
}
