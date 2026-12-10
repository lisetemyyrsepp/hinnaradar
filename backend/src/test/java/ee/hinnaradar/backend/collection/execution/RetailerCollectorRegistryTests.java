package ee.hinnaradar.backend.collection.execution;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RetailerCollectorRegistryTests {

    private RetailerCollector collector(String code) {

        return new RetailerCollector() {

            @Override
            public String retailerCode() {
                return code;
            }

            @Override
            public void collect(
                    CollectionContext context,
                    CollectedProductSink sink) {
            }
        };
    }

    @Test
    void resolvesRegisteredCollector() {

        RetailerCollector adapter = collector("rimi");

        RetailerCollectorRegistry registry =
                new RetailerCollectorRegistry(List.of(adapter));

        assertSame(adapter, registry.requireCollector("rimi"));
        assertTrue(registry.hasCollector("rimi"));
    }

    @Test
    void supportsMultipleRetailers() {

        RetailerCollector first = collector("rimi");
        RetailerCollector second = collector("selver");

        RetailerCollectorRegistry registry =
                new RetailerCollectorRegistry(
                        List.of(first, second));

        assertSame(first, registry.requireCollector("rimi"));
        assertSame(second, registry.requireCollector("selver"));
    }

    @Test
    void supportsEmptyRegistry() {

        RetailerCollectorRegistry registry =
                new RetailerCollectorRegistry(List.of());

        assertFalse(registry.hasCollector("rimi"));
    }

    @Test
    void rejectsUnknownCollector() {

        RetailerCollectorRegistry registry =
                new RetailerCollectorRegistry(List.of());

        assertThrows(IllegalStateException.class,
                () -> registry.requireCollector("unknown"));
    }

    @Test
    void rejectsDuplicateRegistration() {

        assertThrows(IllegalStateException.class,
                () -> new RetailerCollectorRegistry(
                        List.of(
                                collector("rimi"),
                                collector("rimi"))));
    }

    @Test
    void rejectsBlankRetailerCode() {

        assertThrows(IllegalArgumentException.class,
                () -> new RetailerCollectorRegistry(
                        List.of(collector(" "))));
    }

    @Test
    void rejectsNullRetailerCode() {

        assertThrows(IllegalArgumentException.class,
                () -> new RetailerCollectorRegistry(
                        List.of(collector(null))));
    }

    @Test
    void usesExactRetailerCodeMatching() {

        RetailerCollectorRegistry registry =
                new RetailerCollectorRegistry(
                        List.of(collector("rimi")));

        assertFalse(registry.hasCollector("RIMI"));
        assertFalse(registry.hasCollector(" rimi "));
    }
}
