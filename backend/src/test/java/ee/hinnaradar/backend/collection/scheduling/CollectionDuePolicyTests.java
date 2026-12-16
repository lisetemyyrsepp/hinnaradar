package ee.hinnaradar.backend.collection.scheduling;

import ee.hinnaradar.backend.persistence.entity.CollectionRun;
import ee.hinnaradar.backend.persistence.enums.CollectionStatus;
import ee.hinnaradar.backend.collection.execution.RetailerCollector;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CollectionDuePolicyTests {
    private final Instant now = Instant.parse("2026-01-01T12:00:00Z");
    @Test void firstRunIsDue() {
        assertTrue(CollectionDuePolicy.isDue(Optional.empty(), 60, now));
    }
    @Test void invalidIntervalRejected() {
        assertThrows(IllegalArgumentException.class, () -> CollectionDuePolicy.isDue(Optional.empty(), 0, now));
    }
    @Test void activeLeaseNotDue() {
        var run = mock(CollectionRun.class);
        when(run.getStatus()).thenReturn(CollectionStatus.RUNNING);
        when(run.getLeaseExpiresAt()).thenReturn(now.plusSeconds(1));
        assertFalse(CollectionDuePolicy.isDue(Optional.of(run), 60, now));
    }
    @Test void expiredLeaseDue() {
        var run = mock(CollectionRun.class);
        when(run.getStatus()).thenReturn(CollectionStatus.RUNNING);
        when(run.getLeaseExpiresAt()).thenReturn(now);
        assertTrue(CollectionDuePolicy.isDue(Optional.of(run), 60, now));
    }
    @Test void allTerminalStatusesRespectInterval() {
        for (var status : CollectionStatus.values()) {
            if (status == CollectionStatus.RUNNING) continue;
            var run = mock(CollectionRun.class);
            when(run.getStatus()).thenReturn(status);
            when(run.getFinishedAt()).thenReturn(now.minusSeconds(3600));
            assertTrue(CollectionDuePolicy.isDue(Optional.of(run), 60, now));
            assertFalse(CollectionDuePolicy.isDue(Optional.of(run), 60, now.minusNanos(1)));
        }
    }
    @Test void collectorsDefaultToManualOnly() {
        var collector = mock(RetailerCollector.class, CALLS_REAL_METHODS);
        assertFalse(collector.supportsScheduling());
    }
}
