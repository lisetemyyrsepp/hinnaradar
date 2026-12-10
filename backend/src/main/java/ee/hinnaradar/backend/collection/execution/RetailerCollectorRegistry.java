package ee.hinnaradar.backend.collection.execution;

import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Component
public class RetailerCollectorRegistry {

    private final Map<String, RetailerCollector> collectors;

    public RetailerCollectorRegistry(
            List<RetailerCollector> implementations) {

        Map<String, RetailerCollector> registered =
                new HashMap<>();

        for (RetailerCollector collector : implementations) {

            String code = collector.retailerCode();

            if (code == null || code.isBlank()) {
                throw new IllegalArgumentException(
                        "Collector retailer code is required");
            }

            if (registered.putIfAbsent(code, collector) != null) {
                throw new IllegalStateException(
                        "Duplicate retailer collector: " + code);
            }
        }

        this.collectors = Map.copyOf(registered);
    }

    public RetailerCollector requireCollector(String code) {

        Objects.requireNonNull(code, "code");

        RetailerCollector collector = collectors.get(code);

        if (collector == null) {
            throw new IllegalStateException(
                    "No collector registered for retailer: " + code);
        }

        return collector;
    }

    public boolean hasCollector(String code) {
        return collectors.containsKey(code);
    }
}
