package ee.hinnaradar.backend;

import ee.hinnaradar.backend.persistence.enums.AvailabilityStatus;
import ee.hinnaradar.backend.persistence.enums.CollectionStatus;
import ee.hinnaradar.backend.persistence.enums.PriceBasis;
import ee.hinnaradar.backend.persistence.enums.QuantityUnit;
import ee.hinnaradar.backend.persistence.repository.RetailerProductRepository;
import ee.hinnaradar.backend.persistence.repository.projection.LatestPriceComparisonRow;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "hinnaradar.collection.rimi.enabled=false",
        "hinnaradar.collection.scheduling.enabled=false",
        "hinnaradar.collection.recovery.enabled=false"
})
@Testcontainers
class PriceComparisonRepositoryTests {
    @Container @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18");

    private static final OffsetDateTime NOW = OffsetDateTime.of(
            2026, 12, 22, 12, 0, 0, 0, ZoneOffset.UTC);
    private static final OffsetDateTime OLD = NOW.minusHours(2);
    @Autowired JdbcTemplate jdbc;
    @Autowired RetailerProductRepository listings;
    Long product, other, retailerA, retailerB;

    @BeforeEach void setup() {
        product = product("price fixture milk");
        other = product("price fixture oat");
        retailerA = retailer("a");
        retailerB = retailer("b");
    }

    private Long product(String name) {
        return jdbc.queryForObject("""
                insert into products(name, normalized_name, quantity, quantity_unit, pack_count)
                values (?, ?, 1, 'L', 1) returning id
                """, Long.class, name, name);
    }

    private Long retailer(String suffix) {
        return jdbc.queryForObject("""
                insert into retailers(name, code, website_url)
                values (?, ?, 'https://example.invalid') returning id
                """, Long.class, "Price Fixture " + suffix, "price-fixture-" + suffix);
    }

    private Long listing(Long retailer, Long currentProduct, String key) {
        return jdbc.queryForObject("""
                insert into retailer_products(retailer_id, product_id, external_product_id,
                    original_name, product_url, matching_status, first_seen_at, last_seen_at)
                values (?, ?, ?, 'Price fixture listing', 'https://example.invalid/product',
                    ?, ?, ?) returning id
                """, Long.class, retailer, currentProduct, "price-fixture-" + key,
                currentProduct == null ? "UNMATCHED" : "MATCHED", OLD, NOW);
    }

    private Long run(Long retailer, OffsetDateTime time, String status) {
        return jdbc.queryForObject("""
                insert into collection_runs(retailer_id, status, trigger_type,
                    started_at, finished_at, last_heartbeat_at, lease_expires_at)
                values (?, ?, 'MANUAL', ?, ?, ?, ?) returning id
                """, Long.class, retailer, status, time.minusMinutes(1),
                time.plusSeconds(1), time, time.plusMinutes(1));
    }

    private Long observation(Long retailer, Long listing, Long historicalProduct,
                             OffsetDateTime observed, String selling, String availability) {
        return observation(retailer, listing, historicalProduct, observed, selling, availability, "SUCCESS");
    }

    private Long observation(Long retailer, Long listing, Long historicalProduct,
                             OffsetDateTime observed, String selling, String availability, String status) {
        Long run = run(retailer, observed, status);
        return jdbc.queryForObject("""
                insert into price_observations(retailer_id, retailer_product_id, collection_run_id,
                    last_verified_collection_run_id, product_id_at_observation,
                    quantity_at_observation, quantity_unit_at_observation, pack_count_at_observation,
                    price_basis, selling_price, availability_status, observed_at, last_verified_at)
                values (?, ?, ?, ?, ?, 1, 'L', 1, 'PACKAGE', ?, ?, ?, ?) returning id
                """, Long.class, retailer, listing, run, run, historicalProduct,
                selling == null ? null : new BigDecimal(selling), availability, observed, observed);
    }

    @AfterEach void cleanup() {
        jdbc.update("delete from price_observations where retailer_id in (select id from retailers where code like 'price-fixture-%')");
        jdbc.update("delete from collection_runs where retailer_id in (select id from retailers where code like 'price-fixture-%')");
        jdbc.update("delete from retailer_products where retailer_id in (select id from retailers where code like 'price-fixture-%')");
        jdbc.update("delete from products where normalized_name like 'price fixture %'");
        jdbc.update("delete from retailers where code like 'price-fixture-%'");
    }

    private Page<LatestPriceComparisonRow> page(Long productId, int page, int size) {
        return listings.findLatestComparisonRows(productId, PageRequest.of(page, size));
    }

    private List<LatestPriceComparisonRow> rows() {
        return page(product, 0, 100).getContent();
    }

    @Test void noListingsReturnsEmptyPage() {
        var result = page(product, 0, 20);
        assertEquals(0L, result.getTotalElements());
        assertTrue(result.getContent().isEmpty());
        assertTrue(page(Long.MAX_VALUE, 0, 20).getContent().isEmpty());
    }

    @Test void listingWithoutObservationIsRetainedWithNullObservationFields() {
        Long listing = listing(retailerA, product, "empty");
        var row = rows().getFirst();
        assertEquals(listing, row.listingId());
        assertEquals(retailerA, row.retailerId());
        assertEquals("price-fixture-a", row.retailerCode());
        assertEquals("Price Fixture a", row.retailerName());
        assertEquals("https://example.invalid/product", row.productUrl());
        assertEquals(NOW.toInstant(), row.listingLastSeenAt());
        assertNull(row.observationId());
        assertNull(row.productIdAtObservation());
        assertNull(row.sellingPrice());
        assertNull(row.availability());
        assertNull(row.observedAt());
        assertNull(row.lastVerifiedAt());
        assertNull(row.verificationRunStatus());
        assertNull(row.partialCoverage());
    }

    @Test void latestUnavailableObservationDoesNotFallBackToOlderPrice() {
        Long listing = listing(retailerA, product, "unavailable");
        observation(retailerA, listing, product, OLD, "0.99", "IN_STOCK");
        Long latest = observation(retailerA, listing, product, NOW, null, "UNAVAILABLE");
        assertEquals(1, rows().size());
        var row = rows().getFirst();
        assertEquals(latest, row.observationId());
        assertNull(row.sellingPrice());
        assertEquals(AvailabilityStatus.UNAVAILABLE, row.availability());
    }

    @Test void laterMismatchedHistoricalIdentityIsNotFilteredOut() {
        Long listing = listing(retailerA, product, "mismatch");
        observation(retailerA, listing, product, OLD, "1.25", "IN_STOCK");
        Long latest = observation(retailerA, listing, other, NOW, "1.50", "IN_STOCK");
        var row = rows().getFirst();
        assertEquals(latest, row.observationId());
        assertEquals(other, row.productIdAtObservation());
        assertTrue(page(other, 0, 20).getContent().isEmpty());
    }

    @Test void unconfirmedHistoricalIdentitySurvivesLeftJoin() {
        Long listing = listing(retailerA, product, "unconfirmed");
        observation(retailerA, listing, product, OLD, "1.25", "IN_STOCK");
        Long latest = observation(retailerA, listing, null, NOW, "1.50", "IN_STOCK");
        var row = rows().getFirst();
        assertEquals(latest, row.observationId());
        assertNull(row.productIdAtObservation());
        assertEquals(0, new BigDecimal("1.50").compareTo(row.sellingPrice()));
    }

    @Test void equalObservationTimestampsUseHigherId() {
        Long listing = listing(retailerA, product, "tie");
        Long first = observation(retailerA, listing, product, NOW, "1.00", "IN_STOCK");
        Long second = observation(retailerA, listing, product, NOW, "2.00", "IN_STOCK");
        assertTrue(second > first);
        assertEquals(List.of(second), rows().stream().map(LatestPriceComparisonRow::observationId).toList());
        // Count is distinct listings, not historical rows.
        assertEquals(1L, page(product, 0, 1).getTotalElements());
    }

    @Test void latestObservedStateWinsEvenWhenOlderStateWasVerifiedLater() {
        Long listing = listing(retailerA, product, "verification-time");
        Long first = observation(retailerA, listing, product, OLD, "1.00", "IN_STOCK");
        Long second = observation(retailerA, listing, product, NOW, "2.00", "IN_STOCK");
        Long verification = run(retailerA, NOW.plusMinutes(1), "SUCCESS");
        jdbc.update("""
                update price_observations set last_verified_collection_run_id=?, last_verified_at=?
                where id=?
                """, verification, NOW.plusMinutes(1), first);
        assertEquals(second, rows().getFirst().observationId());
    }

    @Test void inactiveListingsAreExcluded() {
        Long listing = listing(retailerA, product, "inactive-listing");
        observation(retailerA, listing, product, NOW, "1.00", "IN_STOCK");
        jdbc.update("update retailer_products set active=false where id=?", listing);
        assertTrue(rows().isEmpty());
    }

    @Test void inactiveRetailersAreExcludedButDisabledCollectionIsNotAnActiveFilter() {
        Long a = listing(retailerA, product, "inactive-retailer");
        Long b = listing(retailerB, product, "disabled-collection");
        observation(retailerA, a, product, NOW, "1.00", "IN_STOCK");
        observation(retailerB, b, product, NOW, "2.00", "IN_STOCK");
        jdbc.update("update retailers set active=false where id=?", retailerA);
        assertEquals(List.of(b), rows().stream().map(LatestPriceComparisonRow::listingId).toList());
    }

    @Test void inactiveCanonicalProductIsExcluded() {
        Long listing = listing(retailerA, product, "inactive-product");
        observation(retailerA, listing, product, NOW, "1.00", "IN_STOCK");
        jdbc.update("update products set active=false where id=?", product);
        assertTrue(rows().isEmpty());
        assertEquals(0L, page(product, 0, 20).getTotalElements());
    }

    @Test void onlyCurrentlyMatchedListingsForTheRequestedProductAreIncluded() {
        Long wanted = listing(retailerA, product, "wanted");
        Long relinked = listing(retailerA, other, "other");
        observation(retailerA, relinked, product, OLD, "1.00", "IN_STOCK");
        Long unmatched = listing(retailerB, null, "unmatched");
        observation(retailerB, unmatched, product, OLD, "0.80", "IN_STOCK");
        Long rejected = listing(retailerB, null, "rejected");
        jdbc.update("update retailer_products set matching_status='REJECTED' where id=?", rejected);
        assertEquals(List.of(wanted), rows().stream().map(LatestPriceComparisonRow::listingId).toList());
    }

    @Test void separateListingsFromSameRetailerHaveStablePaginationIncludingNoObservation() {
        Long b = listing(retailerB, product, "b");
        Long a1 = listing(retailerA, product, "a1");
        Long a2 = listing(retailerA, product, "a2");
        observation(retailerA, a2, product, OLD, "1.25", "IN_STOCK");
        observation(retailerA, a2, product, NOW, "1.50", "IN_STOCK");
        observation(retailerB, b, product, NOW, "1.80", "IN_STOCK");
        var first = page(product, 0, 1);
        var second = page(product, 1, 1);
        var third = page(product, 2, 1);
        assertEquals(3L, first.getTotalElements());
        assertEquals(3L, second.getTotalElements());
        assertEquals(3L, third.getTotalElements());
        assertEquals(a1, first.getContent().getFirst().listingId());
        assertEquals(a2, second.getContent().getFirst().listingId());
        assertEquals(b, third.getContent().getFirst().listingId());
        assertTrue(first.hasNext());
        assertFalse(third.hasNext());
        var beyond = page(product, 6, 1);
        assertTrue(beyond.getContent().isEmpty());
        assertEquals(3L, beyond.getTotalElements());
    }

    @Test void projectionPreservesMoneyCoverageTimesAndPartialVerificationStatus() {
        Long listing = listing(retailerA, product, "fields");
        Long id = observation(retailerA, listing, product, OLD, "1.49", "IN_STOCK");
        Long verifiedBy = run(retailerA, NOW, "PARTIAL_SUCCESS");
        jdbc.update("""
                update price_observations set regular_price=1.99, loyalty_price=1.29,
                    unit_price=1.49, unit_price_unit='L', deposit_amount=0.10,
                    promotion_description='Fixture conditions',
                    promotion_start_at=?, promotion_end_at=?, partial_coverage=true,
                    last_verified_collection_run_id=?, last_verified_at=?
                where id=?
                """, OLD, NOW.plusHours(1), verifiedBy, NOW, id);
        var row = rows().getFirst();
        assertEquals(id, row.observationId());
        assertEquals(product, row.productIdAtObservation());
        assertEquals(0, BigDecimal.ONE.compareTo(row.quantityAtObservation()));
        assertEquals(QuantityUnit.L, row.quantityUnitAtObservation());
        assertEquals(1, row.packCountAtObservation());
        assertEquals(PriceBasis.PACKAGE, row.priceBasis());
        assertEquals(0, new BigDecimal("1.49").compareTo(row.sellingPrice()));
        assertEquals(0, new BigDecimal("1.99").compareTo(row.regularPrice()));
        assertEquals(0, new BigDecimal("1.29").compareTo(row.loyaltyPrice()));
        assertEquals("EUR", row.currency());
        assertEquals(0, new BigDecimal("1.49").compareTo(row.unitPrice()));
        assertEquals(QuantityUnit.L, row.unitPriceUnit());
        assertEquals(0, new BigDecimal("0.10").compareTo(row.depositAmount()));
        assertEquals(AvailabilityStatus.IN_STOCK, row.availability());
        assertEquals("Fixture conditions", row.promotionDescription());
        assertEquals(OLD.toInstant(), row.promotionStartAt());
        assertEquals(NOW.plusHours(1).toInstant(), row.promotionEndAt());
        assertEquals(OLD.toInstant(), row.observedAt());
        assertEquals(NOW.toInstant(), row.lastVerifiedAt());
        assertEquals(CollectionStatus.PARTIAL_SUCCESS, row.verificationRunStatus());
        assertEquals(Boolean.TRUE, row.partialCoverage());
    }

    @Test void latestFailedRunAndIncompatiblePackageRemainVisibleToPolicy() {
        Long listing = listing(retailerA, product, "failed");
        observation(retailerA, listing, product, OLD, "1.49", "IN_STOCK");
        Long latest = observation(retailerA, listing, product, NOW, "2.49", "IN_STOCK", "FAILED");
        jdbc.update("update price_observations set quantity_at_observation=2, pack_count_at_observation=2 where id=?", latest);
        var row = rows().getFirst();
        assertEquals(latest, row.observationId());
        assertEquals(CollectionStatus.FAILED, row.verificationRunStatus());
        assertEquals(0, new BigDecimal("2").compareTo(row.quantityAtObservation()));
        assertEquals(2, row.packCountAtObservation());
        assertEquals(Boolean.FALSE, row.partialCoverage());
    }
}
