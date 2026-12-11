package ee.hinnaradar.backend;

import ee.hinnaradar.backend.collection.execution.RetailerCollectorRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Testcontainers
class RimiProductionSafeguardTests {
    @Container @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18");
    @Autowired RetailerCollectorRegistry registry;
    @Autowired JdbcTemplate jdbc;

    @Test
    void fixtureCollectorIsNotRegisteredAndRetailerIsDisabled() {
        assertFalse(registry.hasCollector("rimi"));
        assertEquals(Boolean.FALSE, jdbc.queryForObject(
                "SELECT collection_enabled FROM retailers WHERE code = 'rimi'", Boolean.class));
    }
}