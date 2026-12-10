package ee.hinnaradar.backend;

import ee.hinnaradar.backend.collection.CollectionOwnershipException;
import ee.hinnaradar.backend.collection.CollectionOwnershipService;
import ee.hinnaradar.backend.collection.execution.RetailerCollectorRegistry;
import ee.hinnaradar.backend.persistence.entity.Retailer;
import ee.hinnaradar.backend.persistence.enums.CollectionTriggerType;
import ee.hinnaradar.backend.persistence.repository.RetailerRepository;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Testcontainers
class RetailerConfigurationTests {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres =
            new PostgreSQLContainer("postgres:18");

    private static final Map<String, String> EXPECTED_NAMES =
            Map.of(
                    "rimi", "Rimi",
                    "selver", "Selver",
                    "prisma", "Prisma",
                    "maxima", "Maxima",
                    "coop", "Coop",
                    "lidl", "Lidl");

    private static final Map<String, String> EXPECTED_WEBSITES =
            Map.of(
                    "rimi", "https://www.rimi.ee",
                    "selver", "https://www.selver.ee",
                    "prisma", "https://www.prismamarket.ee",
                    "maxima", "https://www.maxima.ee",
                    "coop", "https://www.coop.ee",
                    "lidl", "https://www.lidl.ee");

    @Autowired
    private RetailerRepository retailers;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Flyway flyway;

    @Autowired
    private CollectionOwnershipService ownership;

    private Retailer retailer(String code) {
        return retailers.findByCode(code).orElseThrow();
    }

    @Test
    void initialRetailersAreCreated() {
        for (String code : EXPECTED_NAMES.keySet()) {
            assertTrue(retailers.existsByCode(code), code);
            assertNotNull(retailer(code).getId());
        }
    }

    @Test
    void initialRetailerNamesAreCorrect() {
        EXPECTED_NAMES.forEach((code, name) ->
                assertEquals(name, retailer(code).getName(), code));
    }

    @Test
    void initialRetailerWebsitesAreCorrect() {
        EXPECTED_WEBSITES.forEach((code, website) ->
                assertEquals(
                        website,
                        retailer(code).getWebsiteUrl(),
                        code));
    }

    @Test
    void initialRetailersAreActive() {
        for (String code : EXPECTED_NAMES.keySet()) {
            assertTrue(retailer(code).isActive(), code);
        }
    }

    @Test
    void initialCollectionIsDisabled() {
        for (String code : EXPECTED_NAMES.keySet()) {
            assertFalse(
                    retailer(code).isCollectionEnabled(),
                    code);
        }
    }

    @Test
    void initialCollectionIntervalsAreSixtyMinutes() {
        for (String code : EXPECTED_NAMES.keySet()) {
            assertEquals(
                    60,
                    retailer(code).getCollectionIntervalMinutes(),
                    code);
        }
    }

    @Test
    void initialRetailersHavePersistenceTimestamps() {
        for (String code : EXPECTED_NAMES.keySet()) {
            Retailer retailer = retailer(code);

            assertNotNull(retailer.getCreatedAt());
            assertNotNull(retailer.getUpdatedAt());

            assertFalse(
                    retailer.getUpdatedAt()
                            .isBefore(retailer.getCreatedAt()));
        }
    }

    @Test
    void retailerCodesAreUnique() {
        for (String code : EXPECTED_NAMES.keySet()) {
            Long count = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM retailers WHERE code = ?",
                    Long.class,
                    code);

            assertEquals(1L, count.longValue(), code);
        }
    }

    @Test
    void retailerCodesAreCaseSensitive() {
        assertTrue(retailers.existsByCode("rimi"));
        assertFalse(retailers.existsByCode("RIMI"));
    }

    @Test
    void activeRetailerQueryIncludesInitialCatalogue() {
        List<String> codes = retailers
                .findAllByActiveTrueOrderByNameAscIdAsc()
                .stream()
                .map(Retailer::getCode)
                .toList();

        assertTrue(codes.containsAll(EXPECTED_NAMES.keySet()));
    }

    @Test
    void collectionEligibleQueryExcludesInitialCatalogue() {
        List<String> codes = retailers
                .findAllByActiveTrueAndCollectionEnabledTrueOrderByIdAsc()
                .stream()
                .map(Retailer::getCode)
                .toList();

        for (String code : EXPECTED_NAMES.keySet()) {
            assertFalse(codes.contains(code), code);
        }
    }

    @Test
    void disabledRetailersCannotAcquireOwnership() {
        for (String code : EXPECTED_NAMES.keySet()) {
            Long id = retailer(code).getId();

            assertThrows(
                    CollectionOwnershipException.class,
                    () -> ownership.acquire(
                            id,
                            CollectionTriggerType.MANUAL),
                    code);
        }
    }

    @Test
    void emptyRegistryRejectsInitialRetailers() {
        RetailerCollectorRegistry registry =
                new RetailerCollectorRegistry(List.of());

        for (String code : EXPECTED_NAMES.keySet()) {
            assertFalse(registry.hasCollector(code), code);
        }
    }

    @Test
    void repeatedFlywayMigrationDoesNotDuplicateRetailers() {
        long countBefore = retailers.count();

        assertEquals(0, flyway.migrate().migrationsExecuted);

        assertEquals(countBefore, retailers.count());
    }

    @Test
    void configurationChangesSurviveRepeatedFlywayMigration() {
        Retailer original = retailer("rimi");

        Long id = original.getId();
        int originalInterval =
                original.getCollectionIntervalMinutes();

        try {
            original.setCollectionIntervalMinutes(120);
            retailers.saveAndFlush(original);

            assertEquals(0, flyway.migrate().migrationsExecuted);

            Retailer reloaded = retailer("rimi");

            assertEquals(id, reloaded.getId());
            assertEquals(
                    120,
                    reloaded.getCollectionIntervalMinutes());
        } finally {
            Retailer restored = retailer("rimi");

            restored.setCollectionIntervalMinutes(originalInterval);
            retailers.saveAndFlush(restored);
        }
    }

    @Test
    void collectionEligibilityCanBeConfiguredPersistently() {
        Retailer original = retailer("selver");
        boolean originalEnabled = original.isCollectionEnabled();

        try {
            original.setCollectionEnabled(true);
            retailers.saveAndFlush(original);

            assertTrue(retailer("selver").isCollectionEnabled());

            assertTrue(retailers
                    .findAllByActiveTrueAndCollectionEnabledTrueOrderByIdAsc()
                    .stream()
                    .anyMatch(r -> r.getCode().equals("selver")));
        } finally {
            Retailer restored = retailer("selver");

            restored.setCollectionEnabled(originalEnabled);
            retailers.saveAndFlush(restored);
        }
    }
}
