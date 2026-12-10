package ee.hinnaradar.backend.collection.execution;

import ee.hinnaradar.backend.collection.CollectionOwnershipException;
import ee.hinnaradar.backend.collection.CollectionOwnershipService;
import ee.hinnaradar.backend.collection.DatabaseClock;
import ee.hinnaradar.backend.collection.ingestion.CollectedProduct;
import ee.hinnaradar.backend.collection.ingestion.CollectionIngestionService;
import ee.hinnaradar.backend.collection.ingestion.IngestionResult;
import ee.hinnaradar.backend.collection.ingestion.PriceObservationOutcome;
import ee.hinnaradar.backend.persistence.entity.CollectionRun;
import ee.hinnaradar.backend.persistence.entity.Retailer;
import ee.hinnaradar.backend.persistence.enums.CollectionStatus;
import ee.hinnaradar.backend.persistence.enums.CollectionTriggerType;
import ee.hinnaradar.backend.persistence.repository.CollectionRunRepository;
import ee.hinnaradar.backend.persistence.repository.RetailerRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CollectionExecutionTests {

    private static final Long RETAILER_ID = 1L;
    private static final Long RUN_ID = 10L;

    private RetailerRepository retailers;
    private CollectionRunRepository runs;
    private CollectionOwnershipService ownership;
    private CollectionIngestionService ingestion;
    private CollectionHeartbeatService heartbeats;

    private Retailer retailer;
    private CollectionRun run;
    private Instant startedAt;

    @BeforeEach
    void setUp() {

        retailers = mock(RetailerRepository.class);
        runs = mock(CollectionRunRepository.class);
        ownership = mock(CollectionOwnershipService.class);
        ingestion = mock(CollectionIngestionService.class);

        heartbeats = new CollectionHeartbeatService(
                ownership, 60, 300);

        retailer = Retailer.create(
                "Test retailer",
                "test",
                "https://example.com");

        retailer.setCollectionEnabled(true);

        startedAt = Instant.parse("2026-01-01T10:00:00Z");

        run = CollectionRun.start(
                retailer,
                CollectionTriggerType.MANUAL,
                startedAt,
                startedAt.plusSeconds(300));

        when(retailers.findById(RETAILER_ID))
                .thenReturn(Optional.of(retailer));

        when(runs.findById(RUN_ID))
                .thenReturn(Optional.of(run));

        when(ownership.acquire(
                RETAILER_ID,
                CollectionTriggerType.MANUAL))
                .thenReturn(RUN_ID);

        doAnswer(invocation -> {

            run.complete(
                    invocation.getArgument(1),
                    startedAt.plusSeconds(10),
                    invocation.getArgument(2));

            return null;

        }).when(ownership).complete(
                eq(RUN_ID),
                any(CollectionStatus.class),
                nullable(String.class));

        doAnswer(invocation -> {

            run.updateCounters(
                    invocation.getArgument(1),
                    invocation.getArgument(2),
                    invocation.getArgument(3),
                    invocation.getArgument(4),
                    invocation.getArgument(5),
                    startedAt.plusSeconds(5));

            return null;

        }).when(ownership).updateCounters(
                eq(RUN_ID),
                anyInt(),
                anyInt(),
                anyInt(),
                anyInt(),
                anyInt());
    }

    @FunctionalInterface
    private interface CollectionAction {

        void collect(
                CollectionContext context,
                CollectedProductSink sink) throws Exception;
    }

    private CollectionExecutionService service(
            CollectionAction action) {

        RetailerCollector collector = new RetailerCollector() {

            @Override
            public String retailerCode() {
                return "test";
            }

            @Override
            public void collect(
                    CollectionContext context,
                    CollectedProductSink sink) throws Exception {

                action.collect(context, sink);
            }
        };

        return serviceWithRegistry(
                new RetailerCollectorRegistry(
                        List.of(collector)));
    }

    private CollectionExecutionService serviceWithRegistry(
            RetailerCollectorRegistry registry) {

        return new CollectionExecutionService(
                retailers,
                runs,
                registry,
                ownership,
                ingestion,
                heartbeats);
    }

    private CollectionExecutionResult execute(
            CollectionExecutionService service) {

        return service.execute(
                RETAILER_ID,
                CollectionTriggerType.MANUAL);
    }

    private CollectedProduct product(String id) {

        return new CollectedProduct(
                id,
                "Test product",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null);
    }

    private void simulateIngestion(
            CollectedProduct product,
            PriceObservationOutcome outcome) {

        when(ingestion.ingest(
                RETAILER_ID, RUN_ID, product))
                .thenAnswer(invocation -> {

                    boolean created =
                            outcome != PriceObservationOutcome.DUPLICATE;

                    if (created) {

                        run.updateCounters(
                                run.getProductsDiscovered() + 1,
                                run.getProductsCreated() + 1,
                                run.getProductsUpdated(),
                                run.getObservationsCreated()
                                        + (outcome
                                        == PriceObservationOutcome.CREATED
                                        ? 1 : 0),
                                run.getErrorCount()
                                        + (outcome
                                        == PriceObservationOutcome.INCOMPLETE
                                        ? 1 : 0),
                                startedAt.plusSeconds(2));
                    }

                    return new IngestionResult(
                            100L,
                            created,
                            outcome,
                            outcome == PriceObservationOutcome.INCOMPLETE
                                    ? null : 200L);
                });
    }

    @Test
    void successfulCollection() {

        CollectedProduct product = product("p1");

        simulateIngestion(
                product, PriceObservationOutcome.CREATED);

        CollectionExecutionResult result = execute(
                service((context, sink) ->
                        sink.accept(product)));

        assertEquals(CollectionStatus.SUCCESS, result.status());
        assertEquals(1, result.productsDiscovered());
        assertEquals(1, result.productsCreated());
        assertEquals(1, result.observationsCreated());
        assertEquals(0, result.errorCount());
        assertNull(result.errorMessage());

        verify(ownership).complete(
                RUN_ID, CollectionStatus.SUCCESS, null);
    }

    @Test
    void verifiedExistingPriceCountsAsSuccess() {

        CollectedProduct product = product("p1");

        simulateIngestion(
                product, PriceObservationOutcome.VERIFIED);

        CollectionExecutionResult result = execute(
                service((context, sink) ->
                        sink.accept(product)));

        assertEquals(CollectionStatus.SUCCESS, result.status());
        assertEquals(0, result.observationsCreated());
    }

    @Test
    void passesCorrectExecutionContext() {

        execute(service((context, sink) -> {

            assertEquals(RETAILER_ID, context.retailerId());
            assertEquals(RUN_ID, context.runId());
            assertEquals("test", context.retailerCode());
            assertEquals(
                    "https://example.com", context.websiteUrl());
            assertEquals(
                    CollectionTriggerType.MANUAL,
                    context.triggerType());
        }));
    }

    @Test
    void incompletePriceProducesFailedCollection() {

        CollectedProduct product = product("p1");

        simulateIngestion(
                product, PriceObservationOutcome.INCOMPLETE);

        CollectionExecutionResult result = execute(
                service((context, sink) ->
                        sink.accept(product)));

        assertEquals(CollectionStatus.FAILED, result.status());
        assertEquals(1, result.errorCount());
        assertNotNull(result.errorMessage());
    }

    @Test
    void mixedPriceOutcomesProducePartialSuccess() {

        CollectedProduct valid = product("p1");
        CollectedProduct incomplete = product("p2");

        simulateIngestion(
                valid, PriceObservationOutcome.CREATED);

        simulateIngestion(
                incomplete, PriceObservationOutcome.INCOMPLETE);

        CollectionExecutionResult result = execute(
                service((context, sink) -> {

                    sink.accept(valid);
                    sink.accept(incomplete);
                }));

        assertEquals(
                CollectionStatus.PARTIAL_SUCCESS, result.status());

        assertEquals(2, result.productsDiscovered());
        assertEquals(1, result.observationsCreated());
        assertEquals(1, result.errorCount());
    }

    @Test
    void collectorFailureBeforeIngestionProducesFailedRun() {

        CollectionExecutionResult result = execute(
                service((context, sink) -> {

                    throw new java.io.IOException(
                            "Simulated network failure");
                }));

        assertEquals(CollectionStatus.FAILED, result.status());
        assertEquals(1, result.errorCount());
        assertTrue(result.errorMessage().contains("IOException"));
    }

    @Test
    void collectorFailureAfterIngestionProducesPartialSuccess() {

        CollectedProduct product = product("p1");

        simulateIngestion(
                product, PriceObservationOutcome.CREATED);

        CollectionExecutionResult result = execute(
                service((context, sink) -> {

                    sink.accept(product);

                    throw new java.io.IOException(
                            "Simulated network failure");
                }));

        assertEquals(
                CollectionStatus.PARTIAL_SUCCESS, result.status());

        assertEquals(1, result.observationsCreated());
        assertEquals(1, result.errorCount());
    }

    @Test
    void invalidProductDoesNotPreventLaterValidProduct() {

        CollectedProduct invalid = product("invalid");
        CollectedProduct valid = product("valid");

        when(ingestion.ingest(
                RETAILER_ID, RUN_ID, invalid))
                .thenThrow(new IllegalArgumentException(
                        "Invalid product"));

        simulateIngestion(
                valid, PriceObservationOutcome.CREATED);

        CollectionExecutionResult result = execute(
                service((context, sink) -> {

                    sink.accept(invalid);
                    sink.accept(valid);
                }));

        assertEquals(
                CollectionStatus.PARTIAL_SUCCESS, result.status());

        assertEquals(1, result.observationsCreated());
        assertEquals(1, result.errorCount());
    }

    @Test
    void emptyCollectionIsNotReportedAsSuccess() {

        CollectionExecutionResult result = execute(
                service((context, sink) -> {}));

        assertEquals(CollectionStatus.FAILED, result.status());
        assertNotNull(result.errorMessage());
    }

    @Test
    void rejectsMissingCollectorBeforeAcquiringOwnership() {

        CollectionExecutionService service =
                serviceWithRegistry(
                        new RetailerCollectorRegistry(List.of()));

        assertThrows(IllegalStateException.class,
                () -> execute(service));

        verifyNoInteractions(ownership, ingestion);
    }

    @Test
    void rejectsUnknownRetailerBeforeAcquiringOwnership() {

        when(retailers.findById(RETAILER_ID))
                .thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class,
                () -> execute(
                        service((context, sink) -> {})));

        verifyNoInteractions(ownership, ingestion);
    }

    @Test
    void rejectedAcquisitionDoesNotInvokeCollector() {

        when(ownership.acquire(
                RETAILER_ID,
                CollectionTriggerType.MANUAL))
                .thenThrow(new CollectionOwnershipException(
                        "Already running"));

        assertThrows(CollectionOwnershipException.class,
                () -> execute(
                        service((context, sink) ->
                                fail("Collector must not execute"))));

        verifyNoInteractions(ingestion);

        verify(ownership, never()).complete(
                anyLong(),
                any(CollectionStatus.class),
                nullable(String.class));
    }

    @Test
    void ownershipLossStopsCollectionWithoutFinalization() {

        CollectedProduct first = product("p1");
        CollectedProduct second = product("p2");

        when(ingestion.ingest(
                RETAILER_ID, RUN_ID, first))
                .thenThrow(new CollectionOwnershipException(
                        "Ownership lost"));

        assertThrows(CollectionOwnershipException.class,
                () -> execute(service((context, sink) -> {

                    sink.accept(first);
                    sink.accept(second);
                })));

        verify(ingestion, never()).ingest(
                RETAILER_ID, RUN_ID, second);

        verify(ownership, never()).complete(
                anyLong(),
                any(CollectionStatus.class),
                nullable(String.class));
    }

    @Test
    void ingestionCountersAreNotCountedTwice() {

        CollectedProduct product = product("p1");

        simulateIngestion(
                product, PriceObservationOutcome.CREATED);

        execute(service((context, sink) ->
                sink.accept(product)));

        verify(ownership, never()).updateCounters(
                anyLong(),
                anyInt(),
                anyInt(),
                anyInt(),
                anyInt(),
                anyInt());
    }

    @Test
    void duplicateDoesNotInflateCounters() {

        CollectedProduct product = product("p1");

        when(ingestion.ingest(
                RETAILER_ID, RUN_ID, product))
                .thenAnswer(invocation -> {

                    if (run.getProductsDiscovered() == 0) {

                        run.updateCounters(
                                1, 1, 0, 1, 0,
                                startedAt.plusSeconds(2));

                        return new IngestionResult(
                                100L, true,
                                PriceObservationOutcome.CREATED,
                                200L);
                    }

                    return new IngestionResult(
                            100L, false,
                            PriceObservationOutcome.DUPLICATE,
                            200L);
                });

        CollectionExecutionResult result = execute(
                service((context, sink) -> {

                    sink.accept(product);
                    sink.accept(product);
                }));

        assertEquals(CollectionStatus.SUCCESS, result.status());
        assertEquals(1, result.productsDiscovered());
        assertEquals(1, result.observationsCreated());
        assertEquals(0, result.errorCount());
    }

    @Test
    void heartbeatRejectsZeroInterval() {

        assertThrows(IllegalArgumentException.class,
                () -> new CollectionHeartbeatService(
                        ownership, 0, 300));
    }

    @Test
    void heartbeatRejectsIntervalEqualToLease() {

        assertThrows(IllegalArgumentException.class,
                () -> new CollectionHeartbeatService(
                        ownership, 300, 300));
    }

    @Test
    void heartbeatRejectsIntervalLongerThanLease() {

        assertThrows(IllegalArgumentException.class,
                () -> new CollectionHeartbeatService(
                        ownership, 301, 300));
    }

    @Test
    void heartbeatRenewsLeaseAutomatically() throws Exception {

        CountDownLatch renewed = new CountDownLatch(1);

        when(ownership.renewLease(RUN_ID))
                .thenAnswer(invocation -> {

                    renewed.countDown();

                    return startedAt.plusSeconds(300);
                });

        CollectionHeartbeatService service =
                new CollectionHeartbeatService(
                        ownership, 1, 300);

        try (var session = service.start(RUN_ID)) {

            assertTrue(renewed.await(5, TimeUnit.SECONDS));
            session.checkHealthy();
        }

        verify(ownership, atLeastOnce()).renewLease(RUN_ID);
    }

    @Test
    void heartbeatExposesOwnershipFailure() throws Exception {

        CountDownLatch attempted = new CountDownLatch(1);

        when(ownership.renewLease(RUN_ID))
                .thenAnswer(invocation -> {

                    attempted.countDown();

                    throw new CollectionOwnershipException(
                            "Lease expired");
                });

        CollectionHeartbeatService service =
                new CollectionHeartbeatService(
                        ownership, 1, 300);

        var session = service.start(RUN_ID);

        try {

            assertTrue(attempted.await(5, TimeUnit.SECONDS));

        } finally {
            session.close();
        }

        assertThrows(CollectionOwnershipException.class,
                session::checkHealthy);
    }

    @Test
    void closingHeartbeatStopsFutureRenewals() throws Exception {

        CountDownLatch renewed = new CountDownLatch(1);

        when(ownership.renewLease(RUN_ID))
                .thenAnswer(invocation -> {

                    renewed.countDown();

                    return startedAt.plusSeconds(300);
                });

        CollectionHeartbeatService service =
                new CollectionHeartbeatService(
                        ownership, 1, 300);

        try (var session = service.start(RUN_ID)) {

            assertTrue(renewed.await(5, TimeUnit.SECONDS));
        }

        int calls = (int) mockingDetails(ownership)
                .getInvocations()
                .stream()
                .filter(invocation ->
                        invocation.getMethod()
                                .getName().equals("renewLease"))
                .count();

        Thread.sleep(1200);

        verify(ownership, times(calls)).renewLease(RUN_ID);
    }


    @Test
    void unexpectedPersistenceFailurePropagates() {

        CollectedProduct first = product("p1");
        CollectedProduct second = product("p2");

        var failure =
                new org.springframework.dao.DataAccessResourceFailureException(
                        "Simulated database failure");

        when(ingestion.ingest(
                RETAILER_ID, RUN_ID, first))
                .thenThrow(failure);

        RuntimeException thrown = assertThrows(
                RuntimeException.class,
                () -> execute(service((context, sink) -> {

                    sink.accept(first);
                    sink.accept(second);
                })));

        Throwable cause = thrown;

        while (cause != null && cause != failure) {
            cause = cause.getCause();
        }

        assertSame(
                failure,
                cause,
                "Original infrastructure failure must be preserved");

        verify(ingestion, never()).ingest(
                RETAILER_ID, RUN_ID, second);
    }

    @Test
    void interruptedCollectionIsNotReportedAsSuccessful() {

        try {

            IllegalStateException thrown = assertThrows(
                    IllegalStateException.class,
                    () -> execute(service((context, sink) -> {

                        throw new InterruptedException(
                                "Simulated interruption");
                    })));

            assertEquals(
                    "Collection interrupted",
                    thrown.getMessage());

            assertInstanceOf(
                    InterruptedException.class,
                    thrown.getCause());

            assertTrue(
                    Thread.currentThread().isInterrupted(),
                    "Interrupt flag must be preserved");

        } finally {

            // Prevent the interrupt flag leaking into other tests.
            Thread.interrupted();
        }

        verify(ownership).complete(
                eq(RUN_ID),
                eq(CollectionStatus.FAILED),
                anyString());

        verify(ownership, never()).complete(
                eq(RUN_ID),
                eq(CollectionStatus.SUCCESS),
                nullable(String.class));

        verifyNoInteractions(ingestion);
    }

}
