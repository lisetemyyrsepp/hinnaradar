package ee.hinnaradar.backend;

import ee.hinnaradar.backend.collection.CollectionOwnershipException;
import ee.hinnaradar.backend.collection.execution.CollectionExecutionResult;
import ee.hinnaradar.backend.collection.execution.CollectionExecutionService;
import ee.hinnaradar.backend.collection.execution.RetailerCollectorRegistry;
import ee.hinnaradar.backend.collection.http.CollectionHttpClient;
import ee.hinnaradar.backend.collection.retailer.barbora.BarboraFixtureCollector;
import ee.hinnaradar.backend.persistence.enums.CollectionStatus;
import ee.hinnaradar.backend.persistence.enums.CollectionTriggerType;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.verifyNoInteractions;

@SpringBootTest(properties = {
        "hinnaradar.collection.rimi.enabled=false",
        "hinnaradar.collection.scheduling.enabled=false",
        "hinnaradar.collection.recovery.enabled=false"
})
@Import(BarboraFixtureIntegrationTests.FixtureConfiguration.class)
@Testcontainers
class BarboraFixtureIntegrationTests {
    @Container @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18");

    @Autowired JdbcTemplate jdbc;
    @Autowired CollectionExecutionService execution;
    @Autowired RetailerCollectorRegistry registry;
    @Autowired FixtureFile fixture;
    @MockitoBean CollectionHttpClient http;

    private Long retailer;

    @TestConfiguration(proxyBeanMethods = false)
    static class FixtureConfiguration {
        @Bean(destroyMethod = "close")
        FixtureFile fixtureFile() throws IOException { return new FixtureFile(); }

        @Bean
        BarboraFixtureCollector barboraFixtureCollector(FixtureFile fixture) {
            return new BarboraFixtureCollector(fixture.path);
        }
    }

    static final class FixtureFile implements AutoCloseable {
        final Path path;
        FixtureFile() throws IOException { path = Files.createTempFile("hinnaradar-barbora-", ".html"); }
        void write(String html) throws IOException { Files.writeString(path, html, StandardCharsets.UTF_8); }
        @Override public void close() throws IOException { Files.deleteIfExists(path); }
    }

    @BeforeEach void setup() {
        // Only this isolated PostgreSQL Testcontainer is modified. No migration.
        jdbc.update("""
                insert into retailers (name, code, website_url, active, collection_enabled)
                values ('Barbora', 'barbora', 'https://barbora.ee', true, false)
                on conflict (code) do nothing
                """);
        retailer = jdbc.queryForObject("select id from retailers where code='barbora'", Long.class);
        assertTrue(registry.hasCollector("barbora"));
        assertFalse(registry.requireCollector("barbora").supportsScheduling());
        assertFalse(jdbc.queryForObject("select collection_enabled from retailers where id=?",
                Boolean.class, retailer));
    }

    @AfterEach void cleanup() throws Exception {
        try {
            if (retailer != null) {
                jdbc.update("delete from price_observations where retailer_id=?", retailer);
                jdbc.update("delete from retailer_products where retailer_id=?", retailer);
                jdbc.update("delete from collection_runs where retailer_id=?", retailer);
                jdbc.update("update retailers set collection_enabled=false where id=?", retailer);
            }
            verifyNoInteractions(http);
        } finally {
            fixture.close();
        }
    }

    private void enable() {
        jdbc.update("update retailers set active=true, collection_enabled=true where id=?", retailer);
    }
    private CollectionExecutionResult run() { return execution.execute(retailer, CollectionTriggerType.MANUAL); }
    private long count(String table) {
        return jdbc.queryForObject("select count(*) from " + table + " where retailer_id=?", Long.class, retailer);
    }

    private Long latestRunId() {
        return jdbc.queryForObject("select id from collection_runs where retailer_id=? order by id desc limit 1", Long.class, retailer);
    }

    @Test void disabledRetailerDoesNotStartRun() {
        assertThrows(IllegalStateException.class, this::run);
        assertEquals(0L, count("collection_runs"));
        assertEquals(0L, count("retailer_products"));
    }

    @Test void scheduledTriggerCannotIngestFixture() throws Exception {
        enable();
        fixture.write(page(1, ordinary("000000000000000001", "1.25")));
        assertThrows(CollectionOwnershipException.class, () -> execution.executeDue(retailer));
        assertEquals(0L, count("collection_runs"));
        var result = execution.execute(retailer, CollectionTriggerType.SCHEDULED);
        assertEquals(CollectionStatus.FAILED, result.status());
        assertEquals(0L, count("retailer_products"));
        assertEquals(0L, count("price_observations"));
    }

    @Test void repeatedAndChangedPricesUseSharedHistoricalIngestion() throws Exception {
        enable();
        fixture.write(page(1, ordinary("000000000000000001", "1.25")));
        var first = run();
        assertEquals(CollectionStatus.SUCCESS, first.status());
        assertEquals(1, first.productsCreated());
        assertEquals(1, first.observationsCreated());
        var second = run();
        assertEquals(CollectionStatus.SUCCESS, second.status());
        assertEquals(0, second.productsCreated());
        assertEquals(0, second.observationsCreated());
        assertEquals(1L, count("price_observations"));
        assertEquals(latestRunId(), jdbc.queryForObject(
                "select last_verified_collection_run_id from price_observations where retailer_id=?", Long.class, retailer));
        fixture.write(page(1, ordinary("000000000000000001", "1.35")));
        var third = run();
        assertEquals(CollectionStatus.SUCCESS, third.status());
        assertEquals(1, third.observationsCreated());
        assertEquals(1L, count("retailer_products"));
        assertEquals(2L, count("price_observations"));
        assertEquals(2L, jdbc.queryForObject("""
                select count(*) from price_observations where retailer_id=?
                and partial_coverage and loyalty_price is null and deposit_amount is null
                """, Long.class, retailer));
        var prices = jdbc.queryForList("""
                select selling_price from price_observations where retailer_id=? order by id
                """, BigDecimal.class, retailer);
        assertEquals(0, new BigDecimal("1.25").compareTo(prices.get(0)));
        assertEquals(0, new BigDecimal("1.35").compareTo(prices.get(1)));
        assertEquals("000000000000000001", jdbc.queryForObject(
                "select external_product_id from retailer_products where retailer_id=?", String.class, retailer));
        assertNull(jdbc.queryForObject(
                "select original_barcode from retailer_products where retailer_id=?", String.class, retailer));
        assertEquals("Sünteetiline piim 1L", jdbc.queryForObject(
                "select original_name from retailer_products where retailer_id=?", String.class, retailer));
    }

    @Test void promotionsAndIncompleteSnapshotCannotBecomeOrdinaryPrices() throws Exception {
        enable();
        fixture.write(page(3, ordinary("000000000000000001", "1.25") + loyalty()));
        var result = run();
        assertEquals(CollectionStatus.PARTIAL_SUCCESS, result.status());
        assertEquals(2, result.productsDiscovered());
        assertEquals(1, result.observationsCreated());
        // One incomplete price and one incomplete catalogue error.
        assertEquals(2, result.errorCount());
        assertEquals(2L, count("retailer_products"));
        assertEquals(1L, count("price_observations"));
        assertEquals(0L, jdbc.queryForObject("""
                select count(*) from price_observations po join retailer_products rp on rp.id=po.retailer_product_id
                where po.retailer_id=? and rp.external_product_id='000000000000000002'
                """, Long.class, retailer));
    }

    @Test void optionalRealSnapshotPersists55PricesWithoutClaimingFullCoverage() throws Exception {
        String sample = System.getProperty("hinnaradar.barbora.sample");
        Assumptions.assumeTrue(sample != null && !sample.isBlank(), "Optional local real HTML sample");
        Files.copy(Path.of(sample), fixture.path, StandardCopyOption.REPLACE_EXISTING);
        enable();
        var first = run();
        assertEquals(CollectionStatus.PARTIAL_SUCCESS, first.status());
        assertEquals(60, first.productsDiscovered());
        assertEquals(60, first.productsCreated());
        assertEquals(55, first.observationsCreated());
        assertEquals(6, first.errorCount());
        assertEquals(60L, count("retailer_products"));
        assertEquals(55L, count("price_observations"));
        assertEquals(55L, jdbc.queryForObject("""
                select count(*) from price_observations where retailer_id=? and partial_coverage
                and selling_price is not null and loyalty_price is null and deposit_amount is null
                """, Long.class, retailer));
        assertEquals(0L, jdbc.queryForObject("""
                select count(*) from retailer_products where retailer_id=? and original_barcode is not null
                """, Long.class, retailer));
        var known = jdbc.queryForObject("""
                select po.selling_price from price_observations po join retailer_products rp on rp.id=po.retailer_product_id
                where po.retailer_id=? and rp.external_product_id='000000000001191624'
                """, BigDecimal.class, retailer);
        assertEquals(0, new BigDecimal("1.05").compareTo(known));
        var again = run();
        assertEquals(CollectionStatus.PARTIAL_SUCCESS, again.status());
        assertEquals(0, again.observationsCreated());
        assertEquals(55L, count("price_observations"));
        assertEquals(55L, jdbc.queryForObject("""
                select count(*) from price_observations where retailer_id=? and last_verified_collection_run_id=?
                """, Long.class, retailer, latestRunId()));
        System.out.printf("BARBORA PERSISTENCE: discovered=%d prices=%d incompleteErrors=%d repeatNewPrices=%d status=%s%n",
                first.productsDiscovered(), first.observationsCreated(), first.errorCount(),
                again.observationsCreated(), first.status());
    }

    private static String page(int total, String cards) {
        return """
                <div data-cnstrc-browse="true" data-cnstrc-filter-name="group_id"
                     data-cnstrc-filter-value="6QPD" data-cnstrc-num-results="%d">%s</div>
                """.formatted(total, cards);
    }

    private static String card(String id, String amount, String label) {
        return """
                <div data-product-id="%s">
                  <div data-cnstrc-item-id="%s" data-cnstrc-item-name="Sünteetiline piim 1L" data-cnstrc-item-price="%s">
                    <h3><a href="/p/synthetic-%s"><span id="category-product-title-%s">Sünteetiline piim 1L</span></a></h3>
                    <div itemprop="offers">
                      <meta itemprop="price" content="%s">
                      <meta itemprop="priceCurrency" content="EUR">
                      <meta itemprop="availability" content="https://schema.org/InStock">
                      %s
                    </div>
                  </div>
                </div>
                """.formatted(id, id, amount, id, id, amount, label);
    }

    private static String ordinary(String id, String amount) {
        String comma = amount.replace('.', ',');
        return card(id, amount, """
                <div aria-label="hind: %s€, liitri kohta hind: %s€/l"><div data-promo="false">%s€</div></div>
                """.formatted(comma, comma, amount));
    }

    private static String loyalty() {
        return card("000000000000000002", "0.95", """
                <div aria-label="Hind Aitäh kaardiga: 0,95€, liitri kohta Hind Aitäh kaardiga: 0,95€/l">0.95€</div>
                <div aria-label="Tavahind hind: 1,25€, Tavahind liitri kohta hind: 1,25€/l">1.25€</div>
                """);
    }
}
