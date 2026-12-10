package ee.hinnaradar.backend.collection.execution;

import ee.hinnaradar.backend.collection.CollectionOwnershipService;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

@Component
public class CollectionHeartbeatService {

    private final CollectionOwnershipService ownership;
    private final long intervalSeconds;

    public CollectionHeartbeatService(
            CollectionOwnershipService ownership,
            @Value("${hinnaradar.collection.heartbeat-interval-seconds:60}")
            long intervalSeconds,
            @Value("${hinnaradar.collection.lease-duration-seconds:300}")
            long leaseDurationSeconds) {

        if (intervalSeconds <= 0
                || intervalSeconds >= leaseDurationSeconds) {

            throw new IllegalArgumentException(
                    "Heartbeat interval must be positive "
                            + "and shorter than lease duration");
        }

        this.ownership = ownership;
        this.intervalSeconds = intervalSeconds;
    }

    public Session start(Long runId) {

        Objects.requireNonNull(runId, "runId");

        return new Session(runId);
    }

    public final class Session implements AutoCloseable {

        private final ScheduledExecutorService executor;

        private final AtomicReference<RuntimeException> failure =
                new AtomicReference<>();

        private Session(Long runId) {

            executor = Executors.newSingleThreadScheduledExecutor(
                    Thread.ofPlatform()
                            .daemon(true)
                            .name("collection-heartbeat-" + runId)
                            .factory());

            try {
                executor.scheduleWithFixedDelay(
                        () -> renew(runId),
                        intervalSeconds,
                        intervalSeconds,
                        TimeUnit.SECONDS);

            } catch (RuntimeException e) {
                executor.shutdownNow();
                throw e;
            }
        }

        private void renew(Long runId) {

            if (failure.get() != null) {
                return;
            }

            try {
                ownership.renewLease(runId);

            } catch (RuntimeException e) {
                failure.compareAndSet(null, e);
                executor.shutdown();
            }
        }

        public void checkHealthy() {

            RuntimeException cause = failure.get();

            if (cause != null) {
                throw cause;
            }
        }

        @Override
        public void close() {

            executor.shutdown();

            try {
                if (!executor.awaitTermination(
                        10, TimeUnit.SECONDS)) {

                    executor.shutdownNow();

                    if (!executor.awaitTermination(
                            5, TimeUnit.SECONDS)) {

                        throw new IllegalStateException(
                                "Heartbeat worker did not terminate");
                    }
                }

            } catch (InterruptedException e) {

                executor.shutdownNow();
                Thread.currentThread().interrupt();

                throw new IllegalStateException(
                        "Interrupted while stopping heartbeat", e);
            }
        }
    }
}
