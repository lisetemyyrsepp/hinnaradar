package ee.hinnaradar.backend;

import ee.hinnaradar.backend.collection.execution.RetailerCollectorRegistry;
import ee.hinnaradar.backend.collection.retailer.barbora.BarboraFixtureCollector;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Testcontainers
class BarboraProductionSafeguardTests {
    @Container @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18");
    @Autowired RetailerCollectorRegistry registry;
    @Autowired ApplicationContext context;
    @Autowired JdbcTemplate jdbc;

    @Test void noBarboraCollectorOrEnabledBarboraRetailerByDefault() {
        assertFalse(registry.hasCollector("barbora"));
        assertTrue(context.getBeansOfType(BarboraFixtureCollector.class).isEmpty());
        assertEquals(0L, jdbc.queryForObject(
                "select count(*) from retailers where code='barbora' and collection_enabled", Long.class));
    }
}
