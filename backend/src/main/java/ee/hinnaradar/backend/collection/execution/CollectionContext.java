package ee.hinnaradar.backend.collection.execution;

import ee.hinnaradar.backend.persistence.enums.CollectionTriggerType;

import java.util.Objects;

/**
 * Immutable execution information supplied to a collector.
 */
public record CollectionContext(
        Long retailerId,
        Long runId,
        String retailerCode,
        String websiteUrl,
        CollectionTriggerType triggerType) {

    public CollectionContext {
        Objects.requireNonNull(retailerId, "retailerId");
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(retailerCode, "retailerCode");
        Objects.requireNonNull(websiteUrl, "websiteUrl");
        Objects.requireNonNull(triggerType, "triggerType");
    }
}
