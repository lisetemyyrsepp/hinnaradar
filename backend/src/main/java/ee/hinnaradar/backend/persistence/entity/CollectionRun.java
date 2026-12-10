package ee.hinnaradar.backend.persistence.entity;

import jakarta.persistence.*;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import ee.hinnaradar.backend.persistence.enums.*;

@Entity
@Table(name = "collection_runs")
public class CollectionRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "retailer_id", nullable = false)
    private Retailer retailer;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "status", nullable = false, length = 30)
    private CollectionStatus status = CollectionStatus.RUNNING;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "trigger_type", nullable = false, length = 30)
    private CollectionTriggerType triggerType;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "finished_at", nullable = true)
    private Instant finishedAt;

    @Column(name = "last_heartbeat_at", nullable = false)
    private Instant lastHeartbeatAt;

    @Column(name = "lease_expires_at", nullable = false)
    private Instant leaseExpiresAt;

    @Column(name = "products_discovered", nullable = false)
    private int productsDiscovered = 0;

    @Column(name = "products_created", nullable = false)
    private int productsCreated = 0;

    @Column(name = "products_updated", nullable = false)
    private int productsUpdated = 0;

    @Column(name = "observations_created", nullable = false)
    private int observationsCreated = 0;

    @Column(name = "error_count", nullable = false)
    private int errorCount = 0;

    @Column(name = "error_message", nullable = true, columnDefinition = "TEXT")
    private String errorMessage;

    protected CollectionRun() {
    }

    public static CollectionRun start(
            Retailer retailer,
            CollectionTriggerType triggerType,
            Instant startedAt,
            Instant leaseExpiresAt) {

        EntityValidation.required(retailer, "retailer");
        EntityValidation.required(triggerType, "triggerType");
        EntityValidation.required(startedAt, "startedAt");
        EntityValidation.required(leaseExpiresAt, "leaseExpiresAt");

        if (!leaseExpiresAt.isAfter(startedAt)) {
            throw new IllegalArgumentException(
                    "Lease expiration must follow start time");
        }

        CollectionRun run = new CollectionRun();

        run.retailer = retailer;
        run.triggerType = triggerType;
        run.startedAt = startedAt;
        run.lastHeartbeatAt = startedAt;
        run.leaseExpiresAt = leaseExpiresAt;

        return run;
    }

    public boolean hasActiveLease(Instant now) {
        EntityValidation.required(now, "now");

        return status == CollectionStatus.RUNNING
                && !now.isBefore(lastHeartbeatAt)
                && now.isBefore(leaseExpiresAt);
    }

    private void requireActiveLease(Instant now) {
        if (!hasActiveLease(now)) {
            throw new IllegalStateException(
                    "Collection run does not have an active lease");
        }
    }

    public void renewLease(
            Instant heartbeatAt, Instant newLeaseExpiresAt) {

        EntityValidation.required(heartbeatAt, "heartbeatAt");
        EntityValidation.required(
                newLeaseExpiresAt, "newLeaseExpiresAt");

        requireActiveLease(heartbeatAt);

        if (!newLeaseExpiresAt.isAfter(heartbeatAt)
                || !newLeaseExpiresAt.isAfter(leaseExpiresAt)) {
            throw new IllegalArgumentException(
                    "Lease renewal must extend the current lease");
        }

        this.lastHeartbeatAt = heartbeatAt;
        this.leaseExpiresAt = newLeaseExpiresAt;
    }

    public void updateCounters(
            int productsDiscovered,
            int productsCreated,
            int productsUpdated,
            int observationsCreated,
            int errorCount,
            Instant now) {

        requireActiveLease(now);

        if (productsDiscovered < 0
                || productsCreated < 0
                || productsUpdated < 0
                || observationsCreated < 0
                || errorCount < 0) {
            throw new IllegalArgumentException(
                    "Collection counters must not be negative");
        }

        this.productsDiscovered = productsDiscovered;
        this.productsCreated = productsCreated;
        this.productsUpdated = productsUpdated;
        this.observationsCreated = observationsCreated;
        this.errorCount = errorCount;
    }

    public void complete(
            CollectionStatus terminalStatus,
            Instant finishedAt,
            String errorMessage) {

        EntityValidation.required(
                terminalStatus, "terminalStatus");

        EntityValidation.required(finishedAt, "finishedAt");

        requireActiveLease(finishedAt);

        if (terminalStatus == CollectionStatus.RUNNING) {
            throw new IllegalArgumentException(
                    "Completion requires a terminal status");
        }

        this.status = terminalStatus;
        this.finishedAt = finishedAt;
        this.errorMessage = errorMessage;
    }

    public void failExpiredLease(
            Instant recoveredAt, String reason) {

        EntityValidation.required(recoveredAt, "recoveredAt");
        EntityValidation.requiredText(reason, "reason");

        if (status != CollectionStatus.RUNNING
                || recoveredAt.isBefore(leaseExpiresAt)) {
            throw new IllegalStateException(
                    "Only expired running collections can be recovered");
        }

        this.status = CollectionStatus.FAILED;
        this.finishedAt = recoveredAt;
        this.errorMessage = reason;
    }



    public Long getId() {
        return id;
    }

    public Retailer getRetailer() {
        return retailer;
    }

    public CollectionStatus getStatus() {
        return status;
    }

    public CollectionTriggerType getTriggerType() {
        return triggerType;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }

    public Instant getLastHeartbeatAt() {
        return lastHeartbeatAt;
    }

    public Instant getLeaseExpiresAt() {
        return leaseExpiresAt;
    }

    public int getProductsDiscovered() {
        return productsDiscovered;
    }

    public int getProductsCreated() {
        return productsCreated;
    }

    public int getProductsUpdated() {
        return productsUpdated;
    }

    public int getObservationsCreated() {
        return observationsCreated;
    }

    public int getErrorCount() {
        return errorCount;
    }

    public String getErrorMessage() {
        return errorMessage;
    }
}
