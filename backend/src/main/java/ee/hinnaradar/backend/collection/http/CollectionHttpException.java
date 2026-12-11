package ee.hinnaradar.backend.collection.http;

import java.util.Objects;

public class CollectionHttpException extends Exception {

    public enum Reason {
        HTTP_STATUS,
        NETWORK_FAILURE,
        TIMEOUT,
        DEADLINE_EXCEEDED,
        RESPONSE_TOO_LARGE,
        INVALID_REDIRECT,
        REDIRECT_LIMIT_EXCEEDED,
        RETRY_AFTER_EXCEEDS_LIMIT,
        RETAILER_COOLDOWN
    }

    private final Reason reason;
    private final Integer statusCode;
    private final int attempts;

    public CollectionHttpException(
            Reason reason,
            Integer statusCode,
            int attempts,
            String message) {

        this(reason, statusCode, attempts, message, null);
    }

    public CollectionHttpException(
            Reason reason,
            Integer statusCode,
            int attempts,
            String message,
            Throwable cause) {

        super(message, cause);

        this.reason = Objects.requireNonNull(reason, "reason");

        if (attempts < 0) {
            throw new IllegalArgumentException(
                    "Attempts cannot be negative");
        }

        this.statusCode = statusCode;
        this.attempts = attempts;
    }

    public Reason getReason() {
        return reason;
    }

    public Integer getStatusCode() {
        return statusCode;
    }

    public int getAttempts() {
        return attempts;
    }
}
