package ee.hinnaradar.backend;

import ee.hinnaradar.backend.collection.CollectionOwnershipException;
import ee.hinnaradar.backend.collection.CollectionOwnershipService;
import ee.hinnaradar.backend.collection.execution.CollectionContext;
import ee.hinnaradar.backend.collection.execution.CollectionExecutionResult;
import ee.hinnaradar.backend.collection.execution.CollectionExecutionService;
import ee.hinnaradar.backend.collection.execution.CollectedProductSink;
import ee.hinnaradar.backend.collection.execution.RetailerCollector;
import ee.hinnaradar.backend.collection.ingestion.CollectedProduct;
import ee.hinnaradar.backend.persistence.entity.Retailer;
import ee.hinnaradar.backend.persistence.enums.CollectionStatus;
import ee.hinnaradar.backend.persistence.enums.CollectionTriggerType;
import ee.hinnaradar.backend.persistence.repository.CollectionRunRepository;
import ee.hinnaradar.backend.persistence.repository.RetailerRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Testcontainers
@Import(CollectionExecutionIntegrationTests.CollectorConfiguration.class)
class CollectionExecutionIntegrationTests {

    private static final String CODE = "framework-test";

    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres =
            new PostgreSQLContainer("postgres:18");

    @Autowired
    private CollectionExecutionService execution;

    @Autowired
    private CollectionOwnershipService ownership;

    @Autowired
    private RetailerRepository retailers;

    @Autowired
    private CollectionRunRepository runs;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private SimulatedCollector collector;

    private Long retailerId;

    @BeforeEach
    void setUp() {

        collector.action = (context, sink) -> {};

        retailerId = retailers.findByCode(CODE)
                .map(Retailer::getId)
                .orElseGet(() -> createRetailer(CODE));
    }

    private Long createRetailer(String code) {

        Retailer retailer = Retailer.create(
                "Framework integration retailer",
                code,
                "https://example.com");

        retailer.setCollectionEnabled(true);

        return retailers.saveAndFlush(retailer).getId();
    }

    private CollectionExecutionResult execute() {

        return execution.execute(
                retailerId,
                CollectionTriggerType.MANUAL);
    }

    private CollectedProduct incompleteProduct() {

        return new CollectedProduct(
                UUID.randomUUID().toString(),
                "Integration test product",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null);
    }

    @Test
    void collectorExecutesOutsideDatabaseTransaction() {

        collector.action = (context, sink) -> {

            assertFalse(
                    TransactionSynchronizationManager
                            .isActualTransactionActive());

            assertEquals(retailerId, context.retailerId());

            assertEquals(
                    CollectionStatus.RUNNING,
                    runs.findById(context.runId())
                            .orElseThrow()
                            .getStatus());
        };

        CollectionExecutionResult result = execute();

        assertEquals(CollectionStatus.FAILED, result.status());
        assertNotNull(result.finishedAt());
    }

    @Test
    void emptyCollectionPersistsFailedTerminalState() {

        CollectionExecutionResult result = execute();

        var persisted = runs.findById(result.runId())
                .orElseThrow();

        assertEquals(
                CollectionStatus.FAILED,
                persisted.getStatus());

        assertNotNull(persisted.getFinishedAt());
        assertNotNull(persisted.getErrorMessage());
        assertEquals(0, persisted.getProductsDiscovered());
    }

    @Test
    void collectorExceptionPersistsFailureAndErrorCounter() {

        collector.action = (context, sink) -> {

            throw new java.io.IOException(
                    "Simulated retailer failure");
        };

        CollectionExecutionResult result = execute();

        assertEquals(CollectionStatus.FAILED, result.status());
        assertEquals(1, result.errorCount());

        var persisted = runs.findById(result.runId())
                .orElseThrow();

        assertEquals(1, persisted.getErrorCount());
        assertTrue(
                persisted.getErrorMessage()
                        .contains("IOException"));
    }

    @Test
    void incompleteProductIsPersistedThroughRealIngestion() {

        CollectedProduct product = incompleteProduct();

        collector.action = (context, sink) ->
                sink.accept(product);

        CollectionExecutionResult result = execute();

        assertEquals(CollectionStatus.FAILED, result.status());
        assertEquals(1, result.productsDiscovered());
        assertEquals(1, result.productsCreated());
        assertEquals(0, result.observationsCreated());
        assertEquals(1, result.errorCount());

        Long listings = jdbc.queryForObject(
                """
                SELECT count(*)
                FROM retailer_products
                WHERE retailer_id = ?
                AND external_product_id = ?
                """,
                Long.class,
                retailerId,
                product.externalProductId());

        assertEquals(1L, listings);
    }

    @Test
    void rejectsExecutionInsideExistingTransaction() {

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        assertThrows(
                IllegalTransactionStateException.class,
                () -> transaction.executeWithoutResult(
                        status -> execute()));
    }

    @Test
    void unsupportedRetailerDoesNotCreateCollectionRun() {

        Long unsupported = createRetailer(
                "unsupported-" + UUID.randomUUID());

        assertThrows(
                IllegalStateException.class,
                () -> execution.execute(
                        unsupported,
                        CollectionTriggerType.MANUAL));

        Long count = jdbc.queryForObject(
                """
                SELECT count(*)
                FROM collection_runs
                WHERE retailer_id = ?
                """,
                Long.class,
                unsupported);

        assertEquals(0L, count);
    }

    @Test
    void rejectsConcurrentOwnershipAcquisition() {

        Long runId = ownership.acquire(
                retailerId,
                CollectionTriggerType.MANUAL);

        try {
            assertThrows(
                    CollectionOwnershipException.class,
                    this::execute);

            assertEquals(
                    CollectionStatus.RUNNING,
                    runs.findById(runId)
                            .orElseThrow()
                            .getStatus());

        } finally {
            ownership.complete(
                    runId,
                    CollectionStatus.CANCELLED,
                    "Integration test cleanup");
        }
    }

    @Test
    void explicitlyRecoversExpiredRun() {

        Long runId = ownership.acquire(
                retailerId,
                CollectionTriggerType.MANUAL);

        expire(runId);

        assertTrue(execution.recoverExpiredRun(runId));
        assertFalse(execution.recoverExpiredRun(runId));

        var persisted = runs.findById(runId)
                .orElseThrow();

        assertEquals(
                CollectionStatus.FAILED,
                persisted.getStatus());

        assertNotNull(persisted.getFinishedAt());
    }

    @Test
    void activeRunIsNotRecovered() {

        Long runId = ownership.acquire(
                retailerId,
                CollectionTriggerType.MANUAL);

        try {
            assertFalse(execution.recoverExpiredRun(runId));

        } finally {
            ownership.complete(
                    runId,
                    CollectionStatus.CANCELLED,
                    "Integration test cleanup");
        }
    }

    @Test
    void expiredCollectorCannotPersistFurtherProducts() {

        collector.action = (context, sink) -> {

            expire(context.runId());

            sink.accept(incompleteProduct());
        };

        assertThrows(
                CollectionOwnershipException.class,
                this::execute);

        Long runId = jdbc.queryForObject(
                """
                SELECT id
                FROM collection_runs
                WHERE retailer_id = ?
                AND status = 'RUNNING'
                """,
                Long.class,
                retailerId);

        assertTrue(execution.recoverExpiredRun(runId));

        var persisted = runs.findById(runId)
                .orElseThrow();

        assertEquals(0, persisted.getProductsDiscovered());
        assertEquals(0, persisted.getProductsCreated());
        assertEquals(
                CollectionStatus.FAILED,
                persisted.getStatus());
    }

    @Test
    void completedRunAllowsSubsequentExecution() {

        CollectionExecutionResult first = execute();
        CollectionExecutionResult second = execute();

        assertNotEquals(first.runId(), second.runId());

        assertEquals(CollectionStatus.FAILED, first.status());
        assertEquals(CollectionStatus.FAILED, second.status());

        assertNotNull(first.finishedAt());
        assertNotNull(second.finishedAt());
    }

    private void expire(Long runId) {

        jdbc.update(
                """
                UPDATE collection_runs
                SET started_at =
                        clock_timestamp() - interval '20 minutes',
                    last_heartbeat_at =
                        clock_timestamp() - interval '10 minutes',
                    lease_expires_at =
                        clock_timestamp() - interval '1 minute'
                WHERE id = ?
                """,
                runId);
    }

    @FunctionalInterface
    interface CollectorAction {

        void collect(
                CollectionContext context,
                CollectedProductSink sink) throws Exception;
    }

    static class SimulatedCollector implements RetailerCollector {

        private volatile CollectorAction action =
                (context, sink) -> {};

        @Override
        public String retailerCode() {
            return CODE;
        }

        @Override
        public void collect(
                CollectionContext context,
                CollectedProductSink sink) throws Exception {

            action.collect(context, sink);
        }
    }

    @TestConfiguration
    static class CollectorConfiguration {

        @Bean
        SimulatedCollector simulatedCollector() {
            return new SimulatedCollector();
        }
    }


    private CollectedProduct completeProduct(
            String externalId, String amount) {

        var price = new ee.hinnaradar.backend.collection.ingestion.CollectedPriceState(
                true,
                ee.hinnaradar.backend.persistence.enums.PriceBasis.PACKAGE,
                java.math.BigDecimal.ONE,
                ee.hinnaradar.backend.persistence.enums.QuantityUnit.L,
                1,
                new java.math.BigDecimal(amount),
                null,
                null,
                new java.math.BigDecimal(amount),
                ee.hinnaradar.backend.persistence.enums.QuantityUnit.L,
                null,
                ee.hinnaradar.backend.persistence.enums.AvailabilityStatus.IN_STOCK,
                null,
                null,
                null);

        return new CollectedProduct(
                externalId,
                "Integration test milk 1 L",
                null,
                "Test brand",
                null,
                "1 L",
                null,
                null,
                null,
                price);
    }

    private long observationCount(String externalId) {

        return jdbc.queryForObject(
                """
                SELECT count(*)
                FROM price_observations po
                JOIN retailer_products rp
                    ON rp.id = po.retailer_product_id
                WHERE rp.retailer_id = ?
                AND rp.external_product_id = ?
                """,
                Long.class,
                retailerId,
                externalId);
    }

    @Test
    void completePriceIsPersistedSuccessfully() {

        String externalId = UUID.randomUUID().toString();

        collector.action = (context, sink) ->
                sink.accept(completeProduct(externalId, "1.49"));

        CollectionExecutionResult result = execute();

        assertEquals(CollectionStatus.SUCCESS, result.status());
        assertEquals(1, result.productsDiscovered());
        assertEquals(1, result.productsCreated());
        assertEquals(1, result.observationsCreated());
        assertEquals(0, result.errorCount());
        assertNull(result.errorMessage());

        assertEquals(1L, observationCount(externalId));

        var price = jdbc.queryForObject(
                """
                SELECT selling_price
                FROM price_observations
                WHERE collection_run_id = ?
                """,
                java.math.BigDecimal.class,
                result.runId());

        assertNotNull(price);
        assertEquals(
                0,
                new java.math.BigDecimal("1.49").compareTo(price));

        assertEquals(
                CollectionStatus.SUCCESS,
                runs.findById(result.runId())
                        .orElseThrow()
                        .getStatus());
    }

    @Test
    void unchangedPriceIsVerifiedWithoutNewObservation() {

        String externalId = UUID.randomUUID().toString();

        collector.action = (context, sink) ->
                sink.accept(completeProduct(externalId, "1.49"));

        CollectionExecutionResult first = execute();
        CollectionExecutionResult second = execute();

        assertEquals(CollectionStatus.SUCCESS, first.status());
        assertEquals(CollectionStatus.SUCCESS, second.status());

        assertEquals(1, first.observationsCreated());
        assertEquals(0, second.observationsCreated());
        assertEquals(0, second.errorCount());

        assertEquals(1L, observationCount(externalId));

        Long verifiedRun = jdbc.queryForObject(
                """
                SELECT last_verified_collection_run_id
                FROM price_observations
                WHERE collection_run_id = ?
                """,
                Long.class,
                first.runId());

        assertEquals(second.runId(), verifiedRun);
    }

    @Test
    void changedPriceCreatesHistoricalObservation() {

        String externalId = UUID.randomUUID().toString();

        collector.action = (context, sink) ->
                sink.accept(completeProduct(externalId, "1.49"));

        CollectionExecutionResult first = execute();

        collector.action = (context, sink) ->
                sink.accept(completeProduct(externalId, "1.79"));

        CollectionExecutionResult second = execute();

        assertEquals(CollectionStatus.SUCCESS, first.status());
        assertEquals(CollectionStatus.SUCCESS, second.status());

        assertEquals(1, first.observationsCreated());
        assertEquals(1, second.observationsCreated());
        assertEquals(2L, observationCount(externalId));

        var prices = jdbc.queryForList(
                """
                SELECT selling_price
                FROM price_observations
                WHERE collection_run_id IN (?, ?)
                ORDER BY selling_price
                """,
                java.math.BigDecimal.class,
                first.runId(),
                second.runId());

        assertEquals(2, prices.size());

        assertEquals(
                0,
                new java.math.BigDecimal("1.49")
                        .compareTo(prices.get(0)));

        assertEquals(
                0,
                new java.math.BigDecimal("1.79")
                        .compareTo(prices.get(1)));
    }

    @Test
    void automaticHeartbeatExtendsRealDatabaseLease()
            throws Exception {

        Long runId = ownership.acquire(
                retailerId,
                CollectionTriggerType.MANUAL);

        var initialExpiry = runs.findById(runId)
                .orElseThrow()
                .getLeaseExpiresAt();

        var heartbeatService =
                new ee.hinnaradar.backend.collection.execution.CollectionHeartbeatService(
                        ownership, 1, 300);

        try {

            try (var session = heartbeatService.start(runId)) {

                long deadline = System.nanoTime()
                        + java.util.concurrent.TimeUnit.SECONDS
                                .toNanos(10);

                boolean extended = false;

                while (System.nanoTime() < deadline) {

                    session.checkHealthy();

                    var currentExpiry = runs.findById(runId)
                            .orElseThrow()
                            .getLeaseExpiresAt();

                    if (currentExpiry.isAfter(initialExpiry)) {
                        extended = true;
                        break;
                    }

                    Thread.sleep(100);
                }

                assertTrue(
                        extended,
                        "Heartbeat did not extend the persisted lease");
            }

        } finally {

            ownership.complete(
                    runId,
                    CollectionStatus.CANCELLED,
                    "Integration test cleanup");
        }
    }

}
