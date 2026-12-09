package ee.hinnaradar.backend.persistence.entity;

import ee.hinnaradar.backend.persistence.enums.*;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class CollectionEntityTests {

    private static final Instant START =
            Instant.parse("2026-01-01T10:00:00Z");

    private static final Instant EXPIRY =
            START.plusSeconds(300);

    private Retailer retailer() {
        return Retailer.create(
                "Rimi", "RIMI", "https://www.rimi.ee");
    }

    private RetailerProduct listing() {
        return RetailerProduct.create(
                retailer(), "12345", "Milk 1 L", START);
    }

    private CollectionRun run() {
        return CollectionRun.start(
                retailer(),
                CollectionTriggerType.MANUAL,
                START,
                EXPIRY);
    }

    @Test
    void listingFactoryInitializesRequiredFieldsAndDefaults() {
        RetailerProduct listing = listing();

        assertNotNull(listing.getRetailer());
        assertEquals("12345", listing.getExternalProductId());
        assertEquals("Milk 1 L", listing.getOriginalName());
        assertEquals(MatchingStatus.UNMATCHED,
                listing.getMatchingStatus());
        assertNull(listing.getProduct());
        assertTrue(listing.isActive());
        assertEquals(START, listing.getFirstSeenAt());
        assertEquals(START, listing.getLastSeenAt());
    }

    @Test
    void listingRejectsMissingRequiredFields() {
        assertThrows(IllegalArgumentException.class,
                () -> RetailerProduct.create(
                        null, "123", "Milk", START));

        assertThrows(IllegalArgumentException.class,
                () -> RetailerProduct.create(
                        retailer(), "", "Milk", START));

        assertThrows(IllegalArgumentException.class,
                () -> RetailerProduct.create(
                        retailer(), "123", " ", START));

        assertThrows(IllegalArgumentException.class,
                () -> RetailerProduct.create(
                        retailer(), "123", "Milk", null));
    }

    @Test
    void listingSupportsConfirmedProductMatching() {
        RetailerProduct listing = listing();
        Product product = Product.create("Milk", "milk");

        listing.updateMatching(
                MatchingStatus.MATCHED,
                product,
                "GTIN",
                BigDecimal.ONE);

        assertSame(product, listing.getProduct());
        assertEquals(MatchingStatus.MATCHED,
                listing.getMatchingStatus());
        assertEquals("GTIN", listing.getMatchingMethod());
        assertEquals(BigDecimal.ONE,
                listing.getMatchingConfidence());
    }

    @Test
    void listingRejectsInconsistentMatchingStates() {
        RetailerProduct listing = listing();
        Product product = Product.create("Milk", "milk");

        assertThrows(IllegalArgumentException.class,
                () -> listing.updateMatching(
                        MatchingStatus.MATCHED,
                        null, null, null));

        for (MatchingStatus status : MatchingStatus.values()) {
            if (status != MatchingStatus.MATCHED) {
                assertThrows(IllegalArgumentException.class,
                        () -> listing.updateMatching(
                                status, product, null, null));
            }
        }

        assertEquals(MatchingStatus.UNMATCHED,
                listing.getMatchingStatus());
        assertNull(listing.getProduct());
    }

    @Test
    void listingCanRemoveConfirmedProductMatch() {
        RetailerProduct listing = listing();

        listing.updateMatching(
                MatchingStatus.MATCHED,
                Product.create("Milk", "milk"),
                "GTIN",
                BigDecimal.ONE);

        listing.updateMatching(
                MatchingStatus.AMBIGUOUS,
                null, null, null);

        assertNull(listing.getProduct());
        assertNull(listing.getMatchingMethod());
        assertNull(listing.getMatchingConfidence());
        assertEquals(MatchingStatus.AMBIGUOUS,
                listing.getMatchingStatus());
    }

    @Test
    void listingRejectsInvalidMatchingConfidence() {
        RetailerProduct listing = listing();

        for (String value : new String[]{
                "-0.1", "1.1", "0.12345"}) {

            assertThrows(IllegalArgumentException.class,
                    () -> listing.updateMatching(
                            MatchingStatus.AMBIGUOUS,
                            null,
                            "NAME",
                            new BigDecimal(value)));
        }
    }

    @Test
    void listingMaintainsChronologicalSeenTimestamps() {
        RetailerProduct listing = listing();

        Instant later = START.plusSeconds(60);

        listing.markSeen(later);

        assertEquals(START, listing.getFirstSeenAt());
        assertEquals(later, listing.getLastSeenAt());

        assertThrows(IllegalArgumentException.class,
                () -> listing.markSeen(START));

        assertEquals(later, listing.getLastSeenAt());
    }

    @Test
    void collectionStartsWithRunningStatusAndZeroCounters() {
        CollectionRun run = run();

        assertEquals(CollectionStatus.RUNNING, run.getStatus());
        assertEquals(CollectionTriggerType.MANUAL,
                run.getTriggerType());
        assertEquals(START, run.getStartedAt());
        assertEquals(START, run.getLastHeartbeatAt());
        assertEquals(EXPIRY, run.getLeaseExpiresAt());
        assertNull(run.getFinishedAt());

        assertEquals(0, run.getProductsDiscovered());
        assertEquals(0, run.getProductsCreated());
        assertEquals(0, run.getProductsUpdated());
        assertEquals(0, run.getObservationsCreated());
        assertEquals(0, run.getErrorCount());
    }

    @Test
    void collectionRejectsInvalidInitialLease() {
        assertThrows(IllegalArgumentException.class,
                () -> CollectionRun.start(
                        retailer(),
                        CollectionTriggerType.MANUAL,
                        START, START));

        assertThrows(IllegalArgumentException.class,
                () -> CollectionRun.start(
                        retailer(),
                        CollectionTriggerType.MANUAL,
                        START, START.minusSeconds(1)));
    }

    @Test
    void collectionLeaseHasExclusiveExpirationBoundary() {
        CollectionRun run = run();

        assertTrue(run.hasActiveLease(START));
        assertTrue(run.hasActiveLease(EXPIRY.minusSeconds(1)));
        assertFalse(run.hasActiveLease(EXPIRY));

        assertEquals(CollectionStatus.RUNNING, run.getStatus());
    }

    @Test
    void collectionRenewsActiveLease() {
        CollectionRun run = run();

        Instant heartbeat = START.plusSeconds(60);
        Instant newExpiry = EXPIRY.plusSeconds(60);

        run.renewLease(heartbeat, newExpiry);

        assertEquals(heartbeat, run.getLastHeartbeatAt());
        assertEquals(newExpiry, run.getLeaseExpiresAt());
        assertTrue(run.hasActiveLease(EXPIRY));
    }

    @Test
    void collectionRejectsExpiredOrInvalidLeaseRenewal() {
        CollectionRun run = run();

        assertThrows(IllegalStateException.class,
                () -> run.renewLease(
                        EXPIRY, EXPIRY.plusSeconds(60)));

        assertThrows(IllegalArgumentException.class,
                () -> run.renewLease(
                        START.plusSeconds(60), EXPIRY));

        assertEquals(START, run.getLastHeartbeatAt());
        assertEquals(EXPIRY, run.getLeaseExpiresAt());
    }

    @Test
    void collectionUpdatesCountersDuringActiveLease() {
        CollectionRun run = run();

        run.updateCounters(100, 20, 80, 35, 2, START);

        assertEquals(100, run.getProductsDiscovered());
        assertEquals(20, run.getProductsCreated());
        assertEquals(80, run.getProductsUpdated());
        assertEquals(35, run.getObservationsCreated());
        assertEquals(2, run.getErrorCount());
    }

    @Test
    void collectionRejectsNegativeCountersAndExpiredWrites() {
        CollectionRun run = run();

        assertThrows(IllegalArgumentException.class,
                () -> run.updateCounters(
                        100, -1, 0, 0, 0, START));

        assertThrows(IllegalStateException.class,
                () -> run.updateCounters(
                        100, 0, 0, 0, 0, EXPIRY));

        assertEquals(0, run.getProductsDiscovered());
        assertEquals(0, run.getProductsCreated());
    }

    @Test
    void collectionSupportsAllTerminalStatuses() {
        for (CollectionStatus status : CollectionStatus.values()) {
            if (status == CollectionStatus.RUNNING) {
                continue;
            }

            CollectionRun run = run();
            Instant finished = START.plusSeconds(120);

            run.complete(status, finished, null);

            assertEquals(status, run.getStatus());
            assertEquals(finished, run.getFinishedAt());
            assertFalse(run.hasActiveLease(finished));
            assertEquals(START, run.getLastHeartbeatAt());
            assertEquals(EXPIRY, run.getLeaseExpiresAt());
        }
    }

    @Test
    void collectionRejectsInvalidCompletion() {
        CollectionRun run = run();

        assertThrows(IllegalArgumentException.class,
                () -> run.complete(
                        CollectionStatus.RUNNING, START, null));

        assertThrows(IllegalStateException.class,
                () -> run.complete(
                        CollectionStatus.SUCCESS, EXPIRY, null));

        assertEquals(CollectionStatus.RUNNING, run.getStatus());
        assertNull(run.getFinishedAt());
    }

    @Test
    void terminalCollectionCannotBeModified() {
        CollectionRun run = run();

        run.complete(CollectionStatus.SUCCESS, START, null);

        assertThrows(IllegalStateException.class,
                () -> run.complete(
                        CollectionStatus.FAILED, START, "Error"));

        assertThrows(IllegalStateException.class,
                () -> run.renewLease(
                        START, EXPIRY.plusSeconds(60)));

        assertThrows(IllegalStateException.class,
                () -> run.updateCounters(
                        10, 0, 0, 0, 0, START));
    }

    @Test
    void expiredCollectionCanBeRecoveredExplicitly() {
        CollectionRun run = run();

        assertThrows(IllegalStateException.class,
                () -> run.failExpiredLease(
                        START, "Lease expired"));

        run.failExpiredLease(EXPIRY, "Lease expired");

        assertEquals(CollectionStatus.FAILED, run.getStatus());
        assertEquals(EXPIRY, run.getFinishedAt());
        assertEquals("Lease expired", run.getErrorMessage());
        assertEquals(START, run.getLastHeartbeatAt());
        assertEquals(EXPIRY, run.getLeaseExpiresAt());
    }
}
