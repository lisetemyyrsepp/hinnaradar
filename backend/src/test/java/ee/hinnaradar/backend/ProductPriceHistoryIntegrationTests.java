package ee.hinnaradar.backend;

import com.jayway.jsonpath.JsonPath;
import ee.hinnaradar.backend.collection.DatabaseClock;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Actual application context and HTTP contract with isolated PostgreSQL fixtures. */
@SpringBootTest(properties = {
        "hinnaradar.collection.rimi.enabled=false",
        "hinnaradar.collection.scheduling.enabled=false",
        "hinnaradar.collection.recovery.enabled=false",
        "spring.jpa.open-in-view=false"
})
@Testcontainers
class ProductPriceHistoryIntegrationTests {
    @Container @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18");

    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    @Autowired DatabaseClock clock;
    private MockMvc mvc;
    private Long product, other, retailerA, retailerB;
    private OffsetDateTime from, to, mid;

    @BeforeEach void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        // Keep explicit bounds safely in the past and use the actual DB clock.
        to = clock.now().minusSeconds(120).truncatedTo(ChronoUnit.SECONDS).atOffset(ZoneOffset.UTC);
        from = to.minusDays(30);
        mid = to.minusDays(10);
        product = product("history api fixture milk");
        other = product("history api fixture oat");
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
                """, Long.class, "History API Fixture " + suffix, "history-api-fixture-" + suffix);
    }

    private Long listing(Long retailer, Long currentProduct, String key) {
        return jdbc.queryForObject("""
                insert into retailer_products(retailer_id, product_id, external_product_id,
                    original_name, product_url, matching_status, first_seen_at, last_seen_at)
                values (?, ?, ?, 'History API fixture listing', 'https://example.invalid/product',
                    ?, ?, ?) returning id
                """, Long.class, retailer, currentProduct, "history-api-fixture-" + key,
                currentProduct == null ? "UNMATCHED" : "MATCHED", from.minusDays(400), to);
    }

    private Long run(Long retailer, OffsetDateTime time, String status) {
        return jdbc.queryForObject("""
                insert into collection_runs(retailer_id, status, trigger_type,
                    started_at, finished_at, last_heartbeat_at, lease_expires_at)
                values (?, ?, 'MANUAL', ?, ?, ?, ?) returning id
                """, Long.class, retailer, status, time.minusMinutes(1),
                "RUNNING".equals(status) ? null : time.plusSeconds(1), time, time.plusMinutes(1));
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
                update price_observations set last_verified_collection_run_id=?, last_verified_at=?
                where id=?
                """, run, time, observation);
    }

    @AfterEach void cleanup() {
        // Only synthetic fixture rows in the isolated container.
        jdbc.update("delete from price_observations where retailer_id in (select id from retailers where code like 'history-api-fixture-%')");
        jdbc.update("delete from collection_runs where retailer_id in (select id from retailers where code like 'history-api-fixture-%')");
        jdbc.update("delete from retailer_products where retailer_id in (select id from retailers where code like 'history-api-fixture-%')");
        jdbc.update("delete from products where normalized_name like 'history api fixture %'");
        jdbc.update("delete from retailers where code like 'history-api-fixture-%'");
    }

    private static String timestamp(OffsetDateTime value) {
        return value.toInstant().toString();
    }

    private ResultActions bounded(Long productId, OffsetDateTime start, OffsetDateTime end) throws Exception {
        return boundedPage(productId, null, start, end, 0, 20);
    }

    private ResultActions boundedPage(Long productId, Long retailer, OffsetDateTime start,
                                      OffsetDateTime end, int page, int size) throws Exception {
        var request = get("/api/products/{id}/history", productId)
                .param("from", timestamp(start)).param("to", timestamp(end))
                .param("page", Integer.toString(page)).param("size", Integer.toString(size));
        if (retailer != null) request.param("retailerId", retailer.toString());
        return mvc.perform(request.accept(MediaType.APPLICATION_JSON));
    }

    private static Instant instant(String body, String path) {
        String value = JsonPath.read(body, path);
        return Instant.parse(value);
    }

    @Test void publicHistoryReturnsRecordedMoneyHistoricalPackageAndMetadata() throws Exception {
        Long a = listing(retailerA, product, "fields");
        Long id = observation(retailerA, a, product, mid, "1.49", "IN_STOCK", "PARTIAL_SUCCESS");
        jdbc.update("""
                update price_observations set quantity_at_observation=0.5, pack_count_at_observation=2,
                    regular_price=1.99, loyalty_price=1.29, unit_price=2.98, unit_price_unit='L',
                    deposit_amount=0.10, promotion_description='Fixture conditions',
                    promotion_start_at=?, promotion_end_at=?, partial_coverage=true where id=?
                """, from, to, id);
        verifyAt(id, retailerA, mid.plusDays(1), "SUCCESS");
        jdbc.update("update products set quantity=3, pack_count=5 where id=?", product);

        bounded(product, from, to)
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.productId").value(product.intValue()))
                .andExpect(jsonPath("$.retailerId").doesNotExist())
                .andExpect(jsonPath("$.fromInclusive").value(timestamp(from)))
                .andExpect(jsonPath("$.toExclusive").value(timestamp(to)))
                .andExpect(jsonPath("$.asOf").exists())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.hasNext").value(false))
                .andExpect(jsonPath("$.hasPrevious").value(false))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].observationId").value(id.intValue()))
                .andExpect(jsonPath("$.items[0].productIdAtObservation").value(product.intValue()))
                .andExpect(jsonPath("$.items[0].listingId").value(a.intValue()))
                .andExpect(jsonPath("$.items[0].retailer.id").value(retailerA.intValue()))
                .andExpect(jsonPath("$.items[0].retailer.code").value("history-api-fixture-a"))
                .andExpect(jsonPath("$.items[0].retailer.name").value("History API Fixture a"))
                .andExpect(jsonPath("$.items[0].quantityAtObservation").value(0.5))
                .andExpect(jsonPath("$.items[0].quantityUnitAtObservation").value("L"))
                .andExpect(jsonPath("$.items[0].packCountAtObservation").value(2))
                .andExpect(jsonPath("$.items[0].priceBasis").value("PACKAGE"))
                .andExpect(jsonPath("$.items[0].sellingPrice").value(1.49))
                .andExpect(jsonPath("$.items[0].regularPrice").value(1.99))
                .andExpect(jsonPath("$.items[0].loyaltyPrice").value(1.29))
                .andExpect(jsonPath("$.items[0].currency").value("EUR"))
                .andExpect(jsonPath("$.items[0].unitPrice").value(2.98))
                .andExpect(jsonPath("$.items[0].unitPriceUnit").value("L"))
                .andExpect(jsonPath("$.items[0].depositAmount").value(0.10))
                .andExpect(jsonPath("$.items[0].availability").value("IN_STOCK"))
                .andExpect(jsonPath("$.items[0].promotionDescription").value("Fixture conditions"))
                .andExpect(jsonPath("$.items[0].promotionStartAt").value(timestamp(from)))
                .andExpect(jsonPath("$.items[0].promotionEndAt").value(timestamp(to)))
                .andExpect(jsonPath("$.items[0].observedAt").value(timestamp(mid)))
                .andExpect(jsonPath("$.items[0].lastVerifiedAt").value(timestamp(mid.plusDays(1))))
                .andExpect(jsonPath("$.items[0].observationRunStatus").value("PARTIAL_SUCCESS"))
                .andExpect(jsonPath("$.items[0].verificationRunStatus").value("SUCCESS"))
                .andExpect(jsonPath("$.items[0].partialCoverage").value(true))
                .andExpect(jsonPath("$.items[0].comparableSellingPrice").doesNotExist())
                .andExpect(jsonPath("$.items[0].productUrl").doesNotExist())
                .andExpect(jsonPath("$.items[0].matchingConfidence").doesNotExist());
    }

    @Test void defaultRangeUsesOneDatabaseTimeAndThirtyElapsedDays() throws Exception {
        Long a = listing(retailerA, product, "default");
        observation(retailerA, a, product, from.minusDays(2), "0.49", "IN_STOCK");
        Long id = observation(retailerA, a, product, mid, "1.49", "IN_STOCK");
        Instant before = clock.now().truncatedTo(ChronoUnit.MICROS);
        String body = mvc.perform(get("/api/products/{id}/history", product))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].observationId").value(id.intValue()))
                .andReturn().getResponse().getContentAsString();
        Instant after = clock.now().truncatedTo(ChronoUnit.MICROS);
        Instant asOf = instant(body, "$.asOf");
        assertFalse(asOf.isBefore(before));
        assertFalse(asOf.isAfter(after));
        assertEquals(asOf, instant(body, "$.toExclusive"));
        assertEquals(Duration.ofDays(30), Duration.between(instant(body, "$.fromInclusive"), asOf));
        assertEquals(0, asOf.getNano() % 1000);
    }

    @Test void oneSidedRangesResolveAgainstEndOrDatabaseTime() throws Exception {
        Long a = listing(retailerA, product, "one-sided");
        Long first = observation(retailerA, a, product, mid, "1.29", "IN_STOCK");
        Long second = observation(retailerA, a, product, to, "1.49", "IN_STOCK");
        mvc.perform(get("/api/products/{id}/history", product).param("to", timestamp(to)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fromInclusive").value(timestamp(from)))
                .andExpect(jsonPath("$.toExclusive").value(timestamp(to)))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].observationId").value(first.intValue()));
        String body = mvc.perform(get("/api/products/{id}/history", product).param("from", timestamp(mid)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fromInclusive").value(timestamp(mid)))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].observationId").value(second.intValue()))
                .andReturn().getResponse().getContentAsString();
        assertEquals(instant(body, "$.asOf"), instant(body, "$.toExclusive"));
    }

    @Test void inclusiveStartAndExclusiveEndRespectMicrosecondsAndAdjacentWindows() throws Exception {
        Long a = listing(retailerA, product, "bounds");
        var before = from.minusNanos(1000);
        var last = to.minusNanos(1000);
        observation(retailerA, a, product, before, "0.99", "IN_STOCK");
        Long first = observation(retailerA, a, product, from, "1.00", "IN_STOCK");
        Long second = observation(retailerA, a, product, last, "1.10", "IN_STOCK");
        Long third = observation(retailerA, a, product, to, "1.20", "IN_STOCK");
        String body = bounded(product, from, to)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.items[0].observationId").value(second.intValue()))
                .andExpect(jsonPath("$.items[1].observationId").value(first.intValue()))
                .andReturn().getResponse().getContentAsString();
        assertEquals(last.toInstant(), instant(body, "$.items[0].observedAt"));
        bounded(product, to, to.plusNanos(1000))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].observationId").value(third.intValue()));
    }

    @Test void explicitOffsetsAreNormalizedToUtc() throws Exception {
        Long a = listing(retailerA, product, "offset");
        Long id = observation(retailerA, a, product, mid, "1.29", "IN_STOCK");
        // OffsetDateTime.toString can omit seconds :00, so explicitly format a complete timestamp.
        var format = java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ssXXX");
        String f = from.withOffsetSameInstant(ZoneOffset.ofHours(2)).format(format);
        String t = to.withOffsetSameInstant(ZoneOffset.ofHours(-3)).format(format);
        mvc.perform(get("/api/products/{id}/history", product).param("from", f).param("to", t))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fromInclusive").value(timestamp(from)))
                .andExpect(jsonPath("$.toExclusive").value(timestamp(to)))
                .andExpect(jsonPath("$.items[0].observationId").value(id.intValue()));
    }

    @Test void retailerFilterAndTotalCountAreConsistentAcrossPages() throws Exception {
        Long a = listing(retailerA, product, "filter-a");
        Long b = listing(retailerB, product, "filter-b");
        Long older = observation(retailerA, a, product, mid.minusDays(1), "1.00", "IN_STOCK");
        Long newer = observation(retailerA, a, product, mid, "1.10", "IN_STOCK");
        Long otherRetailer = observation(retailerB, b, product, mid.plusDays(1), "1.20", "IN_STOCK");
        boundedPage(product, retailerA, from, to, 0, 1)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.retailerId").value(retailerA.intValue()))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.hasNext").value(true))
                .andExpect(jsonPath("$.hasPrevious").value(false))
                .andExpect(jsonPath("$.items[0].observationId").value(newer.intValue()));
        boundedPage(product, retailerA, from, to, 1, 1)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.hasNext").value(false))
                .andExpect(jsonPath("$.hasPrevious").value(true))
                .andExpect(jsonPath("$.items[0].observationId").value(older.intValue()));
        boundedPage(product, retailerB, from, to, 0, 20)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].observationId").value(otherRetailer.intValue()));
        boundedPage(product, Long.MAX_VALUE, from, to, 0, 20)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test void equalObservationTimesArePaginatedInDescendingIdOrder() throws Exception {
        Long a = listing(retailerA, product, "tie-a");
        Long b = listing(retailerB, product, "tie-b");
        Long first = observation(retailerA, a, product, mid, "1.00", "IN_STOCK");
        Long second = observation(retailerB, b, product, mid, "1.20", "IN_STOCK");
        Long third = observation(retailerA, a, product, mid, "1.30", "IN_STOCK");
        var ids = List.of(third, second, first);
        for (int page = 0; page < ids.size(); page++) {
            boundedPage(product, null, from, to, page, 1)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.page").value(page))
                    .andExpect(jsonPath("$.size").value(1))
                    .andExpect(jsonPath("$.totalElements").value(3))
                    .andExpect(jsonPath("$.totalPages").value(3))
                    .andExpect(jsonPath("$.hasNext").value(page < 2))
                    .andExpect(jsonPath("$.items[0].observationId").value(ids.get(page).intValue()));
        }
        boundedPage(product, null, from, to, 9, 1)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.hasPrevious").value(true))
                .andExpect(jsonPath("$.hasNext").value(false));
    }

    @Test void rematchingKeepsOriginalHistoryAndNeverInfersUnconfirmedIdentity() throws Exception {
        Long a = listing(retailerA, product, "rematched");
        Long old = observation(retailerA, a, product, mid, "1.00", "IN_STOCK");
        jdbc.update("update retailer_products set product_id=? where id=?", other, a);
        observation(retailerA, a, null, mid.plusDays(1), "0.01", "IN_STOCK");
        Long newer = observation(retailerA, a, other, mid.plusDays(2), "2.00", "IN_STOCK");
        bounded(product, from, to)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].observationId").value(old.intValue()))
                .andExpect(jsonPath("$.items[0].productIdAtObservation").value(product.intValue()))
                .andExpect(jsonPath("$.items[0].sellingPrice").value(1.00));
        bounded(other, from, to)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].observationId").value(newer.intValue()))
                .andExpect(jsonPath("$.items[0].productIdAtObservation").value(other.intValue()))
                .andExpect(jsonPath("$.items[0].sellingPrice").value(2.00));
    }

    @Test void inactiveRetailersAndUnlinkedListingsRetainRecordedHistory() throws Exception {
        Long a = listing(retailerA, product, "inactive-listing");
        Long b = listing(retailerB, product, "inactive-retailer");
        Long first = observation(retailerA, a, product, mid, "1.00", "IN_STOCK");
        Long second = observation(retailerB, b, product, mid.plusDays(1), "2.00", "IN_STOCK");
        jdbc.update("update retailer_products set active=false, product_id=null, matching_status='UNMATCHED' where id=?", a);
        jdbc.update("update retailers set active=false where id=?", retailerB);
        bounded(product, from, to)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].observationId").value(second.intValue()))
                .andExpect(jsonPath("$.items[1].observationId").value(first.intValue()));
    }

    @Test void unavailableUnknownAndZeroPriceEventsRemainDistinctWithoutSubstitution() throws Exception {
        Long a = listing(retailerA, product, "missing");
        Long zero = observation(retailerA, a, product, mid.minusDays(1), "0.00", "IN_STOCK");
        Long missing = observation(retailerA, a, product, mid, null, "UNAVAILABLE", "FAILED");
        jdbc.update("""
                update price_observations set quantity_at_observation=null, quantity_unit_at_observation=null,
                    pack_count_at_observation=null, price_basis='UNKNOWN', partial_coverage=true,
                    regular_price=1.99, loyalty_price=0.49 where id=?
                """, missing);
        Long unknown = observation(retailerA, a, product, mid.plusDays(1), null, "UNKNOWN");
        bounded(product, from, to)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.items[0].observationId").value(unknown.intValue()))
                .andExpect(jsonPath("$.items[0].availability").value("UNKNOWN"))
                .andExpect(jsonPath("$.items[0].sellingPrice").doesNotExist())
                .andExpect(jsonPath("$.items[1].observationId").value(missing.intValue()))
                .andExpect(jsonPath("$.items[1].availability").value("UNAVAILABLE"))
                .andExpect(jsonPath("$.items[1].sellingPrice").doesNotExist())
                .andExpect(jsonPath("$.items[1].regularPrice").value(1.99))
                .andExpect(jsonPath("$.items[1].loyaltyPrice").value(0.49))
                .andExpect(jsonPath("$.items[1].quantityAtObservation").doesNotExist())
                .andExpect(jsonPath("$.items[1].packCountAtObservation").doesNotExist())
                .andExpect(jsonPath("$.items[1].priceBasis").value("UNKNOWN"))
                .andExpect(jsonPath("$.items[1].partialCoverage").value(true))
                .andExpect(jsonPath("$.items[1].observationRunStatus").value("FAILED"))
                .andExpect(jsonPath("$.items[2].observationId").value(zero.intValue()))
                .andExpect(jsonPath("$.items[2].sellingPrice").value(0.00));
    }

    @Test void verificationWithinRangeDoesNotInventAnEventForAnOlderObservation() throws Exception {
        Long a = listing(retailerA, product, "old-verification");
        Long old = observation(retailerA, a, product, from.minusDays(1), "0.99", "IN_STOCK");
        verifyAt(old, retailerA, mid, "SUCCESS");
        bounded(product, from, to)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test void laterVerificationStaysOnOriginalRowEvenBeyondSelectedEnd() throws Exception {
        Long a = listing(retailerA, product, "verification");
        Long id = observation(retailerA, a, product, mid, "1.49", "IN_STOCK");
        Long later = observation(retailerA, a, product, mid.plusDays(1), "1.59", "IN_STOCK");
        var verification = to.plusSeconds(30);
        verifyAt(id, retailerA, verification, "PARTIAL_SUCCESS");
        bounded(product, from, to)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.items[0].observationId").value(later.intValue()))
                .andExpect(jsonPath("$.items[1].observationId").value(id.intValue()))
                .andExpect(jsonPath("$.items[1].observedAt").value(timestamp(mid)))
                .andExpect(jsonPath("$.items[1].lastVerifiedAt").value(timestamp(verification)))
                .andExpect(jsonPath("$.items[1].observationRunStatus").value("SUCCESS"))
                .andExpect(jsonPath("$.items[1].verificationRunStatus").value("PARTIAL_SUCCESS"));
    }

    @Test void missingInactiveAndEmptyProductsHaveDistinctResponses() throws Exception {
        bounded(product, from, to)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totalElements").value(0));
        Long a = listing(retailerA, other, "inactive");
        observation(retailerA, a, other, mid, "1.00", "IN_STOCK");
        jdbc.update("update products set active=false where id=?", other);
        for (Long id : List.of(other, Long.MAX_VALUE)) {
            bounded(id, from, to)
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"))
                    .andExpect(jsonPath("$.message").value("Product not found"))
                    .andExpect(jsonPath("$.items").doesNotExist())
                    .andExpect(jsonPath("$.trace").doesNotExist());
        }
    }

    @Test void semanticRangeErrorsBecomeSafeBadRequestResponses() throws Exception {
        for (OffsetDateTime start : List.of(to, to.plusSeconds(1), to.minusDays(366).minusNanos(1000))) {
            bounded(product, start, to)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                    .andExpect(jsonPath("$.items").doesNotExist())
                    .andExpect(jsonPath("$.trace").doesNotExist());
        }
        bounded(product, from, to.plusDays(1))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("to must not be in the future"));
        bounded(product, to.minusDays(366), to)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test void malformedParametersAndInvalidIdsRejectedInFullApplication() throws Exception {
        mvc.perform(get("/api/products/0/history"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        for (String[] param : List.of(new String[]{"sort", "sellingPrice"},
                new String[]{"from", "2026-02-29T00:00:00Z"},
                new String[]{"to", "2026-12-01T00:00:00.1234567Z"},
                new String[]{"retailerId", "0"}, new String[]{"size", "101"})) {
            mvc.perform(get("/api/products/{id}/history", product).param(param[0], param[1]))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        mvc.perform(get("/api/products/{id}/history", product).param("page", "0", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        boundedPage(product, null, from, to, 1000, 100)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1000))
                .andExpect(jsonPath("$.items.length()").value(0));
        boundedPage(product, null, from, to, 1001, 100)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test void historyAndExistingProductRoutesRemainDistinct() throws Exception {
        Long a = listing(retailerA, product, "routes");
        Long id = observation(retailerA, a, product, mid, "1.49", "IN_STOCK");
        mvc.perform(get("/api/products/{id}", product))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(product.intValue()))
                .andExpect(jsonPath("$.items").doesNotExist());
        mvc.perform(get("/api/products/{id}/prices", product))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.offers.length()").value(1))
                .andExpect(jsonPath("$.items").doesNotExist());
        bounded(product, from, to)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].observationId").value(id.intValue()))
                .andExpect(jsonPath("$.offers").doesNotExist());
    }

    private Map<String, String> databaseSnapshot() {
        Map<String, String> result = new LinkedHashMap<>();
        for (String table : List.of("products", "brands", "categories", "product_identifiers",
                "retailers", "retailer_products", "collection_runs", "price_observations")) {
            result.put(table, jdbc.queryForObject(
                    "select coalesce(jsonb_agg(to_jsonb(t) order by t.id), '[]'::jsonb)::text from "
                            + table + " t", String.class));
        }
        return result;
    }

    @Test void successfulReadsAndRejectedRequestsDoNotChangeDomainTablesOrEnableCollection() throws Exception {
        Long a = listing(retailerA, product, "readonly");
        observation(retailerA, a, product, mid, "1.49", "IN_STOCK");
        observation(retailerA, a, product, mid.plusDays(1), "1.59", "IN_STOCK");
        var before = databaseSnapshot();
        bounded(product, from, to)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));
        bounded(product, from, to).andExpect(status().isOk());
        bounded(product, to, to).andExpect(status().isBadRequest());
        mvc.perform(post("/api/products/{id}/history", product))
                .andExpect(status().isMethodNotAllowed());
        mvc.perform(delete("/api/products/{id}/history", product))
                .andExpect(status().isMethodNotAllowed());
        assertEquals(before, databaseSnapshot());
        assertEquals(0L, jdbc.queryForObject("select count(*) from retailers where collection_enabled", Long.class));
    }
}
