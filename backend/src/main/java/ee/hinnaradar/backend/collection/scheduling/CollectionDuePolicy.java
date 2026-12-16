package ee.hinnaradar.backend.collection.scheduling;

import ee.hinnaradar.backend.persistence.entity.CollectionRun;
import ee.hinnaradar.backend.persistence.enums.CollectionStatus;
import java.time.Instant;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

public final class CollectionDuePolicy {
    private CollectionDuePolicy() {}

    public static boolean isDue(Optional<CollectionRun> latest, int intervalMinutes, Instant now) {
        Objects.requireNonNull(latest);
        Objects.requireNonNull(now);
        if (intervalMinutes <= 0) throw new IllegalArgumentException("Invalid collection interval");
        if (latest.isEmpty()) return true;
        CollectionRun run = latest.get();
        if (run.getStatus() == CollectionStatus.RUNNING) {
            return !now.isBefore(run.getLeaseExpiresAt());
        }
        return !now.isBefore(run.getFinishedAt().plus(Duration.ofMinutes(intervalMinutes)));
    }
}
