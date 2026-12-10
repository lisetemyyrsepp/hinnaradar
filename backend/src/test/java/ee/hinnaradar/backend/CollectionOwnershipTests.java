package ee.hinnaradar.backend;

import ee.hinnaradar.backend.collection.CollectionOwnershipException;
import ee.hinnaradar.backend.collection.CollectionOwnershipService;
import ee.hinnaradar.backend.collection.DatabaseClock;
import ee.hinnaradar.backend.persistence.entity.CollectionRun;
import ee.hinnaradar.backend.persistence.entity.Retailer;
import ee.hinnaradar.backend.persistence.enums.CollectionStatus;
import ee.hinnaradar.backend.persistence.enums.CollectionTriggerType;
import ee.hinnaradar.backend.persistence.repository.CollectionRunRepository;
import ee.hinnaradar.backend.persistence.repository.RetailerRepository;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "hinnaradar.collection.lease-duration-seconds=300"
})
@Testcontainers
class CollectionOwnershipTests {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres =
            new PostgreSQLContainer("postgres:18");

    @Autowired
    private CollectionOwnershipService ownership;

    @Autowired
    private RetailerRepository retailers;

    @Autowired
    private CollectionRunRepository runs;

    @Autowired
    private DatabaseClock databaseClock;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Long retailer(boolean active, boolean enabled) {
        String code = "test-" + UUID.randomUUID();

        Retailer retailer = Retailer.create(
                "Test retailer",
                code,
                "https://example.com");

        retailer.setActive(active);
        retailer.setCollectionEnabled(enabled);

        return retailers.saveAndFlush(retailer).getId();
    }

    private Long eligibleRetailer() {
        return retailer(true, true);
    }

    private Long acquire(Long retailerId) {
        return ownership.acquire(
                retailerId,
                CollectionTriggerType.MANUAL);
    }

    private CollectionRun run(Long runId) {
        return runs.findById(runId).orElseThrow();
    }

    private void expire(Long runId) {
        int updated = jdbc.update("""
                UPDATE collection_runs
                SET started_at = clock_timestamp() - interval '20 minutes',
                    last_heartbeat_at =
                        clock_timestamp() - interval '10 minutes',
                    lease_expires_at =
                        clock_timestamp() - interval '5 minutes'
                WHERE id = ?
                """, runId);

        assertEquals(1, updated);
    }

    private int runningCount(Long retailerId) {
        return jdbc.queryForObject("""
                SELECT count(*)
                FROM collection_runs
                WHERE retailer_id = ?
                  AND status = 'RUNNING'
                """, Integer.class, retailerId);
    }

    private TransactionTemplate transaction() {
        return new TransactionTemplate(transactionManager);
    }

    @Test
    void acquiresOwnership() {
        Long retailerId = eligibleRetailer();
        Long runId = acquire(retailerId);

        CollectionRun run = run(runId);

        assertEquals(CollectionStatus.RUNNING, run.getStatus());
        assertEquals(CollectionTriggerType.MANUAL,
                run.getTriggerType());
        assertEquals(run.getStartedAt(),
                run.getLastHeartbeatAt());
        assertTrue(run.hasActiveLease(databaseClock.now()));
        assertNull(run.getFinishedAt());
        assertEquals(1, runningCount(retailerId));
    }

    @Test
    void rejectsDuplicateAcquisition() {
        Long retailerId = eligibleRetailer();
        Long original = acquire(retailerId);

        assertThrows(CollectionOwnershipException.class,
                () -> acquire(retailerId));

        assertEquals(1, runningCount(retailerId));
        assertEquals(CollectionStatus.RUNNING,
                run(original).getStatus());
    }

    @Test
    void differentRetailersHaveIndependentOwnership() {
        Long first = eligibleRetailer();
        Long second = eligibleRetailer();

        assertNotEquals(acquire(first), acquire(second));
        assertEquals(1, runningCount(first));
        assertEquals(1, runningCount(second));
    }

    @Test
    void rejectsInactiveRetailer() {
        Long retailerId = retailer(false, true);

        assertThrows(CollectionOwnershipException.class,
                () -> acquire(retailerId));

        assertEquals(0, runningCount(retailerId));
    }

    @Test
    void rejectsCollectionDisabledRetailer() {
        Long retailerId = retailer(true, false);

        assertThrows(CollectionOwnershipException.class,
                () -> acquire(retailerId));

        assertEquals(0, runningCount(retailerId));
    }

    @Test
    void rejectsUnknownRetailer() {
        assertThrows(CollectionOwnershipException.class,
                () -> acquire(Long.MAX_VALUE));
    }

    @Test
    void renewsActiveLease() {
        Long runId = acquire(eligibleRetailer());

        // Shorten the existing lease to test renewal
        // without relying on Thread.sleep().
        jdbc.update("""
                UPDATE collection_runs
                SET lease_expires_at =
                    clock_timestamp() + interval '1 minute'
                WHERE id = ?
                """, runId);

        Instant previousExpiry = run(runId).getLeaseExpiresAt();
        Instant renewedExpiry = ownership.renewLease(runId);

        assertTrue(renewedExpiry.isAfter(previousExpiry));
        assertEquals(renewedExpiry,
                run(runId).getLeaseExpiresAt());
    }

    @Test
    void persistsCollectionCounters() {
        Long runId = acquire(eligibleRetailer());

        ownership.updateCounters(runId, 100, 20, 30, 80, 2);

        CollectionRun run = run(runId);

        assertEquals(100, run.getProductsDiscovered());
        assertEquals(20, run.getProductsCreated());
        assertEquals(30, run.getProductsUpdated());
        assertEquals(80, run.getObservationsCreated());
        assertEquals(2, run.getErrorCount());
    }

    @Test
    void completionReleasesOwnership() {
        Long retailerId = eligibleRetailer();
        Long original = acquire(retailerId);

        ownership.complete(
                original, CollectionStatus.SUCCESS, null);

        assertEquals(CollectionStatus.SUCCESS,
                run(original).getStatus());
        assertNotNull(run(original).getFinishedAt());
        assertEquals(0, runningCount(retailerId));

        Long replacement = acquire(retailerId);

        assertNotEquals(original, replacement);
        assertEquals(1, runningCount(retailerId));
    }

    @Test
    void rejectsRunningAsCompletionStatus() {
        Long runId = acquire(eligibleRetailer());

        assertThrows(IllegalArgumentException.class,
                () -> ownership.complete(
                        runId, CollectionStatus.RUNNING, null));

        assertEquals(CollectionStatus.RUNNING,
                run(runId).getStatus());
    }

    @Test
    void recoversExpiredLease() {
        Long retailerId = eligibleRetailer();
        Long runId = acquire(retailerId);

        expire(runId);

        assertTrue(ownership.recoverExpiredRun(runId));

        CollectionRun recovered = run(runId);

        assertEquals(CollectionStatus.FAILED,
                recovered.getStatus());
        assertNotNull(recovered.getFinishedAt());
        assertNotNull(recovered.getErrorMessage());
        assertEquals(0, runningCount(retailerId));
    }

    @Test
    void acquisitionAutomaticallyRecoversExpiredRun() {
        Long retailerId = eligibleRetailer();
        Long original = acquire(retailerId);

        expire(original);

        Long replacement = acquire(retailerId);

        assertNotEquals(original, replacement);
        assertEquals(CollectionStatus.FAILED,
                run(original).getStatus());
        assertEquals(CollectionStatus.RUNNING,
                run(replacement).getStatus());
        assertEquals(1, runningCount(retailerId));
    }

    @Test
    void expiredWorkerCannotRenew() {
        Long runId = acquire(eligibleRetailer());
        expire(runId);

        assertThrows(CollectionOwnershipException.class,
                () -> ownership.renewLease(runId));
    }

    @Test
    void supersededWorkerCannotFinalize() {
        Long retailerId = eligibleRetailer();
        Long original = acquire(retailerId);

        expire(original);
        Long replacement = acquire(retailerId);

        assertThrows(CollectionOwnershipException.class,
                () -> ownership.complete(
                        original, CollectionStatus.SUCCESS, null));

        assertEquals(CollectionStatus.FAILED,
                run(original).getStatus());
        assertEquals(CollectionStatus.RUNNING,
                run(replacement).getStatus());
    }

    @Test
    void expiredWorkerCannotUpdateCounters() {
        Long runId = acquire(eligibleRetailer());
        expire(runId);

        assertThrows(CollectionOwnershipException.class,
                () -> ownership.updateCounters(
                        runId, 10, 5, 5, 10, 0));

        assertEquals(0, run(runId).getProductsDiscovered());
    }

    @Test
    void recoveryIsIdempotent() {
        Long runId = acquire(eligibleRetailer());
        expire(runId);

        assertTrue(ownership.recoverExpiredRun(runId));

        Instant finishedAt = run(runId).getFinishedAt();

        assertFalse(ownership.recoverExpiredRun(runId));
        assertEquals(finishedAt, run(runId).getFinishedAt());
    }

    @Test
    void doesNotRecoverActiveLease() {
        Long runId = acquire(eligibleRetailer());

        assertFalse(ownership.recoverExpiredRun(runId));
        assertEquals(CollectionStatus.RUNNING,
                run(runId).getStatus());
    }

    @Test
    void concurrentAcquisitionHasExactlyOneWinner()
            throws Exception {

        Long retailerId = eligibleRetailer();

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try (ExecutorService executor =
                     Executors.newFixedThreadPool(2)) {

            java.util.concurrent.Callable<Boolean> attempt = () -> {
                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException(
                            "Concurrent start timed out");
                }

                try {
                    acquire(retailerId);
                    return true;
                } catch (CollectionOwnershipException expected) {
                    return false;
                }
            };

            Future<Boolean> first = executor.submit(attempt);
            Future<Boolean> second = executor.submit(attempt);

            boolean bothReady = ready.await(10, TimeUnit.SECONDS);
            start.countDown();
            assertTrue(bothReady);

            boolean firstWon = first.get(15, TimeUnit.SECONDS);
            boolean secondWon = second.get(15, TimeUnit.SECONDS);

            assertNotEquals(firstWon, secondWon);
            assertEquals(1, runningCount(retailerId));
        }
    }

    @Test
    void concurrentDifferentRetailersBothSucceed()
            throws Exception {

        Long first = eligibleRetailer();
        Long second = eligibleRetailer();

        CountDownLatch start = new CountDownLatch(1);

        try (ExecutorService executor =
                     Executors.newFixedThreadPool(2)) {

            Future<Long> a = executor.submit(() -> {
                if (!start.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Start timed out");
                }
                return acquire(first);
            });

            Future<Long> b = executor.submit(() -> {
                if (!start.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Start timed out");
                }
                return acquire(second);
            });

            start.countDown();

            assertNotEquals(
                    a.get(15, TimeUnit.SECONDS),
                    b.get(15, TimeUnit.SECONDS));

            assertEquals(1, runningCount(first));
            assertEquals(1, runningCount(second));
        }
    }

    @Test
    void acceptsValidOwnershipInsideTransaction() {
        Long retailerId = eligibleRetailer();
        Long runId = acquire(retailerId);

        transaction().executeWithoutResult(status -> {
            CollectionRun owned =
                    ownership.requireOwnership(runId, retailerId);

            assertEquals(runId, owned.getId());
        });
    }

    @Test
    void rejectsOwnershipForIncorrectRetailer() {
        Long retailerId = eligibleRetailer();
        Long otherRetailer = eligibleRetailer();
        Long runId = acquire(retailerId);

        assertThrows(CollectionOwnershipException.class,
                () -> transaction().executeWithoutResult(status ->
                        ownership.requireOwnership(
                                runId, otherRetailer)));
    }

    @Test
    void rejectsExpiredOwnershipInsideTransaction() {
        Long retailerId = eligibleRetailer();
        Long runId = acquire(retailerId);

        expire(runId);

        assertThrows(CollectionOwnershipException.class,
                () -> transaction().executeWithoutResult(status ->
                        ownership.requireOwnership(
                                runId, retailerId)));
    }

    @Test
    void ownershipFencingRequiresExistingTransaction() {
        Long retailerId = eligibleRetailer();
        Long runId = acquire(retailerId);

        assertThrows(IllegalTransactionStateException.class,
                () -> ownership.requireOwnership(
                        runId, retailerId));
    }

    @Test
    void fencingHoldsRunLockUntilTransactionCompletes()
            throws Exception {

        Long retailerId = eligibleRetailer();
        Long runId = acquire(retailerId);

        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch competing = new CountDownLatch(1);

        try (ExecutorService executor =
                     Executors.newFixedThreadPool(2)) {

            try {
                Future<?> holder = executor.submit(() ->
                        transaction().executeWithoutResult(status -> {
                            ownership.requireOwnership(
                                    runId, retailerId);

                            locked.countDown();

                            try {
                                if (!release.await(
                                        15, TimeUnit.SECONDS)) {
                                    throw new IllegalStateException(
                                            "Lock release timed out");
                                }
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                throw new IllegalStateException(e);
                            }
                        }));

                assertTrue(locked.await(10, TimeUnit.SECONDS));

                Future<Boolean> recovery = executor.submit(() -> {
                    competing.countDown();
                    return ownership.recoverExpiredRun(runId);
                });

                assertTrue(competing.await(10, TimeUnit.SECONDS));

                assertThrows(TimeoutException.class,
                        () -> recovery.get(
                                500, TimeUnit.MILLISECONDS));

                release.countDown();

                holder.get(10, TimeUnit.SECONDS);

                // The run still has a valid lease, so recovery
                // must return false after obtaining the lock.
                assertFalse(recovery.get(10, TimeUnit.SECONDS));

                assertEquals(CollectionStatus.RUNNING,
                        run(runId).getStatus());

            } finally {
                release.countDown();
            }
        }
    }

    @Test
    void concurrentExpiredTakeoverHasExactlyOneWinner()
            throws Exception {

        Long retailerId = eligibleRetailer();
        Long original = acquire(retailerId);

        expire(original);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try (ExecutorService executor =
                     Executors.newFixedThreadPool(2)) {

            java.util.concurrent.Callable<Boolean> attempt = () -> {
                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException(
                            "Concurrent start timed out");
                }

                try {
                    acquire(retailerId);
                    return true;
                } catch (CollectionOwnershipException expected) {
                    return false;
                }
            };

            Future<Boolean> first = executor.submit(attempt);
            Future<Boolean> second = executor.submit(attempt);

            boolean bothReady = ready.await(10, TimeUnit.SECONDS);
            start.countDown();

            assertTrue(bothReady);

            assertNotEquals(
                    first.get(15, TimeUnit.SECONDS),
                    second.get(15, TimeUnit.SECONDS));

            assertEquals(CollectionStatus.FAILED,
                    run(original).getStatus());

            assertEquals(1, runningCount(retailerId));

            Integer total = jdbc.queryForObject("""
                    SELECT count(*)
                    FROM collection_runs
                    WHERE retailer_id = ?
                    """, Integer.class, retailerId);

            assertEquals(2, total);
        }
    }

    @Test
    void supersededWorkerCannotRenewLease() {
        Long retailerId = eligibleRetailer();
        Long original = acquire(retailerId);

        expire(original);

        Long replacement = acquire(retailerId);

        Instant replacementExpiry =
                run(replacement).getLeaseExpiresAt();

        assertThrows(CollectionOwnershipException.class,
                () -> ownership.renewLease(original));

        assertEquals(CollectionStatus.FAILED,
                run(original).getStatus());

        assertEquals(replacementExpiry,
                run(replacement).getLeaseExpiresAt());
    }

    @Test
    void rollbackReleasesOwnershipFencingLock()
            throws Exception {

        Long retailerId = eligibleRetailer();
        Long runId = acquire(retailerId);

        transaction().executeWithoutResult(status -> {
            ownership.requireOwnership(runId, retailerId);

            jdbc.update("""
                    UPDATE collection_runs
                    SET products_discovered = 99
                    WHERE id = ?
                    """, runId);

            status.setRollbackOnly();
        });

        assertEquals(0,
                run(runId).getProductsDiscovered());

        try (ExecutorService executor =
                     Executors.newSingleThreadExecutor()) {

            Future<Instant> renewal = executor.submit(
                    () -> ownership.renewLease(runId));

            assertNotNull(
                    renewal.get(10, TimeUnit.SECONDS));
        }

        assertEquals(CollectionStatus.RUNNING,
                run(runId).getStatus());
    }

    @Test
    void renewalNeverShortensExistingLease() {
        Long runId = acquire(eligibleRetailer());

        jdbc.update("""
                UPDATE collection_runs
                SET lease_expires_at =
                    clock_timestamp() + interval '10 minutes'
                WHERE id = ?
                """, runId);

        Instant originalExpiry =
                run(runId).getLeaseExpiresAt();

        assertEquals(originalExpiry,
                ownership.renewLease(runId));

        assertEquals(originalExpiry,
                run(runId).getLeaseExpiresAt());
    }
}
