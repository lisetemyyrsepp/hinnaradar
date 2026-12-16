package ee.hinnaradar.backend.collection.execution;

import ee.hinnaradar.backend.collection.CollectionOwnershipException;
import ee.hinnaradar.backend.collection.CollectionOwnershipService;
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

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Service
public class CollectionExecutionService {

    private static final Logger log =
            LoggerFactory.getLogger(
                    CollectionExecutionService.class);

    private final RetailerRepository retailers;
    private final CollectionRunRepository runs;
    private final RetailerCollectorRegistry registry;
    private final CollectionOwnershipService ownership;
    private final CollectionIngestionService ingestion;
    private final CollectionHeartbeatService heartbeats;

    public CollectionExecutionService(
            RetailerRepository retailers,
            CollectionRunRepository runs,
            RetailerCollectorRegistry registry,
            CollectionOwnershipService ownership,
            CollectionIngestionService ingestion,
            CollectionHeartbeatService heartbeats) {

        this.retailers = retailers;
        this.runs = runs;
        this.registry = registry;
        this.ownership = ownership;
        this.ingestion = ingestion;
        this.heartbeats = heartbeats;
    }

    /**
     * Executes a collection without an enclosing transaction.
     * Each ingestion operation commits independently.
     */
    @Transactional(propagation = Propagation.NEVER)
    public CollectionExecutionResult execute(
            Long retailerId,
            CollectionTriggerType triggerType) {

        return executeInternal(retailerId, triggerType, false);
    }

    @Transactional(propagation = Propagation.NEVER)
    public CollectionExecutionResult executeDue(Long retailerId) {
        return executeInternal(retailerId, CollectionTriggerType.SCHEDULED, true);
    }

    private CollectionExecutionResult executeInternal(Long retailerId,
            CollectionTriggerType triggerType, boolean dueOnly) {
        Objects.requireNonNull(retailerId, "retailerId");
        Objects.requireNonNull(triggerType, "triggerType");

        Retailer retailer = retailers.findById(retailerId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Retailer not found: " + retailerId));

        RetailerCollector collector =
                registry.requireCollector(retailer.getCode());

        if (dueOnly && !collector.supportsScheduling()) {
            throw new CollectionOwnershipException("Collector does not support scheduling");
        }
        Long runId = dueOnly ? ownership.acquireDue(retailerId, retailer.getCode())
                : ownership.acquire(retailerId, triggerType);

        log.info(
                "Collection started: retailerId={}, runId={}, trigger={}",
                retailerId, runId, triggerType);

        CollectionContext context = new CollectionContext(
                retailerId,
                runId,
                retailer.getCode(),
                retailer.getWebsiteUrl(),
                triggerType);

        ExecutionState state = new ExecutionState();

        try {
            CollectionHeartbeatService.Session heartbeat =
                    heartbeats.start(runId);

            try (heartbeat) {

            try {
                collector.collect(context, product ->
                        processProduct(
                                context, product, heartbeat, state));

            } catch (CollectionOwnershipException e) {
                throw e;

            } catch (IngestionInfrastructureException e) {
                throw e;

            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(
                        "Collection interrupted", e);

            } catch (Exception e) {
                state.recordFailure(
                        "Collector failure: "
                                + e.getClass().getSimpleName());
            }

            }

            heartbeat.checkHealthy();

        } catch (CollectionOwnershipException e) {

            // An expired or superseded worker must not finalize.
            log.warn(
                    "Collection ownership lost: retailerId={}, runId={}",
                    retailerId, runId);
            throw e;

        } catch (RuntimeException e) {

            log.error(
                    "Collection infrastructure failure: retailerId={}, runId={}, type={}",
                    retailerId, runId, e.getClass().getSimpleName());

            // Infrastructure failures are not ordinary product errors.
            // Finalization still requires valid database ownership.
            try {
                ownership.complete(
                        runId,
                        CollectionStatus.FAILED,
                        "Execution infrastructure failure: "
                                + e.getClass().getSimpleName());

            } catch (RuntimeException completionFailure) {
                e.addSuppressed(completionFailure);
            }

            throw e;
        }

        CollectionRun current = loadRun(runId);

        // Ingestion already persists its own counters.
        // Add only failures that occurred outside committed ingestion.
        if (state.externalErrors > 0) {

            ownership.updateCounters(
                    runId,
                    current.getProductsDiscovered(),
                    current.getProductsCreated(),
                    current.getProductsUpdated(),
                    current.getObservationsCreated(),
                    Math.addExact(
                            current.getErrorCount(),
                            state.externalErrors));
        }

        boolean hasErrors = current.getErrorCount() > 0
                || state.externalErrors > 0;

        CollectionStatus status;

        if (hasErrors) {

            status = state.validPriceStates > 0
                    ? CollectionStatus.PARTIAL_SUCCESS
                    : CollectionStatus.FAILED;

        } else if (state.validPriceStates == 0) {

            status = CollectionStatus.FAILED;
            state.recordDiagnostic(
                    "Collector produced no verified price states");

        } else {

            status = CollectionStatus.SUCCESS;
        }

        String diagnostic = status == CollectionStatus.SUCCESS
                ? null
                : state.diagnostic != null
                        ? state.diagnostic
                        : "Collection contained incomplete price states";

        ownership.complete(runId, status, diagnostic);

        CollectionExecutionResult result =
                CollectionExecutionResult.from(
                        retailerId, loadRun(runId));

        log.info(
                "Collection completed: retailerId={}, runId={}, status={}, discovered={}, observations={}, errors={}",
                retailerId,
                runId,
                result.status(),
                result.productsDiscovered(),
                result.observationsCreated(),
                result.errorCount());

        return result;
    }

    private void processProduct(
            CollectionContext context,
            CollectedProduct product,
            CollectionHeartbeatService.Session heartbeat,
            ExecutionState state) {

        heartbeat.checkHealthy();

        if (product == null) {
            state.recordFailure("Collected product is null");
            return;
        }

        try {
            IngestionResult result = ingestion.ingest(
                    context.retailerId(),
                    context.runId(),
                    product);

            if (result.priceOutcome()
                    == PriceObservationOutcome.CREATED
                    || result.priceOutcome()
                    == PriceObservationOutcome.VERIFIED) {

                state.validPriceStates++;
            }

        } catch (CollectionOwnershipException e) {
            throw e;

        } catch (IllegalArgumentException e) {

            state.recordFailure(
                    "Invalid collected product: "
                            + e.getClass().getSimpleName());

        } catch (RuntimeException e) {

            throw new IngestionInfrastructureException(e);
        }

        heartbeat.checkHealthy();
    }

    private CollectionRun loadRun(Long runId) {

        return runs.findById(runId)
                .orElseThrow(() -> new IllegalStateException(
                        "Collection run not found: " + runId));
    }

    /**
     * Explicit recovery entry point for future scheduling infrastructure.
     */
    @Transactional(propagation = Propagation.NEVER)
    public boolean recoverExpiredRun(Long runId) {
        return ownership.recoverExpiredRun(runId);
    }

    private static final class IngestionInfrastructureException
            extends IllegalStateException {

        private IngestionInfrastructureException(
                RuntimeException cause) {

            super("Collection ingestion infrastructure failure", cause);
        }
    }

    private static final class ExecutionState {

        private int validPriceStates;
        private int externalErrors;
        private String diagnostic;

        private void recordFailure(String message) {

            externalErrors = Math.addExact(externalErrors, 1);
            recordDiagnostic(message);
        }

        private void recordDiagnostic(String message) {

            if (diagnostic == null) {
                diagnostic = message;
            }
        }
    }
}
