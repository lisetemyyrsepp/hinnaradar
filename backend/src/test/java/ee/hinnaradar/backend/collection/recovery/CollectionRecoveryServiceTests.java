package ee.hinnaradar.backend.collection.recovery;

import ee.hinnaradar.backend.collection.*;
import ee.hinnaradar.backend.persistence.entity.CollectionRun;
import ee.hinnaradar.backend.persistence.repository.CollectionRunRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import java.time.Instant;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CollectionRecoveryServiceTests {
    private final CollectionRunRepository runs = mock(CollectionRunRepository.class);
    private final CollectionOwnershipService ownership = mock(CollectionOwnershipService.class);
    private final DatabaseClock clock = mock(DatabaseClock.class);
    private final Instant now = Instant.parse("2026-01-01T00:00:00Z");
    private final CollectionRecoveryService service = new CollectionRecoveryService(runs, ownership, clock, 10);

    private void candidates(Long... ids) {
        when(clock.now()).thenReturn(now);
        var list = java.util.Arrays.stream(ids).map(id -> {
            var run = mock(CollectionRun.class);
            when(run.getId()).thenReturn(id);
            return run;
        }).toList();
        when(runs.findExpiredRunningRuns(now, PageRequest.of(0, 10))).thenReturn(new PageImpl<>(list));
    }

    @Test void emptyBatch() {
        candidates();
        assertEquals(new CollectionRecoveryService.RecoveryResult(0,0,0,0), service.recoverExpiredRuns());
        verifyNoInteractions(ownership);
    }
    @Test void recoversAndSkips() {
        candidates(1L, 2L);
        when(ownership.recoverExpiredRun(1L)).thenReturn(true);
        assertEquals(new CollectionRecoveryService.RecoveryResult(2,1,1,0), service.recoverExpiredRuns());
    }
    @Test void isolatesFailure() {
        candidates(1L, 2L);
        when(ownership.recoverExpiredRun(1L)).thenThrow(new IllegalStateException());
        when(ownership.recoverExpiredRun(2L)).thenReturn(true);
        assertEquals(new CollectionRecoveryService.RecoveryResult(2,1,0,1), service.recoverExpiredRuns());
    }
    @Test void validatesBatchSize() {
        assertThrows(IllegalArgumentException.class, () -> new CollectionRecoveryService(runs, ownership, clock, 0));
        assertThrows(IllegalArgumentException.class, () -> new CollectionRecoveryService(runs, ownership, clock, 1001));
    }
    @Test void interruptionStopsProcessing() {
        candidates(1L);
        Thread.currentThread().interrupt();
        try {
            assertEquals(new CollectionRecoveryService.RecoveryResult(0,0,0,0), service.recoverExpiredRuns());
            assertTrue(Thread.currentThread().isInterrupted());
        } finally { Thread.interrupted(); }
        verifyNoInteractions(ownership);
    }
    @Test void periodicEntryDelegates() {
        var mockService = mock(CollectionRecoveryService.class);
        when(mockService.recoverExpiredRuns()).thenReturn(new CollectionRecoveryService.RecoveryResult(0,0,0,0));
        new CollectionRecoveryConfiguration(mockService).recover();
        verify(mockService).recoverExpiredRuns();
    }
    @Test void periodicEntryIsolatesFailure() {
        var mockService = mock(CollectionRecoveryService.class);
        when(mockService.recoverExpiredRuns()).thenThrow(new IllegalStateException());
        assertDoesNotThrow(() -> new CollectionRecoveryConfiguration(mockService).recover());
    }
}