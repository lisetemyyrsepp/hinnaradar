package ee.hinnaradar.backend;

import ee.hinnaradar.backend.persistence.enums.AvailabilityStatus;
import ee.hinnaradar.backend.persistence.enums.CollectionStatus;
import ee.hinnaradar.backend.persistence.enums.PriceBasis;
import ee.hinnaradar.backend.persistence.enums.QuantityUnit;
import ee.hinnaradar.backend.persistence.repository.PriceObservationRepository;
import ee.hinnaradar.backend.persistence.repository.projection.HistoricalPriceRow;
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
class PriceHistoryRepositoryTests {
    @Container @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18");

    private static final OffsetDateTime FROM = OffsetDateTime.of(
            2026, 12, 1, 0, 0, 0, 0, ZoneOffset.UTC);
    private static final OffsetDateTime TO = FROM.plusDays(30);
    private static final OffsetDateTime MID = FROM.plusDays(10);
    private static final long ALL_RETAILERS = 0L;

    @Autowired JdbcTemplate jdbc;
    @Autowired PriceObservationRepository observations;
    Long product, other, retailerA, retailerB;

    @BeforeEach void setup() {
        product = product("history fixture milk");
        other = product("history fixture oat");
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
                """, Long.class, "History Fixture " + suffix, "history-fixture-" + suffix);
    }

    private Long listing(Long retailer, Long currentProduct, String key) {
        return jdbc.queryForObject("""
                insert into retailer_products(retailer_id, product_id, external_product_id,
                    original_name, matching_status, first_seen_at, last_seen_at)
                values (?, ?, ?, 'History fixture listing', ?, ?, ?) returning id
                """, Long.class, retailer, currentProduct, "history-fixture-" + key,
                currentProduct == null ? "UNMATCHED" : "MATCHED", FROM.minusDays(1), TO);
    }

    private Long run(Long retailer, OffsetDateTime time, String status) {
        return jdbc.queryForObject("""
                insert into collection_runs(retailer_id, status, trigger_type,
                    started_at, finished_at, last_heartbeat_at, lease_expires_at)
                values (?, ?, 'MANUAL', ?, ?, ?, ?) returning id
                """, Long.class, retailer, status, time.minusMinutes(1),
                status.equals("RUNNING") ? null : time.plusSeconds(1), time, time.plusMinutes(1));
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

    private void verifyAt(Long observation, Long retailer, OffsetDateTime time, String status) {
        Long run = run(retailer, time, status);
        jdbc.update("""
                update price_observations set last_verified_collection_run_id=?, last_verified_at=? where id=?
                """, run, time, observation);
    }

    @AfterEach void cleanup() {
        jdbc.update("delete from price_observations where retailer_id in (select id from retailers where code like 'history-fixture-%')");
        jdbc.update("delete from collection_runs where retailer_id in (select id from retailers where code like 'history-fixture-%')");
        jdbc.update("delete from retailer_products where retailer_id in (select id from retailers where code like 'history-fixture-%')");
        jdbc.update("delete from products where normalized_name like 'history fixture %'");
        jdbc.update("delete from retailers where code like 'history-fixture-%'");
    }

    private Page<HistoricalPriceRow> page(Long productId, Long retailerId, Instant start, Instant end,
                                          int page, int size) {
        return observations.findHistoricalPriceRows(productId, retailerId, start, end, PageRequest.of(page, size));
    }

    private Page<HistoricalPriceRow> page(Long productId, Long retailerId, int page, int size) {
        return page(productId, retailerId, FROM.toInstant(), TO.toInstant(), page, size);
    }

    private List<HistoricalPriceRow> rows() {
        return page(product, ALL_RETAILERS, 0, 100).getContent();
    }

    private List<Long> ids(List<HistoricalPriceRow> rows) {
        return rows.stream().map(HistoricalPriceRow::observationId).toList();
    }

    private void money(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual));
    }

    @Test void noObservationsReturnsAnEmptyPageEvenIfListingExists() {
        listing(retailerA, product, "empty");
        var result = page(product, ALL_RETAILERS, 0, 20);
        assertTrue(result.getContent().isEmpty());
        assertEquals(0L, result.getTotalElements());
        assertFalse(result.hasNext());
    }

    @Test void unknownProductAndUnknownRetailerReturnNoRows() {
        Long listing = listing(retailerA, product, "unknown");
        observation(retailerA, listing, product, MID, "1.00", "IN_STOCK");
        assertEquals(0L, page(Long.MAX_VALUE, ALL_RETAILERS, 0, 20).getTotalElements());
        assertEquals(0L, page(product, Long.MAX_VALUE, 0, 20).getTotalElements());
    }

    @Test void returnsAllObservationsAcrossRetailersNotJustLatest() {
        Long a = listing(retailerA, product, "a");
        Long b = listing(retailerB, product, "b");
        Long first = observation(retailerA, a, product, MID.minusDays(1), "1.00", "IN_STOCK");
        Long second = observation(retailerB, b, product, MID, "1.20", "IN_STOCK");
        Long third = observation(retailerA, a, product, MID.plusDays(1), "1.50", "IN_STOCK");
        assertEquals(List.of(third, second, first), ids(rows()));
        assertEquals(3L, page(product, ALL_RETAILERS, 0, 1).getTotalElements());
    }

    @Test void retailerFilterAppliesToRowsAndCount() {
        Long a = listing(retailerA, product, "filter-a");
        Long b = listing(retailerB, product, "filter-b");
        Long first = observation(retailerA, a, product, MID.minusDays(1), "1.00", "IN_STOCK");
        Long second = observation(retailerA, a, product, MID, "1.10", "IN_STOCK");
        Long third = observation(retailerB, b, product, MID.plusDays(1), "1.20", "IN_STOCK");
        var p = page(product, retailerA, 0, 1);
        assertEquals(List.of(second), ids(p.getContent()));
        assertEquals(2L, p.getTotalElements());
        assertEquals(List.of(first), ids(page(product, retailerA, 1, 1).getContent()));
        assertEquals(List.of(third), ids(page(product, retailerB, 0, 10).getContent()));
    }

    @Test void dateBoundsIncludeStartExcludeEndAtMicrosecondPrecision() {
        Long listing = listing(retailerA, product, "bounds");
        observation(retailerA, listing, product, FROM.minusNanos(1000), "0.99", "IN_STOCK");
        Long atStart = observation(retailerA, listing, product, FROM, "1.00", "IN_STOCK");
        Long beforeEnd = observation(retailerA, listing, product, TO.minusNanos(1000), "1.10", "IN_STOCK");
        Long atEnd = observation(retailerA, listing, product, TO, "1.20", "IN_STOCK");
        observation(retailerA, listing, product, TO.plusNanos(1000), "1.30", "IN_STOCK");
        assertEquals(List.of(beforeEnd, atStart), ids(rows()));
        assertEquals(2L, page(product, ALL_RETAILERS, 0, 1).getTotalElements());
        var adjacent = page(product, ALL_RETAILERS, TO.toInstant(), TO.plusNanos(1000).toInstant(), 0, 20);
        assertEquals(List.of(atEnd), ids(adjacent.getContent()));
    }

    @Test void verificationWithinRangeDoesNotCreateAnObservationInRange() {
        Long listing = listing(retailerA, product, "outside");
        Long id = observation(retailerA, listing, product, FROM.minusDays(2), "1.00", "IN_STOCK");
        verifyAt(id, retailerA, MID, "SUCCESS");
        assertTrue(rows().isEmpty());
        assertEquals(0L, page(product, ALL_RETAILERS, 0, 20).getTotalElements());
    }

    @Test void verificationAfterRangeRemainsMetadataOnOriginalObservation() {
        Long listing = listing(retailerA, product, "after");
        Long id = observation(retailerA, listing, product, MID, "1.00", "IN_STOCK");
        verifyAt(id, retailerA, TO.plusDays(2), "PARTIAL_SUCCESS");
        var row = rows().getFirst();
        assertEquals(1, rows().size());
        assertEquals(id, row.observationId());
        assertEquals(MID.toInstant(), row.observedAt());
        assertEquals(TO.plusDays(2).toInstant(), row.lastVerifiedAt());
        assertEquals(CollectionStatus.SUCCESS, row.observationRunStatus());
        assertEquals(CollectionStatus.PARTIAL_SUCCESS, row.verificationRunStatus());
    }

    @Test void observedTimeNotVerificationTimeControlsOrdering() {
        Long listing = listing(retailerA, product, "order");
        Long first = observation(retailerA, listing, product, MID, "1.00", "IN_STOCK");
        Long second = observation(retailerA, listing, product, MID.plusDays(1), "1.50", "IN_STOCK");
        verifyAt(first, retailerA, MID.plusDays(2), "SUCCESS");
        assertEquals(List.of(second, first), ids(rows()));
    }

    @Test void equalTimesUseDescendingObservationIdForStablePagination() {
        Long a = listing(retailerA, product, "tie-a");
        Long b = listing(retailerB, product, "tie-b");
        Long first = observation(retailerA, a, product, MID, "1.00", "IN_STOCK");
        Long second = observation(retailerB, b, product, MID, "1.20", "IN_STOCK");
        Long third = observation(retailerA, a, product, MID, "1.30", "IN_STOCK");
        assertEquals(List.of(third, second, first), ids(rows()));
        assertEquals(List.of(third), ids(page(product, ALL_RETAILERS, 0, 1).getContent()));
        assertEquals(List.of(second), ids(page(product, ALL_RETAILERS, 1, 1).getContent()));
        assertEquals(List.of(first), ids(page(product, ALL_RETAILERS, 2, 1).getContent()));
        assertTrue(page(product, ALL_RETAILERS, 1, 1).hasNext());
        assertFalse(page(product, ALL_RETAILERS, 2, 1).hasNext());
        var beyond = page(product, ALL_RETAILERS, 9, 1);
        assertTrue(beyond.getContent().isEmpty());
        assertEquals(3L, beyond.getTotalElements());
    }

    @Test void rematchingDoesNotMoveEarlierObservationsToNewProduct() {
        Long listing = listing(retailerA, product, "relink");
        Long original = observation(retailerA, listing, product, MID, "1.00", "IN_STOCK");
        jdbc.update("update retailer_products set product_id=? where id=?", other, listing);
        Long after = observation(retailerA, listing, other, MID.plusDays(1), "2.00", "IN_STOCK");
        assertEquals(List.of(original), ids(rows()));
        assertEquals(List.of(after), ids(page(other, ALL_RETAILERS, 0, 20).getContent()));
        assertEquals(product, rows().getFirst().productIdAtObservation());
        assertEquals(listing, rows().getFirst().listingId());
    }

    @Test void nullHistoricalIdentityIsNeverInferredFromCurrentMatch() {
        Long listing = listing(retailerA, product, "unconfirmed");
        observation(retailerA, listing, null, MID, "1.00", "IN_STOCK");
        assertTrue(rows().isEmpty());
    }

    @Test void unmatchedOrRejectedListingCanRetainExistingHistory() {
        Long unmatched = listing(retailerA, product, "unmatched");
        Long rejected = listing(retailerB, product, "rejected");
        Long first = observation(retailerA, unmatched, product, MID, "1.00", "IN_STOCK");
        Long second = observation(retailerB, rejected, product, MID.plusDays(1), "2.00", "IN_STOCK");
        jdbc.update("update retailer_products set product_id=null, matching_status='UNMATCHED' where id=?", unmatched);
        jdbc.update("update retailer_products set product_id=null, matching_status='REJECTED' where id=?", rejected);
        assertEquals(List.of(second, first), ids(rows()));
    }

    @Test void inactiveRetailersAndListingsDoNotEraseRecordedHistory() {
        Long a = listing(retailerA, product, "inactive-listing");
        Long b = listing(retailerB, product, "inactive-retailer");
        Long first = observation(retailerA, a, product, MID, "1.00", "IN_STOCK");
        Long second = observation(retailerB, b, product, MID.plusDays(1), "2.00", "IN_STOCK");
        jdbc.update("update retailer_products set active=false where id=?", a);
        jdbc.update("update retailers set active=false where id=?", retailerB);
        assertEquals(List.of(second, first), ids(rows()));
    }

    @Test void repositoryPreservesHistoryForInactiveCanonicalProductForServiceVisibilityCheck() {
        Long listing = listing(retailerA, product, "inactive-product");
        Long first = observation(retailerA, listing, product, MID, "1.00", "IN_STOCK");
        jdbc.update("update products set active=false where id=?", product);
        assertEquals(List.of(first), ids(rows()));
    }

    @Test void unavailableUnknownAndMissingFieldsArePreservedWithoutFallback() {
        Long listing = listing(retailerA, product, "unavailable");
        Long first = observation(retailerA, listing, product, MID, "1.00", "IN_STOCK");
        Long second = observation(retailerA, listing, product, MID.plusDays(1), null, "UNAVAILABLE");
        Long third = observation(retailerA, listing, product, MID.plusDays(2), null, "UNKNOWN");
        jdbc.update("""
                update price_observations set quantity_at_observation=null,
                    quantity_unit_at_observation=null, pack_count_at_observation=null,
                    price_basis='UNKNOWN', partial_coverage=true where id=?
                """, third);
        var rows = rows();
        assertEquals(List.of(third, second, first), ids(rows));
        var unknown = rows.getFirst();
        assertEquals(AvailabilityStatus.UNKNOWN, unknown.availability());
        assertEquals(PriceBasis.UNKNOWN, unknown.priceBasis());
        assertNull(unknown.quantityAtObservation());
        assertNull(unknown.quantityUnitAtObservation());
        assertNull(unknown.packCountAtObservation());
        assertNull(unknown.sellingPrice());
        assertNull(unknown.regularPrice());
        assertNull(unknown.loyaltyPrice());
        assertNull(unknown.unitPrice());
        assertNull(unknown.unitPriceUnit());
        assertNull(unknown.depositAmount());
        assertNull(unknown.promotionDescription());
        assertNull(unknown.promotionStartAt());
        assertNull(unknown.promotionEndAt());
        assertEquals(Boolean.TRUE, unknown.partialCoverage());
        assertEquals(AvailabilityStatus.UNAVAILABLE, rows.get(1).availability());
        assertNull(rows.get(1).sellingPrice());
        money("1.00", rows.getLast().sellingPrice());
    }

    @Test void projectionPreservesHistoricalPackagePricesPromotionAndCoverage() {
        Long listing = listing(retailerA, product, "fields");
        Long id = observation(retailerA, listing, product, MID, "1.49", "IN_STOCK", "PARTIAL_SUCCESS");
        jdbc.update("""
                update price_observations set quantity_at_observation=0.5, pack_count_at_observation=2,
                    regular_price=1.99, loyalty_price=1.29, unit_price=2.98, unit_price_unit='L',
                    deposit_amount=0.10, promotion_description='Fixture conditions',
                    promotion_start_at=?, promotion_end_at=?, partial_coverage=true where id=?
                """, FROM, TO, id);
        // Current canonical package changes must not rewrite this historical snapshot.
        jdbc.update("update products set quantity=3, pack_count=5 where id=?", product);
        verifyAt(id, retailerA, MID.plusDays(1), "SUCCESS");
        var row = rows().getFirst();
        assertEquals(id, row.observationId());
        assertEquals(product, row.productIdAtObservation());
        assertEquals(listing, row.listingId());
        assertEquals(retailerA, row.retailerId());
        assertEquals("history-fixture-a", row.retailerCode());
        assertEquals("History Fixture a", row.retailerName());
        money("0.5", row.quantityAtObservation());
        assertEquals(QuantityUnit.L, row.quantityUnitAtObservation());
        assertEquals(Integer.valueOf(2), row.packCountAtObservation());
        assertEquals(PriceBasis.PACKAGE, row.priceBasis());
        money("1.49", row.sellingPrice());
        money("1.99", row.regularPrice());
        money("1.29", row.loyaltyPrice());
        assertEquals("EUR", row.currency());
        money("2.98", row.unitPrice());
        assertEquals(QuantityUnit.L, row.unitPriceUnit());
        money("0.10", row.depositAmount());
        assertEquals(AvailabilityStatus.IN_STOCK, row.availability());
        assertEquals("Fixture conditions", row.promotionDescription());
        assertEquals(FROM.toInstant(), row.promotionStartAt());
        assertEquals(TO.toInstant(), row.promotionEndAt());
        assertEquals(MID.toInstant(), row.observedAt());
        assertEquals(MID.plusDays(1).toInstant(), row.lastVerifiedAt());
        assertEquals(CollectionStatus.PARTIAL_SUCCESS, row.observationRunStatus());
        assertEquals(CollectionStatus.SUCCESS, row.verificationRunStatus());
        assertEquals(Boolean.TRUE, row.partialCoverage());
    }

    @Test void nonPackageBasisZeroPriceAndFailedRunRemainRecordedEvidence() {
        Long listing = listing(retailerA, product, "failed");
        Long id = observation(retailerA, listing, product, MID, "0.00", "IN_STOCK", "FAILED");
        jdbc.update("update price_observations set price_basis='L' where id=?", id);
        var row = rows().getFirst();
        assertEquals(id, row.observationId());
        assertEquals(PriceBasis.L, row.priceBasis());
        money("0.00", row.sellingPrice());
        assertEquals(CollectionStatus.FAILED, row.observationRunStatus());
        assertEquals(CollectionStatus.FAILED, row.verificationRunStatus());
        assertEquals(Boolean.FALSE, row.partialCoverage());
    }

    @Test void runningAndCancelledRunStatusesRemainVisible() {
        Long a = listing(retailerA, product, "running");
        Long b = listing(retailerB, product, "cancelled");
        Long first = observation(retailerA, a, product, MID, "1.00", "IN_STOCK", "RUNNING");
        Long second = observation(retailerB, b, product, MID.plusDays(1), "1.10", "IN_STOCK", "CANCELLED");
        assertEquals(List.of(second, first), ids(rows()));
        assertEquals(CollectionStatus.CANCELLED, rows().getFirst().observationRunStatus());
        assertEquals(CollectionStatus.RUNNING, rows().getLast().observationRunStatus());
    }
}
