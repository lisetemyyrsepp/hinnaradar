package ee.hinnaradar.backend;

import ee.hinnaradar.backend.collection.execution.CollectionExecutionService;
import ee.hinnaradar.backend.persistence.enums.CollectionStatus;
import ee.hinnaradar.backend.persistence.enums.CollectionTriggerType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "HINNARADAR_RIMI_LIVE", matches = "true")
@SpringBootTest(properties = {
    "hinnaradar.collection.rimi.enabled=true",
    "hinnaradar.collection.scheduling.enabled=false",
    "hinnaradar.collection.http.max-attempts=1",
    "hinnaradar.collection.http.min-request-interval=10s",
    "hinnaradar.collection.http.max-redirects=0"
})
@Testcontainers
class RimiLiveValidationTests {
    @Container @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18");
    @Autowired JdbcTemplate jdbc;
    @Autowired CollectionExecutionService execution;

    @Test void boundedLiveCollectionAndHistory() {
        Long retailer = jdbc.queryForObject("select id from retailers where code='rimi'", Long.class);
        assertFalse(jdbc.queryForObject("select collection_enabled from retailers where id=?", Boolean.class, retailer));
        jdbc.update("update retailers set collection_enabled=true where id=?", retailer);
        try {
            var first = execution.execute(retailer, CollectionTriggerType.MANUAL);
            System.out.println("Rimi first run: " + first);
            assertEquals(CollectionStatus.SUCCESS, first.status());
            assertTrue(first.productsCreated() > 0 && first.productsCreated() <= 20);
            assertEquals(first.productsCreated(), first.observationsCreated());
            assertTrue(count("select count(*) from price_observations where retailer_id=? and selling_price is not null", retailer) > 0);
            assertTrue(count("select count(*) from price_observations where retailer_id=? and unit_price is not null", retailer) > 0);
            assertEquals(0L, count("select count(*) from price_observations where retailer_id=? and (not partial_coverage or currency <> 'EUR')", retailer));
            long before = count("select count(*) from price_observations where retailer_id=?", retailer);
            var second = execution.execute(retailer, CollectionTriggerType.MANUAL);
            System.out.println("Rimi second run: " + second);
            assertEquals(CollectionStatus.SUCCESS, second.status());
            assertEquals(before + second.observationsCreated(), count("select count(*) from price_observations where retailer_id=?", retailer));
            assertTrue(count("select count(*) from price_observations where retailer_id=? and last_verified_collection_run_id=" + second.runId(), retailer) > 0);
            assertEquals(2L, count("select count(*) from collection_runs where retailer_id=? and status='SUCCESS' and finished_at is not null", retailer));
            assertEquals(0L, count("select count(*) from collection_runs where retailer_id=? and status='RUNNING'", retailer));
            jdbc.queryForList("select rp.external_product_id, rp.original_name, po.selling_price, po.unit_price, po.unit_price_unit, po.availability_status from price_observations po join retailer_products rp on rp.id=po.retailer_product_id where po.retailer_id=? and po.last_verified_collection_run_id=? order by rp.external_product_id", retailer, second.runId()).forEach(System.out::println);
        } finally {
            jdbc.update("update retailers set collection_enabled=false where id=?", retailer);
        }
    }
    private long count(String sql, Long retailer) {
        return jdbc.queryForObject(sql, Long.class, retailer);
    }
}
