package ee.hinnaradar.backend;

import ee.hinnaradar.backend.collection.CollectionOwnershipException;
import ee.hinnaradar.backend.collection.CollectionOwnershipService;
import ee.hinnaradar.backend.collection.ingestion.*;
import ee.hinnaradar.backend.persistence.entity.Retailer;
import ee.hinnaradar.backend.persistence.enums.*;
import ee.hinnaradar.backend.persistence.repository.RetailerRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Testcontainers
class CollectionIngestionTests {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres =
            new PostgreSQLContainer("postgres:18");

    @Autowired
    private CollectionIngestionService ingestion;

    @Autowired
    private CollectionOwnershipService ownership;

    @Autowired
    private RetailerRepository retailers;

    @Autowired
    private JdbcTemplate jdbc;

    private Long retailer() {
        Retailer retailer = Retailer.create(
                "Test retailer",
                UUID.randomUUID().toString(),
                "https://example.com");

        retailer.setCollectionEnabled(true);

        return retailers.saveAndFlush(retailer).getId();
    }

    private Long acquire(Long retailerId) {
        return ownership.acquire(
                retailerId,
                CollectionTriggerType.MANUAL);
    }

    private Long nextRun(Long retailerId, Long previousRun) {
        ownership.complete(
                previousRun,
                CollectionStatus.SUCCESS,
                null);

        return acquire(retailerId);
    }

    private CollectedPriceState price(String amount) {
        return new CollectedPriceState(
                true,
                PriceBasis.PACKAGE,
                BigDecimal.ONE,
                QuantityUnit.L,
                1,
                new BigDecimal(amount),
                null,
                null,
                new BigDecimal(amount),
                QuantityUnit.L,
                null,
                AvailabilityStatus.IN_STOCK,
                null,
                null,
                null);
    }

    private CollectedProduct product(
            String externalId,
            String name,
            String brand,
            CollectedPriceState state) {

        return new CollectedProduct(
                externalId,
                name,
                null,
                brand,
                null,
                "1 L",
                null,
                null,
                null,
                state);
    }

    private CollectedProduct milk(String amount) {
        return product(
                "milk-1",
                "Milk 1 L",
                "Test brand",
                price(amount));
    }

    private long listingCount(Long retailerId) {
        return jdbc.queryForObject(
                """
                SELECT count(*)
                FROM retailer_products
                WHERE retailer_id = ?
                """,
                Long.class,
                retailerId);
    }

    private long observationCount(Long listingId) {
        return jdbc.queryForObject(
                """
                SELECT count(*)
                FROM price_observations
                WHERE retailer_product_id = ?
                """,
                Long.class,
                listingId);
    }

    private long retailerObservationCount(Long retailerId) {
        return jdbc.queryForObject(
                """
                SELECT count(*)
                FROM price_observations
                WHERE retailer_id = ?
                """,
                Long.class,
                retailerId);
    }

    private String listingName(Long listingId) {
        return jdbc.queryForObject(
                """
                SELECT original_name
                FROM retailer_products
                WHERE id = ?
                """,
                String.class,
                listingId);
    }

    private Long verificationRun(Long observationId) {
        return jdbc.queryForObject(
                """
                SELECT last_verified_collection_run_id
                FROM price_observations
                WHERE id = ?
                """,
                Long.class,
                observationId);
    }

    private OffsetDateTime verifiedAt(Long observationId) {
        return jdbc.queryForObject(
                """
                SELECT last_verified_at
                FROM price_observations
                WHERE id = ?
                """,
                (rs, row) -> rs.getObject(
                        1, OffsetDateTime.class),
                observationId);
    }

    private BigDecimal storedPrice(Long observationId) {
        return jdbc.queryForObject(
                """
                SELECT selling_price
                FROM price_observations
                WHERE id = ?
                """,
                BigDecimal.class,
                observationId);
    }

    private void assertCounters(
            Long runId,
            int discovered,
            int created,
            int updated,
            int observations,
            int errors) {

        int[] actual = jdbc.queryForObject(
                """
                SELECT products_discovered,
                       products_created,
                       products_updated,
                       observations_created,
                       error_count
                FROM collection_runs
                WHERE id = ?
                """,
                (rs, row) -> new int[] {
                        rs.getInt(1),
                        rs.getInt(2),
                        rs.getInt(3),
                        rs.getInt(4),
                        rs.getInt(5)
                },
                runId);

        assertArrayEquals(
                new int[] {
                        discovered,
                        created,
                        updated,
                        observations,
                        errors
                },
                actual);
    }

    private void expire(Long runId) {
        jdbc.update(
                """
                UPDATE collection_runs
                SET started_at = clock_timestamp()
                                     - interval '20 minutes',
                    last_heartbeat_at = clock_timestamp()
                                     - interval '10 minutes',
                    lease_expires_at = clock_timestamp()
                                     - interval '5 minutes'
                WHERE id = ?
                """,
                runId);
    }

    // ==========================================
    // LISTING PERSISTENCE
    // ==========================================

    @Test
    void createsNewListingAndInitialObservation() {
        Long retailerId = retailer();
        Long run = acquire(retailerId);

        IngestionResult result = ingestion.ingest(
                retailerId, run, milk("1.49"));

        assertTrue(result.productCreated());
        assertEquals(
                PriceObservationOutcome.CREATED,
                result.priceOutcome());

        assertNotNull(result.priceObservationId());
        assertEquals(1L, listingCount(retailerId));
        assertEquals(
                1L, observationCount(result.retailerProductId()));

        assertEquals(
                "Milk 1 L",
                listingName(result.retailerProductId()));

        assertCounters(run, 1, 1, 0, 1, 0);
    }

    @Test
    void updatesExistingListingWithoutDuplication() {
        Long retailerId = retailer();
        Long firstRun = acquire(retailerId);

        IngestionResult first = ingestion.ingest(
                retailerId, firstRun, milk("1.49"));

        Long secondRun = nextRun(retailerId, firstRun);

        IngestionResult second = ingestion.ingest(
                retailerId,
                secondRun,
                product(
                        "milk-1",
                        "Updated milk 1 L",
                        "Updated brand",
                        price("1.49")));

        assertFalse(second.productCreated());

        assertEquals(
                first.retailerProductId(),
                second.retailerProductId());

        assertEquals(
                "Updated milk 1 L",
                listingName(second.retailerProductId()));

        assertEquals(1L, listingCount(retailerId));
        assertCounters(secondRun, 1, 0, 1, 0, 0);
    }

    @Test
    void missingOptionalMetadataPreservesExistingValue() {
        Long retailerId = retailer();
        Long firstRun = acquire(retailerId);

        IngestionResult first = ingestion.ingest(
                retailerId, firstRun, milk("1.49"));

        Long secondRun = nextRun(retailerId, firstRun);

        ingestion.ingest(
                retailerId,
                secondRun,
                product(
                        "milk-1",
                        "Milk 1 L",
                        null,
                        price("1.49")));

        String brand = jdbc.queryForObject(
                """
                SELECT original_brand
                FROM retailer_products
                WHERE id = ?
                """,
                String.class,
                first.retailerProductId());

        assertEquals("Test brand", brand);
    }

    @Test
    void rediscoveredListingBecomesActiveAgain() {
        Long retailerId = retailer();
        Long firstRun = acquire(retailerId);

        IngestionResult first = ingestion.ingest(
                retailerId, firstRun, milk("1.49"));

        jdbc.update(
                """
                UPDATE retailer_products
                SET active = false
                WHERE id = ?
                """,
                first.retailerProductId());

        Long secondRun = nextRun(retailerId, firstRun);

        ingestion.ingest(
                retailerId, secondRun, milk("1.49"));

        Boolean active = jdbc.queryForObject(
                """
                SELECT active
                FROM retailer_products
                WHERE id = ?
                """,
                Boolean.class,
                first.retailerProductId());

        assertEquals(Boolean.TRUE, active);
    }

    // ==========================================
    // PRICE HISTORY
    // ==========================================

    @Test
    void unchangedPriceVerifiesExistingObservation() {
        Long retailerId = retailer();
        Long firstRun = acquire(retailerId);

        IngestionResult first = ingestion.ingest(
                retailerId, firstRun, milk("1.49"));

        OffsetDateTime before =
                verifiedAt(first.priceObservationId());

        Long secondRun = nextRun(retailerId, firstRun);

        IngestionResult second = ingestion.ingest(
                retailerId, secondRun, milk("1.49"));

        assertEquals(
                PriceObservationOutcome.VERIFIED,
                second.priceOutcome());

        assertEquals(
                first.priceObservationId(),
                second.priceObservationId());

        assertEquals(
                secondRun,
                verificationRun(first.priceObservationId()));

        assertFalse(
                verifiedAt(first.priceObservationId())
                        .isBefore(before));

        assertEquals(
                1L, observationCount(first.retailerProductId()));

        assertCounters(secondRun, 1, 0, 1, 0, 0);
    }

    @Test
    void changedPriceCreatesNewHistoricalObservation() {
        Long retailerId = retailer();
        Long firstRun = acquire(retailerId);

        IngestionResult first = ingestion.ingest(
                retailerId, firstRun, milk("1.49"));

        Long secondRun = nextRun(retailerId, firstRun);

        IngestionResult second = ingestion.ingest(
                retailerId, secondRun, milk("1.29"));

        assertEquals(
                PriceObservationOutcome.CREATED,
                second.priceOutcome());

        assertNotEquals(
                first.priceObservationId(),
                second.priceObservationId());

        assertEquals(
                2L, observationCount(first.retailerProductId()));

        assertEquals(
                0, storedPrice(first.priceObservationId())
                        .compareTo(new BigDecimal("1.49")));

        assertEquals(
                0, storedPrice(second.priceObservationId())
                        .compareTo(new BigDecimal("1.29")));

        assertEquals(
                firstRun,
                verificationRun(first.priceObservationId()));

        assertCounters(secondRun, 1, 0, 1, 1, 0);
    }

    @Test
    void decimalScaleDoesNotCreateNewObservation() {
        Long retailerId = retailer();
        Long firstRun = acquire(retailerId);

        IngestionResult first = ingestion.ingest(
                retailerId, firstRun, milk("1.49"));

        Long secondRun = nextRun(retailerId, firstRun);

        IngestionResult second = ingestion.ingest(
                retailerId, secondRun, milk("1.4900"));

        assertEquals(
                PriceObservationOutcome.VERIFIED,
                second.priceOutcome());

        assertEquals(
                first.priceObservationId(),
                second.priceObservationId());

        assertEquals(
                1L, observationCount(first.retailerProductId()));
    }

    @Test
    void incompletePriceDoesNotRefreshVerification() {
        Long retailerId = retailer();
        Long firstRun = acquire(retailerId);

        IngestionResult first = ingestion.ingest(
                retailerId, firstRun, milk("1.49"));

        OffsetDateTime before =
                verifiedAt(first.priceObservationId());

        Long secondRun = nextRun(retailerId, firstRun);

        IngestionResult second = ingestion.ingest(
                retailerId,
                secondRun,
                product(
                        "milk-1",
                        "Milk 1 L",
                        null,
                        CollectedPriceState.incomplete()));

        assertEquals(
                PriceObservationOutcome.INCOMPLETE,
                second.priceOutcome());

        assertNull(second.priceObservationId());

        assertEquals(
                firstRun,
                verificationRun(first.priceObservationId()));

        assertEquals(
                before,
                verifiedAt(first.priceObservationId()));

        assertEquals(
                1L, observationCount(first.retailerProductId()));

        assertCounters(secondRun, 1, 0, 1, 0, 1);
    }

    @Test
    void incompleteFirstCollectionCreatesListingOnly() {
        Long retailerId = retailer();
        Long run = acquire(retailerId);

        IngestionResult result = ingestion.ingest(
                retailerId,
                run,
                product(
                        "milk-1",
                        "Milk 1 L",
                        null,
                        CollectedPriceState.incomplete()));

        assertTrue(result.productCreated());

        assertEquals(
                PriceObservationOutcome.INCOMPLETE,
                result.priceOutcome());

        assertEquals(1L, listingCount(retailerId));
        assertEquals(
                0L, observationCount(result.retailerProductId()));

        assertCounters(run, 1, 1, 0, 0, 1);
    }

    // ==========================================
    // DUPLICATE PROTECTION
    // ==========================================

    @Test
    void duplicateNewObservationDoesNotChangeCounters() {
        Long retailerId = retailer();
        Long run = acquire(retailerId);

        IngestionResult first = ingestion.ingest(
                retailerId, run, milk("1.49"));

        IngestionResult duplicate = ingestion.ingest(
                retailerId, run, milk("1.49"));

        assertEquals(
                PriceObservationOutcome.DUPLICATE,
                duplicate.priceOutcome());

        assertEquals(
                first.priceObservationId(),
                duplicate.priceObservationId());

        assertEquals(
                1L, observationCount(first.retailerProductId()));

        assertCounters(run, 1, 1, 0, 1, 0);
    }

    @Test
    void duplicateVerificationDoesNotChangeCounters() {
        Long retailerId = retailer();
        Long firstRun = acquire(retailerId);

        ingestion.ingest(
                retailerId, firstRun, milk("1.49"));

        Long secondRun = nextRun(retailerId, firstRun);

        IngestionResult verified = ingestion.ingest(
                retailerId, secondRun, milk("1.49"));

        IngestionResult duplicate = ingestion.ingest(
                retailerId, secondRun, milk("1.49"));

        assertEquals(
                PriceObservationOutcome.VERIFIED,
                verified.priceOutcome());

        assertEquals(
                PriceObservationOutcome.DUPLICATE,
                duplicate.priceOutcome());

        assertCounters(secondRun, 1, 0, 1, 0, 0);
    }

    @Test
    void conflictingDuplicatePriceIsRejected() {
        Long retailerId = retailer();
        Long run = acquire(retailerId);

        IngestionResult first = ingestion.ingest(
                retailerId, run, milk("1.49"));

        assertThrows(
                IllegalArgumentException.class,
                () -> ingestion.ingest(
                        retailerId, run, milk("1.29")));

        assertEquals(
                1L, observationCount(first.retailerProductId()));

        assertEquals(
                0, storedPrice(first.priceObservationId())
                        .compareTo(new BigDecimal("1.49")));

        assertCounters(run, 1, 1, 0, 1, 0);
    }

    // ==========================================
    // OWNERSHIP PROTECTION
    // ==========================================

    @Test
    void expiredRunCannotIngest() {
        Long retailerId = retailer();
        Long run = acquire(retailerId);

        expire(run);

        assertThrows(
                CollectionOwnershipException.class,
                () -> ingestion.ingest(
                        retailerId, run, milk("1.49")));

        assertEquals(0L, listingCount(retailerId));
        assertCounters(run, 0, 0, 0, 0, 0);
    }

    @Test
    void supersededRunCannotIngest() {
        Long retailerId = retailer();
        Long oldRun = acquire(retailerId);

        expire(oldRun);

        Long newRun = acquire(retailerId);

        assertNotEquals(oldRun, newRun);

        assertThrows(
                CollectionOwnershipException.class,
                () -> ingestion.ingest(
                        retailerId, oldRun, milk("1.49")));

        assertEquals(0L, listingCount(retailerId));

        ingestion.ingest(
                retailerId, newRun, milk("1.49"));

        assertEquals(1L, listingCount(retailerId));
    }

    @Test
    void runCannotIngestForAnotherRetailer() {
        Long firstRetailer = retailer();
        Long secondRetailer = retailer();

        Long run = acquire(firstRetailer);

        assertThrows(
                CollectionOwnershipException.class,
                () -> ingestion.ingest(
                        secondRetailer, run, milk("1.49")));

        assertEquals(0L, listingCount(firstRetailer));
        assertEquals(0L, listingCount(secondRetailer));
    }

    // ==========================================
    // ATOMIC ROLLBACK
    // ==========================================

    @Test
    void counterOverflowRollsBackListingAndObservation() {
        Long retailerId = retailer();
        Long run = acquire(retailerId);

        jdbc.update(
                """
                UPDATE collection_runs
                SET products_discovered = ?
                WHERE id = ?
                """,
                Integer.MAX_VALUE,
                run);

        assertThrows(
                ArithmeticException.class,
                () -> ingestion.ingest(
                        retailerId, run, milk("1.49")));

        assertEquals(0L, listingCount(retailerId));
        assertEquals(
                0L, retailerObservationCount(retailerId));

        assertCounters(
                run, Integer.MAX_VALUE, 0, 0, 0, 0);
    }

    // ==========================================
    // RETAILER ISOLATION
    // ==========================================

    @Test
    void sameExternalIdentifierIsIsolatedByRetailer() {
        Long firstRetailer = retailer();
        Long secondRetailer = retailer();

        Long firstRun = acquire(firstRetailer);
        Long secondRun = acquire(secondRetailer);

        IngestionResult first = ingestion.ingest(
                firstRetailer, firstRun, milk("1.49"));

        IngestionResult second = ingestion.ingest(
                secondRetailer, secondRun, milk("1.29"));

        assertNotEquals(
                first.retailerProductId(),
                second.retailerProductId());

        assertEquals(1L, listingCount(firstRetailer));
        assertEquals(1L, listingCount(secondRetailer));

        assertCounters(firstRun, 1, 1, 0, 1, 0);
        assertCounters(secondRun, 1, 1, 0, 1, 0);
    }

    // ==========================================
    // CONCURRENT INGESTION
    // ==========================================

    @Test
    void concurrentDuplicateIngestionCreatesOneObservation()
            throws Exception {

        Long retailerId = retailer();
        Long run = acquire(retailerId);

        var executor = Executors.newFixedThreadPool(2);
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);

        try {
            var first = executor.submit(() -> {
                ready.countDown();
                assertTrue(start.await(10, TimeUnit.SECONDS));

                return ingestion.ingest(
                        retailerId, run, milk("1.49"));
            });

            var second = executor.submit(() -> {
                ready.countDown();
                assertTrue(start.await(10, TimeUnit.SECONDS));

                return ingestion.ingest(
                        retailerId, run, milk("1.49"));
            });

            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();

            IngestionResult a =
                    first.get(20, TimeUnit.SECONDS);

            IngestionResult b =
                    second.get(20, TimeUnit.SECONDS);

            assertEquals(
                    a.retailerProductId(),
                    b.retailerProductId());

            assertEquals(
                    a.priceObservationId(),
                    b.priceObservationId());

            assertNotEquals(
                    a.priceOutcome(),
                    b.priceOutcome());

            assertTrue(
                    a.priceOutcome()
                            == PriceObservationOutcome.CREATED
                    || b.priceOutcome()
                            == PriceObservationOutcome.CREATED);

            assertTrue(
                    a.priceOutcome()
                            == PriceObservationOutcome.DUPLICATE
                    || b.priceOutcome()
                            == PriceObservationOutcome.DUPLICATE);

            assertEquals(1L, listingCount(retailerId));
            assertEquals(
                    1L, observationCount(a.retailerProductId()));

            assertCounters(run, 1, 1, 0, 1, 0);

        } finally {
            start.countDown();
            executor.shutdownNow();
            executor.awaitTermination(
                    10, TimeUnit.SECONDS);
        }
    }

    @Test
    void concurrentDistinctProductsDoNotLoseCounters()
            throws Exception {

        Long retailerId = retailer();
        Long run = acquire(retailerId);

        var executor = Executors.newFixedThreadPool(2);
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);

        try {
            var first = executor.submit(() -> {
                ready.countDown();
                assertTrue(start.await(10, TimeUnit.SECONDS));

                return ingestion.ingest(
                        retailerId, run, milk("1.49"));
            });

            var second = executor.submit(() -> {
                ready.countDown();
                assertTrue(start.await(10, TimeUnit.SECONDS));

                return ingestion.ingest(
                        retailerId,
                        run,
                        product(
                                "milk-2",
                                "Other milk",
                                null,
                                price("1.29")));
            });

            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();

            IngestionResult a =
                    first.get(20, TimeUnit.SECONDS);

            IngestionResult b =
                    second.get(20, TimeUnit.SECONDS);

            assertNotEquals(
                    a.retailerProductId(),
                    b.retailerProductId());

            assertEquals(
                    PriceObservationOutcome.CREATED,
                    a.priceOutcome());

            assertEquals(
                    PriceObservationOutcome.CREATED,
                    b.priceOutcome());

            assertEquals(2L, listingCount(retailerId));
            assertEquals(
                    2L, retailerObservationCount(retailerId));

            assertCounters(run, 2, 2, 0, 2, 0);

        } finally {
            start.countDown();
            executor.shutdownNow();
            executor.awaitTermination(
                    10, TimeUnit.SECONDS);
        }
    }

    // ==========================================
    // FINAL INGESTION HARDENING
    // ==========================================

    @Test
    void repeatedIncompleteSubmissionDoesNotInflateCounters() {
        Long retailerId = retailer();
        Long run = acquire(retailerId);

        CollectedProduct incomplete = product(
                "milk-1",
                "Milk 1 L",
                null,
                CollectedPriceState.incomplete());

        IngestionResult first = ingestion.ingest(
                retailerId, run, incomplete);

        IngestionResult second = ingestion.ingest(
                retailerId, run, incomplete);

        assertEquals(
                PriceObservationOutcome.INCOMPLETE,
                first.priceOutcome());

        assertEquals(
                PriceObservationOutcome.DUPLICATE,
                second.priceOutcome());

        assertEquals(
                first.retailerProductId(),
                second.retailerProductId());

        assertNull(second.priceObservationId());
        assertEquals(1L, listingCount(retailerId));
        assertEquals(0L, retailerObservationCount(retailerId));

        assertCounters(run, 1, 1, 0, 0, 1);
    }

    @Test
    void completeSubmissionAfterIncompleteCountsListingOnce() {
        Long retailerId = retailer();
        Long run = acquire(retailerId);

        IngestionResult first = ingestion.ingest(
                retailerId,
                run,
                product(
                        "milk-1",
                        "Milk 1 L",
                        null,
                        CollectedPriceState.incomplete()));

        IngestionResult second = ingestion.ingest(
                retailerId, run, milk("1.49"));

        assertEquals(
                first.retailerProductId(),
                second.retailerProductId());

        assertEquals(
                PriceObservationOutcome.CREATED,
                second.priceOutcome());

        assertEquals(1L, listingCount(retailerId));
        assertEquals(1L, retailerObservationCount(retailerId));

        assertCounters(run, 1, 1, 0, 1, 1);
    }

    @Test
    void incompleteSubmissionAfterCompleteIsIgnored() {
        Long retailerId = retailer();
        Long run = acquire(retailerId);

        IngestionResult first = ingestion.ingest(
                retailerId, run, milk("1.49"));

        IngestionResult second = ingestion.ingest(
                retailerId,
                run,
                product(
                        "milk-1",
                        "Milk 1 L",
                        null,
                        CollectedPriceState.incomplete()));

        assertEquals(
                PriceObservationOutcome.DUPLICATE,
                second.priceOutcome());

        assertEquals(
                first.priceObservationId(),
                second.priceObservationId());

        assertCounters(run, 1, 1, 0, 1, 0);
    }

    @Test
    void availabilityChangeCreatesHistoricalObservation() {
        Long retailerId = retailer();
        Long firstRun = acquire(retailerId);

        IngestionResult first = ingestion.ingest(
                retailerId, firstRun, milk("1.49"));

        Long secondRun = nextRun(retailerId, firstRun);

        CollectedPriceState unavailable =
                new CollectedPriceState(
                        true,
                        PriceBasis.PACKAGE,
                        BigDecimal.ONE,
                        QuantityUnit.L,
                        1,
                        new BigDecimal("1.49"),
                        null,
                        null,
                        new BigDecimal("1.49"),
                        QuantityUnit.L,
                        null,
                        AvailabilityStatus.OUT_OF_STOCK,
                        null,
                        null,
                        null);

        IngestionResult second = ingestion.ingest(
                retailerId,
                secondRun,
                product(
                        "milk-1",
                        "Milk 1 L",
                        null,
                        unavailable));

        assertEquals(
                PriceObservationOutcome.CREATED,
                second.priceOutcome());

        assertEquals(
                2L, observationCount(first.retailerProductId()));

        String originalAvailability = jdbc.queryForObject(
                """
                SELECT availability_status
                FROM price_observations
                WHERE id = ?
                """,
                String.class,
                first.priceObservationId());

        assertEquals("IN_STOCK", originalAvailability);
    }

    @Test
    void promotionAndDepositChangesCreateObservation() {
        Long retailerId = retailer();
        Long firstRun = acquire(retailerId);

        IngestionResult first = ingestion.ingest(
                retailerId, firstRun, milk("1.49"));

        Long secondRun = nextRun(retailerId, firstRun);

        CollectedPriceState promoted =
                new CollectedPriceState(
                        true,
                        PriceBasis.PACKAGE,
                        BigDecimal.ONE,
                        QuantityUnit.L,
                        1,
                        new BigDecimal("1.49"),
                        new BigDecimal("1.99"),
                        null,
                        new BigDecimal("1.49"),
                        QuantityUnit.L,
                        new BigDecimal("0.10"),
                        AvailabilityStatus.IN_STOCK,
                        "Special offer",
                        null,
                        null);

        IngestionResult second = ingestion.ingest(
                retailerId,
                secondRun,
                product(
                        "milk-1",
                        "Milk 1 L",
                        null,
                        promoted));

        assertEquals(
                PriceObservationOutcome.CREATED,
                second.priceOutcome());

        assertEquals(
                2L, observationCount(first.retailerProductId()));

        assertNotEquals(
                first.priceObservationId(),
                second.priceObservationId());
    }

    @Test
    void verificationPreservesOriginalObservationTimestamp() {
        Long retailerId = retailer();
        Long firstRun = acquire(retailerId);

        IngestionResult first = ingestion.ingest(
                retailerId, firstRun, milk("1.49"));

        String sql = """
                SELECT observed_at
                FROM price_observations
                WHERE id = ?
                """;

        OffsetDateTime original = jdbc.queryForObject(
                sql,
                (rs, row) -> rs.getObject(
                        1, OffsetDateTime.class),
                first.priceObservationId());

        Long secondRun = nextRun(retailerId, firstRun);

        ingestion.ingest(
                retailerId, secondRun, milk("1.49"));

        OffsetDateTime after = jdbc.queryForObject(
                sql,
                (rs, row) -> rs.getObject(
                        1, OffsetDateTime.class),
                first.priceObservationId());

        assertEquals(original, after);

        Long originalRun = jdbc.queryForObject(
                """
                SELECT collection_run_id
                FROM price_observations
                WHERE id = ?
                """,
                Long.class,
                first.priceObservationId());

        assertEquals(firstRun, originalRun);

        assertEquals(
                secondRun,
                verificationRun(first.priceObservationId()));
    }

    @Test
    void ingestionPreservesCanonicalProductAssociation() {
        Long retailerId = retailer();
        Long firstRun = acquire(retailerId);

        IngestionResult first = ingestion.ingest(
                retailerId, firstRun, milk("1.49"));

        Long canonicalProductId = jdbc.queryForObject(
                """
                INSERT INTO products (
                    name,
                    normalized_name,
                    quantity,
                    quantity_unit,
                    pack_count,
                    variable_weight,
                    active
                )
                VALUES (
                    'Canonical milk',
                    'canonical milk',
                    1,
                    'L',
                    1,
                    false,
                    true
                )
                RETURNING id
                """,
                Long.class);

        jdbc.update(
                """
                UPDATE retailer_products
                SET product_id = ?,
                    matching_status = 'MATCHED',
                    matching_method = 'MANUAL',
                    matching_confidence = 1.0000
                WHERE id = ?
                """,
                canonicalProductId,
                first.retailerProductId());

        Long secondRun = nextRun(retailerId, firstRun);

        IngestionResult second = ingestion.ingest(
                retailerId,
                secondRun,
                product(
                        "milk-1",
                        "Updated milk",
                        null,
                        price("1.49")));

        Long associatedProductId = jdbc.queryForObject(
                """
                SELECT product_id
                FROM retailer_products
                WHERE id = ?
                """,
                Long.class,
                first.retailerProductId());

        assertEquals(
                canonicalProductId,
                associatedProductId);

        String matchingStatus = jdbc.queryForObject(
                """
                SELECT matching_status
                FROM retailer_products
                WHERE id = ?
                """,
                String.class,
                first.retailerProductId());

        assertEquals("MATCHED", matchingStatus);

        String matchingMethod = jdbc.queryForObject(
                """
                SELECT matching_method
                FROM retailer_products
                WHERE id = ?
                """,
                String.class,
                first.retailerProductId());

        assertEquals("MANUAL", matchingMethod);

        assertEquals(
                PriceObservationOutcome.CREATED,
                second.priceOutcome());

        Long historicalProductId = jdbc.queryForObject(
                """
                SELECT product_id_at_observation
                FROM price_observations
                WHERE id = ?
                """,
                Long.class,
                first.priceObservationId());

        assertNull(historicalProductId);

        Long newSnapshotProductId = jdbc.queryForObject(
                """
                SELECT product_id_at_observation
                FROM price_observations
                WHERE id = ?
                """,
                Long.class,
                second.priceObservationId());

        assertEquals(
                canonicalProductId,
                newSnapshotProductId);
    }
}
