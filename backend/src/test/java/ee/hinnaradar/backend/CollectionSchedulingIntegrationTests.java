package ee.hinnaradar.backend;
import ee.hinnaradar.backend.collection.CollectionOwnershipService;
import ee.hinnaradar.backend.collection.CollectionOwnershipException;
import ee.hinnaradar.backend.persistence.entity.Retailer;
import ee.hinnaradar.backend.persistence.enums.*;
import ee.hinnaradar.backend.persistence.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import java.util.UUID;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest
@Testcontainers
class CollectionSchedulingIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres =
            new PostgreSQLContainer("postgres:18");
    @Autowired CollectionOwnershipService ownership;
    @Autowired RetailerRepository retailers;
    @Autowired CollectionRunRepository runs;
    @Autowired JdbcTemplate jdbc;
    private Retailer retailer() {
        var r = Retailer.create("Scheduling test",
                "test-" + UUID.randomUUID(),
                "https://example.com");
        r.setCollectionEnabled(true);
        return retailers.saveAndFlush(r);
    }
    @Test
    void firstCollectionIsDue() {
        var r = retailer();
        var id = ownership.acquireDue(r.getId(), r.getCode());
        assertEquals(CollectionTriggerType.SCHEDULED,
                runs.findById(id).orElseThrow().getTriggerType());
    }
    @Test
    void activeRunPreventsAnotherAcquisition() {
        var r = retailer();
        ownership.acquireDue(r.getId(), r.getCode());
        assertThrows(CollectionOwnershipException.class,
                () -> ownership.acquireDue(r.getId(), r.getCode()));
    }
    @Test
    void completedRunPreventsPrematureAcquisition() {
        var r = retailer();
        var id = ownership.acquireDue(r.getId(), r.getCode());
        ownership.complete(id, CollectionStatus.SUCCESS, null);
        assertThrows(CollectionOwnershipException.class,
                () -> ownership.acquireDue(r.getId(), r.getCode()));
    }
    @Test
    void failedRunAlsoRespectsInterval() {
        var r = retailer();
        var id = ownership.acquireDue(r.getId(), r.getCode());
        ownership.complete(id, CollectionStatus.FAILED, "Test failure");
        assertThrows(CollectionOwnershipException.class,
                () -> ownership.acquireDue(r.getId(), r.getCode()));
    }
    @Test
    void disabledRetailerCannotBeAcquired() {
        var r = retailer();
        r.setCollectionEnabled(false);
        retailers.saveAndFlush(r);
        assertThrows(CollectionOwnershipException.class,
                () -> ownership.acquireDue(r.getId(), r.getCode()));
    }
    @Test
    void changedRetailerCodePreventsAcquisition() {
        var r = retailer();
        assertThrows(CollectionOwnershipException.class,
                () -> ownership.acquireDue(r.getId(), "wrong-code"));
    }
    @Test
    void elapsedIntervalAllowsNewCollection() {
        var r = retailer();
        var id = ownership.acquireDue(r.getId(), r.getCode());
        ownership.complete(id, CollectionStatus.SUCCESS, null);
        jdbc.update("""
            UPDATE collection_runs
            SET started_at = started_at - interval '2 hours',
                finished_at = finished_at - interval '2 hours',
                last_heartbeat_at = last_heartbeat_at - interval '2 hours',
                lease_expires_at = lease_expires_at - interval '2 hours'
            WHERE id = ?
            """, id);
        assertNotEquals(id,
                ownership.acquireDue(r.getId(), r.getCode()));
    }
    @Test
    void concurrentAcquisitionHasOnlyOneWinner() throws Exception {
        var r = retailer();
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        Callable<Boolean> attempt = () -> {
            ready.countDown();
            if (!start.await(10, TimeUnit.SECONDS)) {
                throw new TimeoutException();
            }
            try {
                var id = ownership.acquireDue(r.getId(), r.getCode());
                ownership.complete(id, CollectionStatus.SUCCESS, null);
                return true;
            } catch (CollectionOwnershipException e) {
                return false;
            }
        };
        try {
            var a = pool.submit(attempt);
            var b = pool.submit(attempt);
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            int winners = (a.get(30, TimeUnit.SECONDS) ? 1 : 0)
                    + (b.get(30, TimeUnit.SECONDS) ? 1 : 0);
            assertEquals(1, winners);
        } finally {
            start.countDown();
            pool.shutdownNow();
        }
    }
}