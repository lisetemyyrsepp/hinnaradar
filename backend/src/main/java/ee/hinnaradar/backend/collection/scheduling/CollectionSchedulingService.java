package ee.hinnaradar.backend.collection.scheduling;

import ee.hinnaradar.backend.collection.CollectionOwnershipException;
import ee.hinnaradar.backend.collection.execution.CollectionExecutionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class CollectionSchedulingService {
    private static final Logger log = LoggerFactory.getLogger(CollectionSchedulingService.class);
    private final CollectionScheduleCandidates candidates;
    private final CollectionExecutionService execution;
    private final AtomicBoolean running = new AtomicBoolean();

    public CollectionSchedulingService(CollectionScheduleCandidates candidates, CollectionExecutionService execution) {
        this.candidates = candidates;
        this.execution = execution;
    }

    public void runDueCollections() {
        if (Thread.currentThread().isInterrupted() || !running.compareAndSet(false, true)) return;
        try {
            for (Long id : candidates.findDueRetailerIds()) {
                if (Thread.currentThread().isInterrupted()) break;
                try {
                    execution.executeDue(id);
                } catch (CollectionOwnershipException e) {
                    log.info("Scheduled collection skipped or ownership lost: retailerId={}", id);
                } catch (RuntimeException e) {
                    log.warn("Scheduled collection failed: retailerId={}, type={}", id, e.getClass().getSimpleName());
                }
            }
        } finally {
            running.set(false);
        }
    }
}
