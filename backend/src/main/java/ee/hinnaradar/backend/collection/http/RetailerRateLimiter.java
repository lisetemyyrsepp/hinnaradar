package ee.hinnaradar.backend.collection.http;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

@Component
public class RetailerRateLimiter {

    private final CollectionHttpProperties properties;

    private final ConcurrentMap<String, State> states =
            new ConcurrentHashMap<>();

    public RetailerRateLimiter(
            CollectionHttpProperties properties) {

        this.properties = Objects.requireNonNull(properties);
    }

    public boolean acquire(
            String retailerCode,
            Duration maximumWait) throws InterruptedException {

        validateWait(maximumWait);

        Duration interval = properties.intervalFor(retailerCode);

        long deadline =
                System.nanoTime() + maximumWait.toNanos();

        State state = states.computeIfAbsent(
                retailerCode, ignored -> new State());

        try {
            if (!state.lock.tryLock(
                    maximumWait.toNanos(),
                    TimeUnit.NANOSECONDS)) {

                return false;
            }

            try {
                while (true) {
                    long now = System.nanoTime();
                    long remaining = deadline - now;

                    if (remaining <= 0) {
                        return false;
                    }

                    long spacingWait = state.hasPermit
                            ? interval.toNanos()
                                    - (now - state.lastPermit)
                            : 0;

                    long cooldownWait = state.hasCooldown
                            ? state.cooldownUntil - now
                            : 0;

                    long wait = Math.max(
                            spacingWait, cooldownWait);

                    if (wait <= 0) {
                        state.lastPermit = now;
                        state.hasPermit = true;
                        state.hasCooldown = false;

                        return true;
                    }

                    if (wait >= remaining) {
                        return false;
                    }

                    state.changed.awaitNanos(wait);
                }

            } finally {
                state.lock.unlock();
            }

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw e;
        }
    }

    public void defer(
            String retailerCode,
            Duration delay) {

        CollectionHttpProperties.validateRetailerCode(retailerCode);

        Objects.requireNonNull(delay, "delay");

        if (delay.isNegative()) {
            throw new IllegalArgumentException(
                    "Cooldown cannot be negative");
        }

        // Keep monotonic arithmetic safely bounded.
        // Retry-After parsing uses the same upper bound.
        if (delay.compareTo(Duration.ofDays(3650)) > 0) {
            throw new IllegalArgumentException(
                    "Cooldown exceeds supported duration");
        }

        State state = states.computeIfAbsent(
                retailerCode, ignored -> new State());

        state.lock.lock();

        try {
            long now = System.nanoTime();
            long existingWait = state.hasCooldown
                    ? state.cooldownUntil - now
                    : 0;

            long requestedWait = delay.toNanos();

            if (requestedWait > Math.max(0, existingWait)) {
                state.cooldownUntil = now + requestedWait;
                state.hasCooldown = true;
                state.changed.signalAll();
            }

        } finally {
            state.lock.unlock();
        }
    }

    private static void validateWait(Duration maximumWait) {
        Objects.requireNonNull(maximumWait, "maximumWait");

        if (maximumWait.isNegative()
                || maximumWait.isZero()
                || maximumWait.compareTo(
                        Duration.ofMinutes(30)) > 0) {

            throw new IllegalArgumentException(
                    "Invalid rate limiter wait budget");
        }
    }

    private static final class State {

        private final ReentrantLock lock =
                new ReentrantLock(true);

        private final Condition changed =
                lock.newCondition();

        private boolean hasPermit;
        private long lastPermit;

        private boolean hasCooldown;
        private long cooldownUntil;
    }
}
