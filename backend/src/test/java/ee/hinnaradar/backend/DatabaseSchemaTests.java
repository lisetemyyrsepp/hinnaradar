
package ee.hinnaradar.backend;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Testcontainers
@Transactional
class DatabaseSchemaTests {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres =
            new PostgreSQLContainer("postgres:18");

    @Autowired
    private JdbcTemplate jdbc;

    // Migration and schema validation

    @Test
    void allFlywayMigrationsAreApplied() {
        List<String> versions = jdbc.queryForList("""
                SELECT version
                FROM flyway_schema_history
                WHERE success = true
                ORDER BY installed_rank
                """, String.class);

        assertEquals(
                List.of("1", "2", "3", "4", "5", "6", "7"),
                versions
        );
    }

    @Test
    void allDomainTablesExist() {
        List<String> tables = jdbc.queryForList("""
                SELECT table_name
                FROM information_schema.tables
                WHERE table_schema = 'public'
                  AND table_type = 'BASE TABLE'
                  AND table_name <> 'flyway_schema_history'
                ORDER BY table_name
                """, String.class);

        assertEquals(List.of(
                "brands",
                "categories",
                "collection_runs",
                "price_observations",
                "product_identifiers",
                "products",
                "retailer_products",
                "retailers"
        ), tables);
    }

    // Retailer integrity

    @Test
    void duplicateRetailerCodeIsRejected() {
        createRetailer("TEST");

        assertSqlState("23505",
                () -> createRetailer("TEST"));
    }

    @Test
    void invalidCollectionIntervalIsRejected() {
        assertSqlState("23514", () -> jdbc.update("""
                INSERT INTO retailers
                    (name, code, website_url,
                     collection_interval_minutes)
                VALUES ('Test', 'TEST',
                        'https://example.com', 0)
                """));
    }

    // Product integrity

    @Test
    void negativeProductQuantityIsRejected() {
        assertSqlState("23514", () -> jdbc.update("""
                INSERT INTO products
                    (name, normalized_name,
                     quantity, quantity_unit)
                VALUES ('Milk', 'milk', -1, 'L')
                """));
    }

    @Test
    void productQuantityWithoutUnitIsRejected() {
        assertSqlState("23514", () -> jdbc.update("""
                INSERT INTO products
                    (name, normalized_name, quantity)
                VALUES ('Milk', 'milk', 1)
                """));
    }

    @Test
    void invalidPackCountIsRejected() {
        assertSqlState("23514", () -> jdbc.update("""
                INSERT INTO products
                    (name, normalized_name, pack_count)
                VALUES ('Milk', 'milk', 0)
                """));
    }

    @Test
    void invalidBrandReferenceIsRejected() {
        assertSqlState("23503", () -> jdbc.update("""
                INSERT INTO products
                    (name, normalized_name, brand_id)
                VALUES ('Milk', 'milk', -1)
                """));
    }

    // Product identifier integrity

    @Test
    void duplicateGtinIsRejected() {
        long productId = createProduct();

        createIdentifier(productId, "04740000000010");

        assertSqlState("23505", () ->
                createIdentifier(
                        productId, "04740000000010"));
    }

    @Test
    void invalidGtinFormatIsRejected() {
        long productId = createProduct();

        assertSqlState("23514", () ->
                createIdentifier(productId, "12345"));
    }

    // Retailer product integrity

    @Test
    void unmatchedRetailerProductIsAllowed() {
        long retailerId = createRetailer("TEST");
        long listingId = createListing(retailerId);

        assertNull(jdbc.queryForObject("""
                SELECT product_id
                FROM retailer_products
                WHERE id = ?
                """, Long.class, listingId));

        assertEquals("UNMATCHED",
                jdbc.queryForObject("""
                        SELECT matching_status
                        FROM retailer_products
                        WHERE id = ?
                        """, String.class, listingId));
    }

    @Test
    void duplicateRetailerListingIsRejected() {
        long retailerId = createRetailer("TEST");

        createListing(retailerId);

        assertSqlState("23505",
                () -> createListing(retailerId));
    }

    @Test
    void matchedListingWithoutProductIsRejected() {
        long retailerId = createRetailer("TEST");
        long listingId = createListing(retailerId);

        assertSqlState("23514", () -> jdbc.update("""
                UPDATE retailer_products
                SET matching_status = 'MATCHED'
                WHERE id = ?
                """, listingId));
    }

    // Collection run integrity

    @Test
    void concurrentCollectionForSameRetailerIsRejected() {
        long retailerId = createRetailer("TEST");

        createCollectionRun(retailerId);

        assertSqlState("23505",
                () -> createCollectionRun(retailerId));
    }

    @Test
    void differentRetailersCanCollectConcurrently() {
        long retailerA = createRetailer("TEST-A");
        long retailerB = createRetailer("TEST-B");

        createCollectionRun(retailerA);
        createCollectionRun(retailerB);

        assertEquals(2, jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM collection_runs
                WHERE status = 'RUNNING'
                """, Integer.class));
    }

    @Test
    void newCollectionCanStartAfterPreviousRunFinishes() {
        long retailerId = createRetailer("TEST");
        long runId = createCollectionRun(retailerId);

        jdbc.update("""
                UPDATE collection_runs
                SET status = 'SUCCESS',
                    finished_at = CURRENT_TIMESTAMP
                WHERE id = ?
                """, runId);

        assertTrue(createCollectionRun(retailerId) > 0);
    }

    @Test
    void invalidCollectionLeaseIsRejected() {
        long retailerId = createRetailer("TEST");
        long runId = createCollectionRun(retailerId);

        assertSqlState("23514", () -> jdbc.update("""
                UPDATE collection_runs
                SET lease_expires_at = last_heartbeat_at
                WHERE id = ?
                """, runId));
    }

    // Price observation integrity

    @Test
    void validPriceObservationIsAllowed() {
        long observationId = createObservationFixture();

        assertEquals("EUR", jdbc.queryForObject("""
                SELECT currency
                FROM price_observations
                WHERE id = ?
                """, String.class, observationId));
    }

    @Test
    void negativeSellingPriceIsRejected() {
        long observationId = createObservationFixture();

        assertSqlState("23514", () -> jdbc.update("""
                UPDATE price_observations
                SET selling_price = -1
                WHERE id = ?
                """, observationId));
    }

    @Test
    void missingPriceIsAllowed() {
        long observationId = createObservationFixture();

        jdbc.update("""
                UPDATE price_observations
                SET selling_price = NULL
                WHERE id = ?
                """, observationId);

        assertNull(jdbc.queryForObject("""
                SELECT selling_price
                FROM price_observations
                WHERE id = ?
                """, java.math.BigDecimal.class,
                observationId));
    }

    @Test
    void unitPriceWithoutUnitIsRejected() {
        long observationId = createObservationFixture();

        assertSqlState("23514", () -> jdbc.update("""
                UPDATE price_observations
                SET unit_price = 1.99,
                    unit_price_unit = NULL
                WHERE id = ?
                """, observationId));
    }

    @Test
    void duplicateObservationWithinRunIsRejected() {
        long retailerId = createRetailer("TEST");
        long listingId = createListing(retailerId);
        long runId = createCollectionRun(retailerId);

        createObservation(retailerId, listingId, runId);

        assertSqlState("23505", () ->
                createObservation(
                        retailerId, listingId, runId));
    }

    // Cross-retailer integrity

    @Test
    void observationCannotReferenceAnotherRetailersListing() {
        long retailerA = createRetailer("TEST-A");
        long retailerB = createRetailer("TEST-B");

        long listingId = createListing(retailerB);
        long runId = createCollectionRun(retailerA);

        assertSqlState("23503", () ->
                createObservation(
                        retailerA, listingId, runId));
    }

    @Test
    void observationCannotReferenceAnotherRetailersRun() {
        long retailerA = createRetailer("TEST-A");
        long retailerB = createRetailer("TEST-B");

        long listingId = createListing(retailerA);
        long runId = createCollectionRun(retailerB);

        assertSqlState("23503", () ->
                createObservation(
                        retailerA, listingId, runId));
    }

    @Test
    void verificationCannotReferenceAnotherRetailersRun() {
        long observationId = createObservationFixture();
        long retailerB = createRetailer("TEST-B");
        long runId = createCollectionRun(retailerB);

        assertSqlState("23503", () -> jdbc.update("""
                UPDATE price_observations
                SET last_verified_collection_run_id = ?
                WHERE id = ?
                """, runId, observationId));
    }

    // Historical product context

    @Test
    void invalidHistoricalQuantityIsRejected() {
        long observationId = createObservationFixture();

        assertSqlState("23514", () -> jdbc.update("""
                UPDATE price_observations
                SET quantity_at_observation = -1,
                    quantity_unit_at_observation = 'L'
                WHERE id = ?
                """, observationId));
    }

    @Test
    void invalidHistoricalProductReferenceIsRejected() {
        long observationId = createObservationFixture();

        assertSqlState("23503", () -> jdbc.update("""
                UPDATE price_observations
                SET product_id_at_observation = -1
                WHERE id = ?
                """, observationId));
    }

    @Test
    void referencedHistoricalProductCannotBeDeleted() {
        long observationId = createObservationFixture();
        long productId = createProduct();

        jdbc.update("""
                UPDATE price_observations
                SET product_id_at_observation = ?
                WHERE id = ?
                """, productId, observationId);

        assertSqlState("23001", () -> jdbc.update("""
                DELETE FROM products WHERE id = ?
                """, productId));
    }

    @Test
    void historicalQuantitySurvivesProductQuantityChange() {
        long observationId = createObservationFixture();
        long productId = createProduct();

        jdbc.update("""
                UPDATE price_observations
                SET product_id_at_observation = ?,
                    quantity_at_observation = 1,
                    quantity_unit_at_observation = 'L',
                    pack_count_at_observation = 1
                WHERE id = ?
                """, productId, observationId);

        jdbc.update("""
                UPDATE products
                SET quantity = 0.9
                WHERE id = ?
                """, productId);

        assertEquals(0, jdbc.queryForObject("""
                SELECT quantity_at_observation
                FROM price_observations
                WHERE id = ?
                """, java.math.BigDecimal.class,
                        observationId)
                .compareTo(java.math.BigDecimal.ONE));
    }

    // Test fixture helpers

    private long createRetailer(String code) {
        return jdbc.queryForObject("""
                INSERT INTO retailers
                    (name, code, website_url)
                VALUES (?, ?, 'https://example.com')
                RETURNING id
                """, Long.class, code, code);
    }

    private long createProduct() {
        return jdbc.queryForObject("""
                INSERT INTO products
                    (name, normalized_name,
                     quantity, quantity_unit)
                VALUES ('Test Milk', 'test milk', 1, 'L')
                RETURNING id
                """, Long.class);
    }

    private void createIdentifier(long productId, String gtin) {
        jdbc.update("""
                INSERT INTO product_identifiers
                    (product_id, identifier_type,
                     identifier_value)
                VALUES (?, 'GTIN', ?)
                """, productId, gtin);
    }

    private long createListing(long retailerId) {
        return jdbc.queryForObject("""
                INSERT INTO retailer_products
                    (retailer_id, external_product_id,
                     original_name, first_seen_at, last_seen_at)
                VALUES (?, 'TEST-001', 'Test Milk',
                        CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                RETURNING id
                """, Long.class, retailerId);
    }

    private long createCollectionRun(long retailerId) {
        return jdbc.queryForObject("""
                INSERT INTO collection_runs
                    (retailer_id, trigger_type, started_at,
                     last_heartbeat_at, lease_expires_at)
                VALUES (?, 'MANUAL', CURRENT_TIMESTAMP,
                        CURRENT_TIMESTAMP,
                        CURRENT_TIMESTAMP + INTERVAL '5 minutes')
                RETURNING id
                """, Long.class, retailerId);
    }

    private long createObservation(
            long retailerId, long listingId, long runId) {

        return jdbc.queryForObject("""
                INSERT INTO price_observations
                    (retailer_id, retailer_product_id,
                     collection_run_id,
                     last_verified_collection_run_id,
                     price_basis, selling_price,
                     observed_at, last_verified_at)
                VALUES (?, ?, ?, ?, 'PACKAGE', 1.49,
                        CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                RETURNING id
                """, Long.class,
                retailerId, listingId, runId, runId);
    }

    private long createObservationFixture() {
        long retailerId = createRetailer("TEST");
        long listingId = createListing(retailerId);
        long runId = createCollectionRun(retailerId);

        return createObservation(
                retailerId, listingId, runId);
    }

    private void assertSqlState(
            String expectedState, Runnable operation) {

        DataAccessException exception = assertThrows(
                DataAccessException.class,
                operation::run
        );

        SQLException sqlException = assertInstanceOf(
                SQLException.class,
                exception.getMostSpecificCause()
        );

        assertEquals(
                expectedState,
                sqlException.getSQLState()
        );
    }
}
