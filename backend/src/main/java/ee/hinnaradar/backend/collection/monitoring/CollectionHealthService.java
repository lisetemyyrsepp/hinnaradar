package ee.hinnaradar.backend.collection.monitoring;

import ee.hinnaradar.backend.collection.DatabaseClock;
import ee.hinnaradar.backend.persistence.entity.*;
import ee.hinnaradar.backend.persistence.enums.CollectionStatus;
import ee.hinnaradar.backend.persistence.repository.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.time.*;
import java.util.*;

@Service
public class CollectionHealthService {
    private final RetailerRepository retailers;
    private final CollectionRunRepository runs;
    private final DatabaseClock clock;
    public CollectionHealthService(RetailerRepository retailers, CollectionRunRepository runs, DatabaseClock clock) {
        this.retailers = retailers; this.runs = runs; this.clock = clock;
    }
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Health> all() {
        var now = clock.now();
        return retailers.findAll(org.springframework.data.domain.Sort.by("id")).stream().map(r -> summarize(r, now)).toList();
    }
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Optional<Health> byCode(String code) {
        var now = clock.now();
        return retailers.findByCode(code).map(r -> summarize(r, now));
    }
    private Health summarize(Retailer r, Instant now) {
        var latest = runs.findFirstByRetailer_IdOrderByStartedAtDescIdDesc(r.getId()).orElse(null);
        var success = runs.findLatestSuccessfulRun(r.getId()).map(CollectionRun::getFinishedAt).orElse(null);
        var running = runs.findRunningRun(r.getId()).orElse(null);
        String lease = running == null ? "NONE" : !now.isBefore(running.getLeaseExpiresAt()) ? "EXPIRED" : running.hasActiveLease(now) ? "ACTIVE" : "CLOCK_ANOMALY";
        String freshness = success == null ? "UNKNOWN" : now.isBefore(success) ? "UNKNOWN" : now.isBefore(success.plus(Duration.ofMinutes(r.getCollectionIntervalMinutes()))) ? "FRESH" : "STALE";
        return new Health(r.getId(), r.getCode(), r.getName(), r.isActive(), r.isCollectionEnabled(), r.getCollectionIntervalMinutes(), latest == null ? null : latest.getStatus(), latest == null ? null : latest.getStartedAt(), success, freshness, streak(r.getId()), lease, now);
    }
    private long streak(Long id) {
        long count = 0;
        for (int page = 0; ; page++) {
            var history = runs.findAllByRetailer_IdOrderByStartedAtDescIdDesc(id, PageRequest.of(page, 100));
            for (var run : history) {
                switch (run.getStatus()) {
                    case SUCCESS, PARTIAL_SUCCESS: { return count; }
                    case FAILED: count++; break;
                    default: break;
                }
            }
            if (!history.hasNext()) return count;
        }
    }
    public record Health(Long retailerId, String code, String name, boolean active, boolean collectionEnabled, int intervalMinutes, CollectionStatus latestStatus, Instant lastAttemptAt, Instant lastSuccessfulAt, String freshness, long consecutiveFailures, String leaseStatus, Instant evaluatedAt) {}
}
