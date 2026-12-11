package ee.hinnaradar.backend;

import ee.hinnaradar.backend.collection.execution.*;
import ee.hinnaradar.backend.collection.http.*;
import ee.hinnaradar.backend.collection.retailer.rimi.*;
import ee.hinnaradar.backend.persistence.enums.*;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "hinnaradar.collection.http.min-request-interval=1ms")
@Testcontainers
@Import(RimiCollectionIntegrationTests.Config.class)
class RimiCollectionIntegrationTests {
    @Container @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18");
    @Autowired JdbcTemplate jdbc;
    @Autowired CollectionExecutionService execution;
    @Autowired RetailerCollectorRegistry registry;
    @Autowired FixtureSource source;
    private HttpServer server;
    private Long retailerId;
    private final AtomicReference<String> body = new AtomicReference<>();

    @BeforeEach
    void setup() throws Exception {
        retailerId = jdbc.queryForObject("SELECT id FROM retailers WHERE code = 'rimi'", Long.class);
        assertFalse(jdbc.queryForObject("SELECT collection_enabled FROM retailers WHERE id = ?", Boolean.class, retailerId));
        try (var in = Objects.requireNonNull(getClass().getResourceAsStream("/fixtures/rimi/catalogue.json"))) {
            body.set(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/catalogue", exchange -> {
            try {
                byte[] bytes = body.get().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            } finally { exchange.close(); }
        });
        server.start();
        source.uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/catalogue");
        jdbc.update("UPDATE retailers SET collection_enabled = true WHERE id = ?", retailerId);
    }

    @AfterEach
    void cleanup() {
        if (server != null) server.stop(0);
        if (retailerId != null) {
            jdbc.update("DELETE FROM price_observations WHERE retailer_id = ?", retailerId);
            jdbc.update("DELETE FROM retailer_products WHERE retailer_id = ?", retailerId);
            jdbc.update("DELETE FROM collection_runs WHERE retailer_id = ?", retailerId);
            jdbc.update("UPDATE retailers SET collection_enabled = false WHERE id = ?", retailerId);
        }
    }

    private CollectionExecutionResult runCollection() {
        return execution.execute(retailerId, CollectionTriggerType.MANUAL);
    }
    private long observations() {
        return jdbc.queryForObject("SELECT count(*) FROM price_observations WHERE retailer_id = ?", Long.class, retailerId);
    }
    @Test
    void persistsAndVerifiesThenRecordsChangedPrice() {
        var first = runCollection();
        assertEquals(CollectionStatus.SUCCESS, first.status());
        assertEquals(2, first.productsCreated());
        assertEquals(2, first.observationsCreated());
        assertEquals(2, observations());
        var second = runCollection();
        assertEquals(CollectionStatus.SUCCESS, second.status());
        assertEquals(0, second.observationsCreated());
        assertEquals(2, observations());
        assertEquals(2L, jdbc.queryForObject("SELECT count(*) FROM price_observations WHERE last_verified_collection_run_id = ?", Long.class, second.runId()));
        body.set(body.get().replace("1.29", "1.39"));
        var third = runCollection();
        assertEquals(CollectionStatus.SUCCESS, third.status());
        assertEquals(1, third.observationsCreated());
        assertEquals(3, observations());
        assertEquals(0, new BigDecimal("1.39").compareTo(jdbc.queryForObject("SELECT selling_price FROM price_observations WHERE collection_run_id = ?", BigDecimal.class, third.runId())));
    }
    @Test
    void incompletePriceDoesNotCreateObservation() {
        body.set("""
                {"products":[{"id":"incomplete-1","name":"Synthetic product"}],"nextCursor":null}
                """);
        var result = runCollection();
        assertEquals(CollectionStatus.FAILED, result.status());
        assertEquals(1, result.productsCreated());
        assertEquals(0, observations());
        assertTrue(result.errorCount() > 0);
    }
    @Test
    void malformedCatalogueFails() {
        body.set("{invalid");
        var result = runCollection();
        assertEquals(CollectionStatus.FAILED, result.status());
        assertEquals(0, observations());
        assertTrue(result.errorCount() > 0);
    }
    @Test
    void validProductFollowedByInvalidProductIsPartial() {
        body.set(body.get().replace("synthetic-rice-001", ""));
        var result = runCollection();
        assertEquals(CollectionStatus.PARTIAL_SUCCESS, result.status());
        assertEquals(1, observations());
        assertTrue(result.errorCount() > 0);
    }
    @Test
    void disabledRetailerCannotExecute() {
        jdbc.update("UPDATE retailers SET collection_enabled = false WHERE id = ?", retailerId);
        assertThrows(IllegalStateException.class, this::runCollection);
        assertEquals(0, observations());
    }
    static class FixtureSource implements RimiCatalogueSource {
        private final CollectionHttpClient http;
        volatile URI uri;
        FixtureSource(CollectionHttpClient http) { this.http = http; }
        @Override public String fetchPage(CollectionContext context, String cursor) throws Exception {
            if (cursor != null || uri == null || !"127.0.0.1".equals(uri.getHost())) throw new IllegalStateException("Fixture source only");
            return http.get(CollectionHttpRequest.get(context, uri)).bodyAsString();
        }
    }
    @TestConfiguration
    static class Config {
        @Bean FixtureSource fixtureSource(CollectionHttpClient http) { return new FixtureSource(http); }
        @Bean RimiCollector rimiCollector(FixtureSource source) {
            return new RimiCollector(source, new RimiCatalogueParser(), new RimiProductMapper(), 5, 100);
        }
    }
}