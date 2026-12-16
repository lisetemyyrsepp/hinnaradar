package ee.hinnaradar.backend.collection.monitoring;
import ee.hinnaradar.backend.collection.DatabaseClock;
import ee.hinnaradar.backend.persistence.entity.*;
import ee.hinnaradar.backend.persistence.enums.*;
import ee.hinnaradar.backend.persistence.repository.*;
import org.junit.jupiter.api.*;
import org.springframework.data.domain.*;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
class CollectionHealthServiceTests {
    final RetailerRepository retailers = mock(RetailerRepository.class);
    final CollectionRunRepository runs = mock(CollectionRunRepository.class);
    final DatabaseClock clock = mock(DatabaseClock.class);
    final Instant now = Instant.parse("2026-01-01T12:00:00Z");
    final Retailer retailer = mock(Retailer.class);
    final CollectionHealthService service = new CollectionHealthService(retailers, runs, clock);
    @BeforeEach void setup() {
        when(clock.now()).thenReturn(now);
        when(retailer.getId()).thenReturn(1L);
        when(retailer.getCollectionIntervalMinutes()).thenReturn(60);
        when(retailers.findByCode("test")).thenReturn(Optional.of(retailer));
        when(runs.findAllByRetailer_IdOrderByStartedAtDescIdDesc(eq(1L), any(Pageable.class))).thenReturn(Page.empty());
    }
    @Test void noHistory() {
        var h = service.byCode("test").orElseThrow();
        assertNull(h.latestStatus()); assertEquals("UNKNOWN", h.freshness()); assertEquals("NONE", h.leaseStatus()); assertEquals(0, h.consecutiveFailures());
    }
    @Test void unknownRetailer() { assertTrue(service.byCode("missing").isEmpty()); }
    CollectionRun run(CollectionStatus status) { var r = mock(CollectionRun.class); when(r.getStatus()).thenReturn(status); return r; }
    @Test void streakIgnoresCancelledAndStopsAtPartial() {
        var history = new PageImpl<>(List.of(
            run(CollectionStatus.RUNNING),
            run(CollectionStatus.FAILED),
            run(CollectionStatus.CANCELLED),
            run(CollectionStatus.FAILED),
            run(CollectionStatus.PARTIAL_SUCCESS),
            run(CollectionStatus.FAILED)));
        when(runs.findAllByRetailer_IdOrderByStartedAtDescIdDesc(
                eq(1L), any(Pageable.class))).thenReturn(history);
        assertEquals(2, service.byCode("test").orElseThrow().consecutiveFailures());
    }
    @Test void freshnessBoundary() {
        var r = run(CollectionStatus.SUCCESS); when(r.getFinishedAt()).thenReturn(now.minusSeconds(3600));
        when(runs.findLatestSuccessfulRun(1L)).thenReturn(Optional.of(r));
        assertEquals("STALE", service.byCode("test").orElseThrow().freshness());
        when(r.getFinishedAt()).thenReturn(now.minusSeconds(3599));
        assertEquals("FRESH", service.byCode("test").orElseThrow().freshness());
    }
    @Test void expiredLease() {
        var r = run(CollectionStatus.RUNNING); when(r.getLeaseExpiresAt()).thenReturn(now);
        when(runs.findRunningRun(1L)).thenReturn(Optional.of(r));
        assertEquals("EXPIRED", service.byCode("test").orElseThrow().leaseStatus());
    }
    @Test void missingEndpointReturns404() { assertEquals(404, new CollectionMonitoringController(service).byCode("missing").getStatusCode().value()); }
}
