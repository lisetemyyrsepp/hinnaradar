package ee.hinnaradar.backend;

import ee.hinnaradar.backend.collection.*;
import ee.hinnaradar.backend.collection.recovery.CollectionRecoveryService;
import ee.hinnaradar.backend.collection.monitoring.CollectionHealthService;
import ee.hinnaradar.backend.persistence.entity.Retailer;
import ee.hinnaradar.backend.persistence.enums.*;
import ee.hinnaradar.backend.persistence.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import java.net.URI;
import java.net.http.*;
import java.util.UUID;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"hinnaradar.collection.recovery.enabled=false", "hinnaradar.collection.monitoring.enabled=true"})
@Testcontainers
class CollectionMonitoringIntegrationTests {
    @Container @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18");
    @Autowired CollectionOwnershipService ownership;
    @Autowired CollectionRecoveryService recovery;
    @Autowired CollectionHealthService health;
    @Autowired RetailerRepository retailers;
    @Autowired CollectionRunRepository runs;
    @Autowired JdbcTemplate jdbc;
    @LocalServerPort int port;

    Retailer retailer() {
        var r = Retailer.create("Monitoring test", "test-" + UUID.randomUUID(), "https://example.com");
        r.setCollectionEnabled(true);
        return retailers.saveAndFlush(r);
    }
    Long start(Retailer r) { return ownership.acquire(r.getId(), CollectionTriggerType.MANUAL); }
    void expire(Long id) {
        jdbc.update("""
            UPDATE collection_runs SET started_at = started_at - interval '1 hour',
            last_heartbeat_at = last_heartbeat_at - interval '1 hour',
            lease_expires_at = lease_expires_at - interval '1 hour' WHERE id = ?
            """, id);
    }
    @Test void expiredRunRecoveredAndFenced() {
        var r = retailer(); var id = start(r); expire(id);
        assertEquals("EXPIRED", health.byCode(r.getCode()).orElseThrow().leaseStatus());
        recovery.recoverExpiredRuns();
        assertEquals(CollectionStatus.FAILED, runs.findById(id).orElseThrow().getStatus());
        assertThrows(CollectionOwnershipException.class, () -> ownership.renewLease(id));
        assertThrows(CollectionOwnershipException.class, () -> ownership.complete(id, CollectionStatus.SUCCESS, null));
        assertFalse(ownership.recoverExpiredRun(id));
    }
    @Test void activeRunPreserved() {
        var r = retailer(); var id = start(r);
        recovery.recoverExpiredRuns();
        assertEquals(CollectionStatus.RUNNING, runs.findById(id).orElseThrow().getStatus());
        assertEquals("ACTIVE", health.byCode(r.getCode()).orElseThrow().leaseStatus());
        ownership.complete(id, CollectionStatus.CANCELLED, null);
    }
    @Test void concurrentRecoveryIsIdempotent() throws Exception {
        var r = retailer(); var id = start(r); expire(id);
        var pool = Executors.newFixedThreadPool(2);
        var gate = new CountDownLatch(1);
        Callable<Boolean> attempt = () -> { gate.await(); return ownership.recoverExpiredRun(id); };
        try {
            var a = pool.submit(attempt); var b = pool.submit(attempt); gate.countDown();
            assertNotEquals(a.get(30, TimeUnit.SECONDS), b.get(30, TimeUnit.SECONDS));
            assertEquals(CollectionStatus.FAILED, runs.findById(id).orElseThrow().getStatus());
        } finally { gate.countDown(); pool.shutdownNow(); }
    }
    @Test void persistedHealthHistory() {
        var r = retailer();
        ownership.complete(start(r), CollectionStatus.SUCCESS, null);
        ownership.complete(start(r), CollectionStatus.FAILED, "private diagnostic");
        ownership.complete(start(r), CollectionStatus.CANCELLED, null);
        ownership.complete(start(r), CollectionStatus.FAILED, "private diagnostic");
        var h = health.byCode(r.getCode()).orElseThrow();
        assertEquals(CollectionStatus.FAILED, h.latestStatus());
        assertEquals(2, h.consecutiveFailures()); assertEquals("FRESH", h.freshness());
        assertNotNull(h.lastSuccessfulAt()); assertEquals("NONE", h.leaseStatus());
    }
    HttpResponse<String> get(String suffix) throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/monitoring/retailers" + suffix)).GET().build(), HttpResponse.BodyHandlers.ofString());
        }
    }
    @Test void httpIndividualAndUnknown() throws Exception {
        var r = retailer(); ownership.complete(start(r), CollectionStatus.FAILED, "private diagnostic");
        var response = get("/" + r.getCode());
        assertEquals(200, response.statusCode()); assertTrue(response.body().contains(r.getCode()));
        assertTrue(response.body().contains("FAILED")); assertFalse(response.body().contains("private diagnostic"));
        assertFalse(response.body().contains("errorMessage"));
        assertEquals(404, get("/missing-" + UUID.randomUUID()).statusCode());
    }
    @Test void httpListIncludesRetailerWithoutHistory() throws Exception {
        var r = retailer(); var response = get("");
        assertEquals(200, response.statusCode()); assertTrue(response.body().contains(r.getCode()));
        assertEquals("UNKNOWN", health.byCode(r.getCode()).orElseThrow().freshness());
    }
}