package ee.hinnaradar.backend.collection.execution;

import ee.hinnaradar.backend.persistence.entity.CollectionRun;
import ee.hinnaradar.backend.persistence.enums.CollectionStatus;

import java.time.Instant;

/**
 * Snapshot of the persisted collection execution result.
 */
public record CollectionExecutionResult(
        Long runId,
        Long retailerId,
        CollectionStatus status,
        Instant startedAt,
        Instant finishedAt,
        int productsDiscovered,
        int productsCreated,
        int productsUpdated,
        int observationsCreated,
        int errorCount,
        String errorMessage) {

    public static CollectionExecutionResult from(
            Long retailerId,
            CollectionRun run) {

        return new CollectionExecutionResult(
                run.getId(),
                retailerId,
                run.getStatus(),
                run.getStartedAt(),
                run.getFinishedAt(),
                run.getProductsDiscovered(),
                run.getProductsCreated(),
                run.getProductsUpdated(),
                run.getObservationsCreated(),
                run.getErrorCount(),
                run.getErrorMessage());
    }
}
