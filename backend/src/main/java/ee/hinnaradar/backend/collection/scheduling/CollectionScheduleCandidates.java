package ee.hinnaradar.backend.collection.scheduling;

import ee.hinnaradar.backend.collection.DatabaseClock;
import ee.hinnaradar.backend.collection.execution.RetailerCollectorRegistry;
import ee.hinnaradar.backend.persistence.repository.CollectionRunRepository;
import ee.hinnaradar.backend.persistence.repository.RetailerRepository;
import org.springframework.stereotype.Service;
import java.util.ArrayList;
import java.util.List;

/** Advisory discovery only; acquisition must recheck due state under the retailer lock. */
@Service
public class CollectionScheduleCandidates {
    private final RetailerRepository retailers;
    private final CollectionRunRepository runs;
    private final RetailerCollectorRegistry registry;
    private final DatabaseClock clock;

    public CollectionScheduleCandidates(RetailerRepository retailers, CollectionRunRepository runs,
            RetailerCollectorRegistry registry, DatabaseClock clock) {
        this.retailers = retailers;
        this.runs = runs;
        this.registry = registry;
        this.clock = clock;
    }

    public List<Long> findDueRetailerIds() {
        var now = clock.now();
        var due = new ArrayList<Long>();
        for (var retailer : retailers.findAllByActiveTrueAndCollectionEnabledTrueOrderByIdAsc()) {
            if (!registry.hasCollector(retailer.getCode()) ||
                    !registry.requireCollector(retailer.getCode()).supportsScheduling()) continue;
            var latest = runs.findFirstByRetailer_IdOrderByStartedAtDescIdDesc(retailer.getId());
            if (CollectionDuePolicy.isDue(latest, retailer.getCollectionIntervalMinutes(), now)) {
                due.add(retailer.getId());
            }
        }
        return List.copyOf(due);
    }
}
