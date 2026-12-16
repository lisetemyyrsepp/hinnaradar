package ee.hinnaradar.backend.collection;

import ee.hinnaradar.backend.persistence.entity.CollectionRun;
import ee.hinnaradar.backend.persistence.entity.Retailer;
import ee.hinnaradar.backend.persistence.enums.CollectionStatus;
import ee.hinnaradar.backend.persistence.enums.CollectionTriggerType;
import ee.hinnaradar.backend.persistence.repository.CollectionRunRepository;
import ee.hinnaradar.backend.persistence.repository.RetailerRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CollectionOwnershipService {

    private static final String EXPIRED_LEASE_REASON =
            "Collection lease expired before completion";

    private final RetailerRepository retailers;
    private final CollectionRunRepository runs;
    private final DatabaseClock databaseClock;
    private final EntityManager entityManager;
    private final Duration leaseDuration;

    public CollectionOwnershipService(
            RetailerRepository retailers,
            CollectionRunRepository runs,
            DatabaseClock databaseClock,
            EntityManager entityManager,
            @Value("${hinnaradar.collection.lease-duration-seconds:300}")
            long leaseDurationSeconds) {

        if (leaseDurationSeconds <= 0) {
            throw new IllegalArgumentException(
                    "Lease duration must be positive");
        }

        this.retailers = retailers;
        this.runs = runs;
        this.databaseClock = databaseClock;
        this.entityManager = entityManager;
        this.leaseDuration =
                Duration.ofSeconds(leaseDurationSeconds);
    }

    @Transactional(
            propagation = Propagation.REQUIRES_NEW,
            isolation = Isolation.READ_COMMITTED)
    public Long acquire(
            Long retailerId,
            CollectionTriggerType triggerType) {

        return acquireInternal(retailerId, triggerType, null);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public Long acquireDue(Long retailerId, String expectedCode) {
        return acquireInternal(retailerId, CollectionTriggerType.SCHEDULED,
                Objects.requireNonNull(expectedCode));
    }

    private Long acquireInternal(Long retailerId, CollectionTriggerType triggerType, String expectedCode) {
        Objects.requireNonNull(retailerId, "retailerId");
        Objects.requireNonNull(triggerType, "triggerType");

        Retailer retailer = retailers
                .findByIdForUpdate(retailerId)
                .orElseThrow(() ->
                        new CollectionOwnershipException(
                                "Retailer not found: " + retailerId));

        if (!retailer.isActive()
                || !retailer.isCollectionEnabled()) {
            throw new CollectionOwnershipException(
                    "Retailer is not enabled for collection: "
                            + retailerId);
        }

        Optional<CollectionRun> existing =
                runs.findRunningRunForUpdate(retailerId);

        Instant now = databaseClock.now();

        if (expectedCode != null) {
            if (!expectedCode.equals(retailer.getCode()) ||
                    !ee.hinnaradar.backend.collection.scheduling.CollectionDuePolicy.isDue(
                            runs.findFirstByRetailer_IdOrderByStartedAtDescIdDesc(retailerId),
                            retailer.getCollectionIntervalMinutes(), now)) {
                throw new CollectionOwnershipException("Retailer is no longer due: " + retailerId);
            }
        }

        if (existing.isPresent()) {
            CollectionRun previous = existing.get();

            if (now.isBefore(previous.getLeaseExpiresAt())) {
                throw new CollectionOwnershipException(
                        "Retailer already has a running collection: "
                                + retailerId);
            }

            previous.failExpiredLease(
                    now, EXPIRED_LEASE_REASON);

            // Release the partial unique index entry before
            // inserting the replacement RUNNING collection.
            runs.flush();
        }

        CollectionRun run = CollectionRun.start(
                retailer,
                triggerType,
                now,
                now.plus(leaseDuration));

        return runs.saveAndFlush(run).getId();
    }

    @Transactional(
            propagation = Propagation.REQUIRES_NEW,
            isolation = Isolation.READ_COMMITTED)
    public Instant renewLease(Long runId) {

        CollectionRun run = lockRun(runId);
        Instant now = databaseClock.now();

        verifyOwnership(run, now);

        Instant newExpiry = now.plus(leaseDuration);

        // A renewal must never shorten an existing lease.
        if (newExpiry.isAfter(run.getLeaseExpiresAt())) {
            run.renewLease(now, newExpiry);
            runs.flush();
        }

        return run.getLeaseExpiresAt();
    }

    @Transactional(
            propagation = Propagation.REQUIRES_NEW,
            isolation = Isolation.READ_COMMITTED)
    public void updateCounters(
            Long runId,
            int productsDiscovered,
            int productsCreated,
            int productsUpdated,
            int observationsCreated,
            int errorCount) {

        CollectionRun run = lockRun(runId);
        Instant now = databaseClock.now();

        verifyOwnership(run, now);

        run.updateCounters(
                productsDiscovered,
                productsCreated,
                productsUpdated,
                observationsCreated,
                errorCount,
                now);

        runs.flush();
    }

    @Transactional(
            propagation = Propagation.REQUIRES_NEW,
            isolation = Isolation.READ_COMMITTED)
    public void complete(
            Long runId,
            CollectionStatus terminalStatus,
            String errorMessage) {

        Objects.requireNonNull(
                terminalStatus, "terminalStatus");

        if (terminalStatus == CollectionStatus.RUNNING) {
            throw new IllegalArgumentException(
                    "Completion requires a terminal status");
        }

        CollectionRun run = lockRun(runId);
        Instant now = databaseClock.now();

        verifyOwnership(run, now);

        run.complete(
                terminalStatus,
                now,
                errorMessage);

        runs.flush();
    }

    @Transactional(
            propagation = Propagation.REQUIRES_NEW,
            isolation = Isolation.READ_COMMITTED)
    public boolean recoverExpiredRun(Long runId) {

        CollectionRun run = lockRun(runId);
        Instant now = databaseClock.now();

        if (run.getStatus() != CollectionStatus.RUNNING
                || now.isBefore(run.getLeaseExpiresAt())) {
            return false;
        }

        run.failExpiredLease(
                now, EXPIRED_LEASE_REASON);

        runs.flush();

        return true;
    }

    /**
     * Must be called at the beginning of a collection
     * write transaction, before modifying any data.
     *
     * The run row remains locked until the caller's
     * transaction commits or rolls back.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public CollectionRun requireOwnership(
            Long runId,
            Long retailerId) {

        Objects.requireNonNull(retailerId, "retailerId");

        CollectionRun run = lockRun(runId);

        // Refresh in case the caller already loaded this
        // entity into its persistence context.
        entityManager.refresh(
                run, LockModeType.PESSIMISTIC_WRITE);

        Instant now = databaseClock.now();

        if (!retailerId.equals(run.getRetailer().getId())) {
            throw new CollectionOwnershipException(
                    "Collection run belongs to another retailer");
        }

        verifyOwnership(run, now);

        return run;
    }

    private CollectionRun lockRun(Long runId) {

        Objects.requireNonNull(runId, "runId");

        return runs.findByIdForUpdate(runId)
                .orElseThrow(() ->
                        new CollectionOwnershipException(
                                "Collection run not found: " + runId));
    }

    private void verifyOwnership(
            CollectionRun run,
            Instant now) {

        if (!run.hasActiveLease(now)) {
            throw new CollectionOwnershipException(
                    "Collection ownership lost for run: "
                            + run.getId());
        }
    }
}
