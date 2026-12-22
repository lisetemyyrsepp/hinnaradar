package ee.hinnaradar.backend;

import ee.hinnaradar.backend.collection.CollectionOwnershipService;
import ee.hinnaradar.backend.collection.ingestion.CollectedPriceState;
import ee.hinnaradar.backend.collection.ingestion.CollectedProduct;
import ee.hinnaradar.backend.collection.ingestion.CollectionIngestionService;
import ee.hinnaradar.backend.collection.ingestion.PriceObservationOutcome;
import ee.hinnaradar.backend.matching.decision.ProductMatchingDecisionEngine.Outcome;
import ee.hinnaradar.backend.matching.decision.ProductMatchingDecisionEngine.Reason;
import ee.hinnaradar.backend.matching.persistence.ProductMatchingService;
import ee.hinnaradar.backend.matching.persistence.ProductMatchingService.AssociationStatus;
import ee.hinnaradar.backend.matching.persistence.ProductMatchingService.VerifiedFixedPackageIdentity;
import ee.hinnaradar.backend.persistence.enums.*;
import java.math.BigDecimal;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "hinnaradar.collection.scheduling.enabled=false")
@Testcontainers
class ProductMatchingPersistenceTests {
    @Container @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18");

    // Synthetic identity evidence exclusively for an isolated test database.
    private static final String GTIN = "4006381333931";
    private static final String CANONICAL = "04006381333931";
    @Autowired JdbcTemplate jdbc;
    @Autowired ProductMatchingService matching;
    @Autowired CollectionOwnershipService ownership;
    @Autowired CollectionIngestionService ingestion;
    @Autowired PlatformTransactionManager transactions;
    Long retailer, otherRetailer, product, listing;

    @BeforeEach void setup() {
        retailer = retailer("matching-fixture-a");
        otherRetailer = retailer("matching-fixture-b");
        product = product("Fixture milk 1 L", true);
        jdbc.update("insert into product_identifiers(product_id, identifier_type, identifier_value) values (?, 'GTIN', ?)",
                product, CANONICAL);
        listing = listing(retailer, "listing-1", "Fixture milk 1000 ml", GTIN);
    }

    @AfterEach void cleanup() {
        // This class owns a dedicated Testcontainers database.
        jdbc.update("delete from price_observations where retailer_id in (?, ?)", retailer, otherRetailer);
        jdbc.update("delete from retailer_products where retailer_id in (?, ?)", retailer, otherRetailer);
        jdbc.update("delete from collection_runs where retailer_id in (?, ?)", retailer, otherRetailer);
        jdbc.update("delete from product_identifiers where product_id in (select id from products where normalized_name like 'fixture %')");
        jdbc.update("delete from products where normalized_name like 'fixture %'");
        jdbc.update("delete from brands where normalized_name like 'fixture %'");
        jdbc.update("delete from retailers where id in (?, ?)", retailer, otherRetailer);
    }

    private Long retailer(String code) {
        return jdbc.queryForObject("""
                insert into retailers(name, code, website_url, collection_enabled)
                values (?, ?, 'https://example.invalid', true) returning id
                """, Long.class, code, code);
    }

    private Long product(String name, boolean active) {
        return jdbc.queryForObject("""
                insert into products(name, normalized_name, quantity, quantity_unit, active)
                values (?, lower(?), 1, 'L', ?) returning id
                """, Long.class, name, name, active);
    }

    private Long listing(long retailerId, String externalId, String name, String barcode) {
        return jdbc.queryForObject("""
                insert into retailer_products(retailer_id, external_product_id, original_name,
                    original_barcode, first_seen_at, last_seen_at)
                values (?, ?, ?, ?, current_timestamp, current_timestamp) returning id
                """, Long.class, retailerId, externalId, name, barcode);
    }

    private VerifiedFixedPackageIdentity evidence() {
        return new VerifiedFixedPackageIdentity(retailer, listing, product, GTIN);
    }

    private Long linkedProduct(long listingId) {
        return jdbc.queryForObject("select product_id from retailer_products where id=?", Long.class, listingId);
    }

    private String status() {
        return jdbc.queryForObject("select matching_status from retailer_products where id=?", String.class, listing);
    }

    private void assertUnmatched() {
        assertEquals("UNMATCHED", status());
        assertNull(linkedProduct(listing));
        assertNull(jdbc.queryForObject("select matching_method from retailer_products where id=?", String.class, listing));
        assertNull(jdbc.queryForObject("select matching_confidence from retailer_products where id=?", BigDecimal.class, listing));
    }

    @Test void storedBarcodeAndIdentifierAreNotProof() {
        var review = matching.review(listing);
        assertTrue(review.candidateSearchComplete());
        assertEquals(Outcome.REVIEW_REQUIRED, review.decision().outcome());
        assertEquals(Reason.ATTRIBUTE_REVIEW_ONLY, review.decision().reason());
        assertEquals(java.util.List.of(product), review.decision().candidateIds());
        assertUnmatched();
    }

    @Test void verifiedPairPersistsAndSecondCallIsIdempotent() {
        var result = matching.associateVerified(evidence());
        assertEquals(AssociationStatus.ASSOCIATED, result.status());
        assertEquals(product, result.associatedProductId());
        assertEquals(Reason.VERIFIED_GTIN_CORROBORATED, result.decision().reason());
        assertEquals("MATCHED", status());
        assertEquals(product, linkedProduct(listing));
        assertEquals("GTIN", jdbc.queryForObject("select matching_method from retailer_products where id=?", String.class, listing));
        assertEquals(new BigDecimal("1.0000"),
                jdbc.queryForObject("select matching_confidence from retailer_products where id=?", BigDecimal.class, listing));
        var updatedAt = jdbc.queryForObject("select updated_at from retailer_products where id=?", java.sql.Timestamp.class, listing);
        assertEquals(AssociationStatus.PRESERVED_EXISTING, matching.associateVerified(evidence()).status());
        assertEquals(updatedAt, jdbc.queryForObject("select updated_at from retailer_products where id=?", java.sql.Timestamp.class, listing));
        assertEquals(1L, jdbc.queryForObject("select count(*) from products where normalized_name like 'fixture %'", Long.class));
        assertEquals(1L, jdbc.queryForObject("select count(*) from product_identifiers where product_id=?", Long.class, product));
    }

    @Test void twoRetailersCanReferenceOneCanonicalProduct() {
        var second = listing(otherRetailer, "listing-2", "Fixture milk 1l", CANONICAL);
        assertEquals(AssociationStatus.ASSOCIATED, matching.associateVerified(evidence()).status());
        var result = matching.associateVerified(new VerifiedFixedPackageIdentity(otherRetailer, second, product, CANONICAL));
        assertEquals(AssociationStatus.ASSOCIATED, result.status());
        assertEquals(product, linkedProduct(second));
        assertEquals(product, linkedProduct(listing));
    }

    @Test void wrongCanonicalProductCannotBeLinked() {
        var different = product("Fixture milk 1 L", true);
        assertEquals(AssociationStatus.EVIDENCE_MISMATCH,
                matching.associateVerified(new VerifiedFixedPackageIdentity(retailer, listing, different, GTIN)).status());
        assertUnmatched();
    }

    @Test void missingBarcodeCannotBeTreatedAsVerified() {
        jdbc.update("update retailer_products set original_barcode=null where id=?", listing);
        assertEquals(AssociationStatus.EVIDENCE_MISMATCH, matching.associateVerified(evidence()).status());
        assertUnmatched();
    }

    @Test void wrongRetailerCannotWriteListing() {
        assertThrows(IllegalArgumentException.class, () -> matching.associateVerified(
                new VerifiedFixedPackageIdentity(otherRetailer, listing, product, GTIN)));
        assertUnmatched();
    }

    @Test void conflictingSizePreventsExactAssociation() {
        jdbc.update("update retailer_products set original_name='Fixture milk 500 ml' where id=?", listing);
        var result = matching.associateVerified(evidence());
        assertEquals(AssociationStatus.NOT_RECOMMENDED, result.status());
        assertEquals(Reason.GTIN_ATTRIBUTE_CONFLICT, result.decision().reason());
        assertUnmatched();
    }

    @Test void fixedMultipackUsesTotalNotPerPackQuantity() {
        jdbc.update("update products set name='Fixture milk 2x500 ml', pack_count=2 where id=?", product);
        jdbc.update("update retailer_products set original_name='Fixture milk 2 x 500 ml' where id=?", listing);
        assertEquals(AssociationStatus.ASSOCIATED, matching.associateVerified(evidence()).status());
        assertEquals(product, linkedProduct(listing));
    }

    @Test void explicitCanonicalPackConflictPreventsAssociation() {
        jdbc.update("update products set name='Fixture milk 2x500 ml' where id=?", product);
        jdbc.update("update retailer_products set original_name='Fixture milk 2x500 ml' where id=?", listing);
        var result = matching.associateVerified(evidence());
        assertEquals(AssociationStatus.NOT_RECOMMENDED, result.status());
        assertEquals(Reason.GTIN_ATTRIBUTE_CONFLICT, result.decision().reason());
        assertUnmatched();
    }

    @Test void inactiveAndVariableWeightProductsAreNotLinked() {
        jdbc.update("update products set active=false where id=?", product);
        assertTrue(matching.review(listing).decision().candidateIds().isEmpty());
        assertEquals(AssociationStatus.INACTIVE, matching.associateVerified(evidence()).status());
        jdbc.update("update products set active=true, variable_weight=true where id=?", product);
        var result = matching.associateVerified(evidence());
        assertEquals(AssociationStatus.NOT_RECOMMENDED, result.status());
        assertEquals(Reason.VARIABLE_WEIGHT_UNSUPPORTED, result.decision().reason());
        assertUnmatched();
    }

    @Test void inactiveRetailerOrListingCannotBeAssociated() {
        jdbc.update("update retailer_products set active=false where id=?", listing);
        assertEquals(AssociationStatus.INACTIVE, matching.associateVerified(evidence()).status());
        jdbc.update("update retailer_products set active=true where id=?", listing);
        jdbc.update("update retailers set active=false where id=?", retailer);
        assertEquals(AssociationStatus.INACTIVE, matching.associateVerified(evidence()).status());
        assertUnmatched();
    }

    @Test void conflictingExplicitBrandsPreventAssociation() {
        Long brand = jdbc.queryForObject("""
                insert into brands(name, normalized_name)
                values ('Fixture Brand A', 'fixture brand a') returning id
                """, Long.class);
        jdbc.update("update products set brand_id=? where id=?", brand, product);
        jdbc.update("update retailer_products set original_brand='Fixture Brand B' where id=?", listing);
        var result = matching.associateVerified(evidence());
        assertEquals(AssociationStatus.NOT_RECOMMENDED, result.status());
        assertEquals(Reason.GTIN_ATTRIBUTE_CONFLICT, result.decision().reason());
        assertUnmatched();
    }

    @Test void ambiguousReviewDoesNotWriteMatchingStatus() {
        product("Fixture milk 1 L", true);
        var review = matching.review(listing);
        assertTrue(review.candidateSearchComplete());
        assertEquals(Outcome.AMBIGUOUS, review.decision().outcome());
        assertEquals(2, review.decision().candidateIds().size());
        assertUnmatched();
    }

    @Test void existingManualLinkIsNeverReplaced() {
        var manualProduct = product("Fixture other milk 1 L", true);
        jdbc.update("""
                update retailer_products set product_id=?, matching_status='MATCHED',
                    matching_method='MANUAL', matching_confidence=0.8765 where id=?
                """, manualProduct, listing);
        assertEquals(AssociationStatus.PRESERVED_EXISTING, matching.associateVerified(evidence()).status());
        assertEquals(manualProduct, linkedProduct(listing));
        assertEquals("MANUAL", jdbc.queryForObject("select matching_method from retailer_products where id=?", String.class, listing));
        assertEquals(new BigDecimal("0.8765"),
                jdbc.queryForObject("select matching_confidence from retailer_products where id=?", BigDecimal.class, listing));
    }

    @Test void rejectionAndAmbiguityRemainUntouched() {
        for (String savedStatus : java.util.List.of("REJECTED", "AMBIGUOUS")) {
            jdbc.update("update retailer_products set matching_status=? where id=?", savedStatus, listing);
            assertEquals(AssociationStatus.PRESERVED_EXISTING, matching.associateVerified(evidence()).status());
            assertEquals(savedStatus, status());
            assertNull(linkedProduct(listing));
        }
    }

    @Test void incompleteCandidateSearchIsExplicit() {
        jdbc.update("""
                insert into products(name, normalized_name)
                select 'Fixture bulk ' || i, 'fixture bulk ' || i
                from generate_series(1, 500) as s(i)
                """);
        var review = matching.review(listing);
        assertFalse(review.candidateSearchComplete());
        assertEquals(501L, review.activeProducts());
        assertEquals(500, review.evaluatedProducts());
        assertUnmatched();
    }

    @Test void runningCollectionDefersAssociationAndHistoryStaysIntact() {
        var state = new CollectedPriceState(true, PriceBasis.PACKAGE, BigDecimal.ONE,
                QuantityUnit.L, 1, new BigDecimal("1.49"), null, null,
                null, null, null, AvailabilityStatus.IN_STOCK, null, null, null);
        var collected = new CollectedProduct("listing-1", "Fixture milk 1000 ml",
                null, null, null, "1 l", GTIN, null, null, state);
        Long first = ownership.acquire(retailer, CollectionTriggerType.MANUAL);
        var initial = ingestion.ingest(retailer, first, collected);
        assertEquals(PriceObservationOutcome.CREATED, initial.priceOutcome());
        assertEquals(AssociationStatus.COLLECTION_RUNNING, matching.associateVerified(evidence()).status());
        ownership.complete(first, CollectionStatus.SUCCESS, null);
        assertEquals(AssociationStatus.ASSOCIATED, matching.associateVerified(evidence()).status());
        Long second = ownership.acquire(retailer, CollectionTriggerType.MANUAL);
        var current = ingestion.ingest(retailer, second, collected);
        ownership.complete(second, CollectionStatus.SUCCESS, null);
        assertEquals(PriceObservationOutcome.CREATED, current.priceOutcome());
        assertNull(jdbc.queryForObject("select product_id_at_observation from price_observations where collection_run_id=?", Long.class, first));
        assertEquals(product, jdbc.queryForObject("select product_id_at_observation from price_observations where collection_run_id=?", Long.class, second));
        assertEquals(2L, jdbc.queryForObject("select count(*) from price_observations where retailer_product_id=?", Long.class, listing));
        assertEquals(product, linkedProduct(listing));
    }

    @Test void callerRollbackDoesNotLeavePartialAssociation() {
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            assertEquals(AssociationStatus.ASSOCIATED, matching.associateVerified(evidence()).status());
            tx.setRollbackOnly();
        });
        assertUnmatched();
    }

    @Test void concurrentCallsPersistOnlyOneAssociation() throws Exception {
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var a = pool.submit(() -> { start.await(); return matching.associateVerified(evidence()).status(); });
            var b = pool.submit(() -> { start.await(); return matching.associateVerified(evidence()).status(); });
            start.countDown();
            var statuses = java.util.List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
            assertTrue(statuses.contains(AssociationStatus.ASSOCIATED));
            assertTrue(statuses.contains(AssociationStatus.PRESERVED_EXISTING));
            assertEquals(product, linkedProduct(listing));
        } finally {
            pool.shutdownNow();
        }
    }
}
