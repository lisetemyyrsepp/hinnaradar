package ee.hinnaradar.backend.collection.recovery;
import ee.hinnaradar.backend.collection.CollectionOwnershipService;
import ee.hinnaradar.backend.collection.DatabaseClock;
import ee.hinnaradar.backend.persistence.repository.CollectionRunRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
@Service
public class CollectionRecoveryService {
    private static final Logger log =
            LoggerFactory.getLogger(CollectionRecoveryService.class);
    private final CollectionRunRepository runs;
    private final CollectionOwnershipService ownership;
    private final DatabaseClock clock;
    private final int batchSize;
    public CollectionRecoveryService(
            CollectionRunRepository runs,
            CollectionOwnershipService ownership,
            DatabaseClock clock,
            @Value("${hinnaradar.collection.recovery.batch-size:100}")
            int batchSize) {
        if (batchSize < 1 || batchSize > 1000) {
            throw new IllegalArgumentException(
                    "Recovery batch size must be between 1 and 1000");
        }
        this.runs = runs;
        this.ownership = ownership;
        this.clock = clock;
        this.batchSize = batchSize;
    }
    @Transactional(propagation = Propagation.NEVER)
    public RecoveryResult recoverExpiredRuns() {
        var candidates = runs.findExpiredRunningRuns(
                clock.now(), PageRequest.of(0, batchSize));
        int attempted = 0;
        int recovered = 0;
        int skipped = 0;
        int failed = 0;
        for (var candidate : candidates) {
            if (Thread.currentThread().isInterrupted()) {
                break;
            }
            attempted++;
            Long runId = candidate.getId();
            try {
                if (ownership.recoverExpiredRun(runId)) {
                    recovered++;
                    log.info("Expired collection recovered: runId={}", runId);
                } else {
                    skipped++;
                }
            } catch (RuntimeException e) {
                failed++;
                log.warn(
                        "Collection recovery failed: runId={}, errorType={}",
                        runId, e.getClass().getSimpleName());
            }
        }
        return new RecoveryResult(
                attempted, recovered, skipped, failed);
    }
    public record RecoveryResult(
            int attempted,
            int recovered,
            int skipped,
            int failed) {
    }
}