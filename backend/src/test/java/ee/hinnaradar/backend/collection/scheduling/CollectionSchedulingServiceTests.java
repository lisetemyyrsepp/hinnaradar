package ee.hinnaradar.backend.collection.scheduling;

import ee.hinnaradar.backend.collection.CollectionOwnershipException;
import ee.hinnaradar.backend.collection.execution.CollectionExecutionService;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class CollectionSchedulingServiceTests {
    private final CollectionScheduleCandidates candidates = mock(CollectionScheduleCandidates.class);
    private final CollectionExecutionService execution = mock(CollectionExecutionService.class);
    private final CollectionSchedulingService service = new CollectionSchedulingService(candidates, execution);

    @Test void processesInOrder() {
        when(candidates.findDueRetailerIds()).thenReturn(List.of(1L, 2L));
        service.runDueCollections();
        var order = inOrder(execution);
        order.verify(execution).executeDue(1L);
        order.verify(execution).executeDue(2L);
    }
    @Test void isolatesFailures() {
        when(candidates.findDueRetailerIds()).thenReturn(List.of(1L, 2L, 3L));
        when(execution.executeDue(1L)).thenThrow(new IllegalStateException());
        when(execution.executeDue(2L)).thenThrow(new CollectionOwnershipException("busy"));
        service.runDueCollections();
        verify(execution).executeDue(3L);
    }
    @Test void emptyCandidatesDoNothing() {
        when(candidates.findDueRetailerIds()).thenReturn(List.of());
        service.runDueCollections();
        verifyNoInteractions(execution);
    }
    @Test void stopsOnInterruption() {
        when(candidates.findDueRetailerIds()).thenReturn(List.of(1L, 2L));
        when(execution.executeDue(1L)).thenAnswer(i -> { Thread.currentThread().interrupt(); return null; });
        try {
            service.runDueCollections();
            verify(execution, never()).executeDue(2L);
            assertTrue(Thread.currentThread().isInterrupted());
        } finally { Thread.interrupted(); }
    }
    @Test void releasesGuardAfterDiscoveryFailure() {
        when(candidates.findDueRetailerIds()).thenThrow(new IllegalStateException()).thenReturn(List.of(1L));
        assertThrows(IllegalStateException.class, service::runDueCollections);
        service.runDueCollections();
        verify(execution).executeDue(1L);
    }
}
