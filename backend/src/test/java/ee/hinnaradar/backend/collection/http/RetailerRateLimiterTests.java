package ee.hinnaradar.backend.collection.http;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class RetailerRateLimiterTests {

    private final RetailerRateLimiter limiter =
            new RetailerRateLimiter(
                    CollectionHttpModelTests.properties());

    @Test
    void firstPermitIsAvailable() throws Exception {
        assertTrue(limiter.acquire(
                "rimi", Duration.ofSeconds(1)));
    }

    @Test
    void insufficientWaitBudgetIsRejected() throws Exception {
        limiter.defer("rimi", Duration.ofSeconds(1));

        assertFalse(limiter.acquire(
                "rimi", Duration.ofMillis(10)));
    }

    @Test
    void consecutivePermitsRespectSpacing() throws Exception {
        assertTrue(limiter.acquire(
                "rimi", Duration.ofSeconds(1)));

        long start = System.nanoTime();

        assertTrue(limiter.acquire(
                "rimi", Duration.ofSeconds(1)));

        assertTrue(
                System.nanoTime() - start
                        >= Duration.ofMillis(20).toNanos());
    }

    @Test
    void differentRetailersHaveIndependentState() throws Exception {
        limiter.defer("rimi", Duration.ofSeconds(5));

        assertFalse(limiter.acquire(
                "rimi", Duration.ofMillis(100)));

        assertTrue(limiter.acquire(
                "selver", Duration.ofSeconds(1)));
    }

    @Test
    void shorterCooldownDoesNotReplaceLongerCooldown()
            throws Exception {

        limiter.defer("rimi", Duration.ofSeconds(5));
        limiter.defer("rimi", Duration.ZERO);

        assertFalse(limiter.acquire(
                "rimi", Duration.ofMillis(100)));
    }

    @Test
    void expiredCooldownAllowsRequests() throws Exception {
        limiter.defer("rimi", Duration.ofMillis(40));

        assertTrue(limiter.acquire(
                "rimi", Duration.ofSeconds(1)));
    }

    @Test
    void concurrentCallersAreRateLimited() throws Exception {
        var executor = Executors.newFixedThreadPool(4);

        CountDownLatch start = new CountDownLatch(1);

        List<Long> timestamps =
                Collections.synchronizedList(new ArrayList<>());

        List<Future<Boolean>> futures = new ArrayList<>();

        try {
            for (int i = 0; i < 4; i++) {
                futures.add(executor.submit(() -> {
                    start.await();

                    boolean acquired = limiter.acquire(
                            "rimi", Duration.ofSeconds(3));

                    if (acquired) {
                        timestamps.add(System.nanoTime());
                    }

                    return acquired;
                }));
            }

            start.countDown();

            for (Future<Boolean> future : futures) {
                assertTrue(future.get(5, TimeUnit.SECONDS));
            }

            timestamps.sort(Long::compareTo);

            assertEquals(4, timestamps.size());

            // Four permits require three spacing intervals.
            assertTrue(
                    timestamps.getLast() - timestamps.getFirst()
                            >= Duration.ofMillis(75).toNanos());

        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void interruptedWaitPreservesInterruptFlag()
            throws Exception {

        limiter.defer("rimi", Duration.ofSeconds(3));

        AtomicBoolean interrupted = new AtomicBoolean();
        AtomicBoolean flagPreserved = new AtomicBoolean();

        CountDownLatch started = new CountDownLatch(1);

        Thread worker = new Thread(() -> {
            started.countDown();

            try {
                limiter.acquire(
                        "rimi", Duration.ofSeconds(5));

            } catch (InterruptedException failure) {
                interrupted.set(true);
                flagPreserved.set(
                        Thread.currentThread().isInterrupted());
            }
        });

        try {
            worker.start();

            assertTrue(started.await(1, TimeUnit.SECONDS));

            worker.interrupt();
            worker.join(2000);

            assertFalse(worker.isAlive());
            assertTrue(interrupted.get());
            assertTrue(flagPreserved.get());

        } finally {
            worker.interrupt();
        }
    }

    @Test
    void invalidWaitBudgetIsRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> limiter.acquire(
                        "rimi", Duration.ZERO));
    }
}
