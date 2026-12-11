package ee.hinnaradar.backend.collection.http;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpHeaders;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CollectionHttpModelTests {

    static CollectionHttpProperties properties() {
        return new CollectionHttpProperties(
                Duration.ofSeconds(1),
                Duration.ofSeconds(2),
                Duration.ofSeconds(5),
                3,
                Duration.ofMillis(30),
                Duration.ofMillis(20),
                Duration.ofMillis(100),
                Duration.ofSeconds(2),
                3,
                1024,
                "HinnaRadar-Test/1.0",
                Map.of());
    }

    @Test
    void validConfigurationIsAccepted() {
        CollectionHttpProperties p = properties();

        assertEquals(3, p.maxAttempts());
        assertEquals(1024, p.maxResponseBytes());
        assertEquals(
                Duration.ofMillis(30),
                p.intervalFor("rimi"));
    }

    @Test
    void invalidAttemptCountIsRejected() {
        assertThrows(IllegalArgumentException.class, () ->
                new CollectionHttpProperties(
                        Duration.ofSeconds(1),
                        Duration.ofSeconds(2),
                        Duration.ofSeconds(5),
                        0,
                        Duration.ofMillis(30),
                        Duration.ofMillis(20),
                        Duration.ofMillis(100),
                        Duration.ofSeconds(2),
                        3, 1024, "Test", Map.of()));
    }

    @Test
    void invalidTimeoutRelationshipIsRejected() {
        assertThrows(IllegalArgumentException.class, () ->
                new CollectionHttpProperties(
                        Duration.ofSeconds(3),
                        Duration.ofSeconds(2),
                        Duration.ofSeconds(5),
                        3,
                        Duration.ofMillis(30),
                        Duration.ofMillis(20),
                        Duration.ofMillis(100),
                        Duration.ofSeconds(2),
                        3, 1024, "Test", Map.of()));
    }

    @Test
    void invalidResponseSizeIsRejected() {
        assertThrows(IllegalArgumentException.class, () ->
                new CollectionHttpProperties(
                        Duration.ofSeconds(1),
                        Duration.ofSeconds(2),
                        Duration.ofSeconds(5),
                        3,
                        Duration.ofMillis(30),
                        Duration.ofMillis(20),
                        Duration.ofMillis(100),
                        Duration.ofSeconds(2),
                        3, 0, "Test", Map.of()));
    }

    @Test
    void retailerOverridesAreImmutable() {
        Map<String, Duration> overrides = new HashMap<>();

        overrides.put("rimi", Duration.ofSeconds(4));

        CollectionHttpProperties p =
                new CollectionHttpProperties(
                        Duration.ofSeconds(1),
                        Duration.ofSeconds(2),
                        Duration.ofSeconds(5),
                        3,
                        Duration.ofSeconds(2),
                        Duration.ofMillis(20),
                        Duration.ofMillis(100),
                        Duration.ofSeconds(2),
                        3, 1024, "Test", overrides);

        overrides.clear();

        assertEquals(
                Duration.ofSeconds(4),
                p.intervalFor("rimi"));

        assertEquals(
                Duration.ofSeconds(2),
                p.intervalFor("selver"));

        assertThrows(
                UnsupportedOperationException.class,
                () -> p.retailerIntervals().clear());
    }

    @Test
    void validHttpRequestIsAccepted() {
        URI uri = URI.create("https://example.com/products");

        CollectionHttpRequest request =
                new CollectionHttpRequest("rimi", uri);

        assertEquals("rimi", request.retailerCode());
        assertEquals(uri, request.uri());
    }

    @Test
    void invalidRetailerCodesAreRejected() {
        for (String code : List.of(
                "", "RIMI", "rimi shop", "../rimi")) {

            assertThrows(
                    IllegalArgumentException.class,
                    () -> new CollectionHttpRequest(
                            code,
                            URI.create("https://example.com")));
        }
    }

    @Test
    void invalidUrisAreRejected() {
        for (String value : List.of(
                "/products",
                "ftp://example.com",
                "file:///test",
                "https://user:pass@example.com",
                "https://example.com/#fragment",
                "https://example.com:0",
                "https://example.com:65536")) {

            assertThrows(
                    IllegalArgumentException.class,
                    () -> new CollectionHttpRequest(
                            "rimi", URI.create(value)),
                    value);
        }
    }

    @Test
    void responseBodyIsDefensivelyCopied() {
        byte[] source = {65, 66, 67};

        CollectionHttpResponse response =
                new CollectionHttpResponse(
                        URI.create("https://example.com"),
                        200,
                        HttpHeaders.of(
                                Map.of(), (a, b) -> true),
                        source,
                        1);

        source[0] = 90;

        byte[] returned = response.body();
        returned[1] = 90;

        assertEquals("ABC", response.bodyAsString());
        assertEquals(3, response.bodySize());
    }

    @Test
    void originComparisonIncludesSchemeAndPort() {
        URI original = URI.create("https://example.com");

        assertTrue(CollectionHttpClient.sameOrigin(
                original,
                URI.create("https://EXAMPLE.com:443/products")));

        assertFalse(CollectionHttpClient.sameOrigin(
                original,
                URI.create("http://example.com")));

        assertFalse(CollectionHttpClient.sameOrigin(
                original,
                URI.create("https://example.com:8443")));

        assertFalse(CollectionHttpClient.sameOrigin(
                original,
                URI.create("https://other.example.com")));
    }
}
