package ee.hinnaradar.backend;

import ee.hinnaradar.backend.collection.DatabaseClock;
import java.math.BigDecimal;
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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real application context, public API and isolated PostgreSQL; no retailer traffic. */
@SpringBootTest(properties = {
        "hinnaradar.collection.rimi.enabled=false",
        "hinnaradar.collection.scheduling.enabled=false",
        "hinnaradar.collection.recovery.enabled=false",
        "hinnaradar.product.price-comparison.max-age-minutes=60",
        "spring.jpa.open-in-view=false"
})
@Testcontainers
class ProductPriceComparisonIntegrationTests {
    @Container @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18");

    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    @Autowired DatabaseClock clock;
    private MockMvc mvc;
    private Long product, other, retailerA, retailerB;
    private OffsetDateTime recent, stale;

    @BeforeEach void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        // Compare with real database time, with margins to avoid timing flakes.
        recent = clock.now().minusSeconds(120).truncatedTo(ChronoUnit.SECONDS).atOffset(ZoneOffset.UTC);
        stale = recent.minusHours(3);
        product = product("price api fixture milk");
        other = product("price api fixture other");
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
                """, Long.class, "Price API Fixture " + suffix, "price-api-fixture-" + suffix);
    }

    private Long listing(Long retailer, Long currentProduct, String key, OffsetDateTime seen) {
        return jdbc.queryForObject("""
                insert into retailer_products(retailer_id, product_id, external_product_id,
                    original_name, product_url, matching_status, first_seen_at, last_seen_at)
                values (?, ?, ?, 'Price API fixture listing', 'https://example.invalid/product',
                    ?, ?, ?) returning id
                """, Long.class, retailer, currentProduct, "price-api-fixture-" + key,
                currentProduct == null ? "UNMATCHED" : "MATCHED", stale.minusDays(1), seen);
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

    @AfterEach void cleanup() {
        // Only synthetic fixture rows in the isolated container.
        jdbc.update("delete from price_observations where retailer_id in (select id from retailers where code like 'price-api-fixture-%')");
        jdbc.update("delete from collection_runs where retailer_id in (select id from retailers where code like 'price-api-fixture-%')");
        jdbc.update("delete from retailer_products where retailer_id in (select id from retailers where code like 'price-api-fixture-%')");
        jdbc.update("delete from products where normalized_name like 'price api fixture %'");
        jdbc.update("delete from retailers where code like 'price-api-fixture-%'");
    }

    @Test void ranksFreshComparableSellingPricesAcrossRetailersAndListsTies() throws Exception {
        Long a = listing(retailerA, product, "a", recent);
        Long b1 = listing(retailerB, product, "b1", recent);
        Long b2 = listing(retailerB, product, "b2", recent);
        observation(retailerA, a, product, recent, "1.49", "IN_STOCK");
        observation(retailerB, b1, product, recent, "1.19", "IN_STOCK");
        observation(retailerB, b2, product, recent, "1.1900", "IN_STOCK");

        mvc.perform(get("/api/products/{id}/prices", product).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.productId").value(product.intValue()))
                .andExpect(jsonPath("$.asOf").exists())
                .andExpect(jsonPath("$.maxAgeSeconds").value(3600))
                .andExpect(jsonPath("$.currency").value("EUR"))
                .andExpect(jsonPath("$.totalListings").value(3))
                .andExpect(jsonPath("$.comparableOfferCount").value(3))
                .andExpect(jsonPath("$.lowestComparableSellingPrice").value(1.19))
                .andExpect(jsonPath("$.offers[0].listingId").value(b1.intValue()))
                .andExpect(jsonPath("$.offers[1].listingId").value(b2.intValue()))
                .andExpect(jsonPath("$.offers[2].listingId").value(a.intValue()))
                .andExpect(jsonPath("$.offers[0].retailer.code").value("price-api-fixture-b"))
                .andExpect(jsonPath("$.offers[0].freshness").value("FRESH"))
                .andExpect(jsonPath("$.offers[0].comparable").value(true))
                .andExpect(jsonPath("$.offers[0].comparableSellingPrice").value(1.19))
                .andExpect(jsonPath("$.offers[0].observedPrice.sellingPrice").value(1.19))
                .andExpect(jsonPath("$.offers[0].observedPrice.availability").value("IN_STOCK"))
                .andExpect(jsonPath("$.offers[0].observedPrice.partialCoverage").value(false))
                .andExpect(jsonPath("$.offers[0].observedAt").value(recent.toInstant().toString()))
                .andExpect(jsonPath("$.offers[0].lastVerifiedAt").value(recent.toInstant().toString()))
                .andExpect(jsonPath("$.offers[0].verificationRunStatus").doesNotExist())
                .andExpect(jsonPath("$.offers[0].observationId").doesNotExist());
    }

    @Test void latestUnavailableStatePreventsFallbackToAnOlderCheapPrice() throws Exception {
        Long a = listing(retailerA, product, "unavailable", recent);
        observation(retailerA, a, product, recent.minusMinutes(10), "0.49", "IN_STOCK");
        observation(retailerA, a, product, recent, null, "UNAVAILABLE");
        mvc.perform(get("/api/products/{id}/prices", product))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalListings").value(1))
                .andExpect(jsonPath("$.comparableOfferCount").value(0))
                .andExpect(jsonPath("$.lowestComparableSellingPrice").doesNotExist())
                .andExpect(jsonPath("$.offers[0].freshness").value("FRESH"))
                .andExpect(jsonPath("$.offers[0].observedPrice.availability").value("UNAVAILABLE"))
                .andExpect(jsonPath("$.offers[0].observedPrice.sellingPrice").doesNotExist())
                .andExpect(jsonPath("$.offers[0].comparableSellingPrice").doesNotExist())
                .andExpect(jsonPath("$.offers[0].reasons[0]").value("MISSING_SELLING_PRICE"))
                .andExpect(jsonPath("$.offers[0].reasons[1]").value("UNAVAILABLE"));
    }

    @Test void historicalIdentityMismatchSuppressesPriceWithoutFallingBack() throws Exception {
        Long a = listing(retailerA, product, "mismatch", recent);
        observation(retailerA, a, product, recent.minusMinutes(10), "0.49", "IN_STOCK");
        observation(retailerA, a, other, recent, "0.99", "IN_STOCK");
        mvc.perform(get("/api/products/{id}/prices", product))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.offers.length()").value(1))
                .andExpect(jsonPath("$.comparableOfferCount").value(0))
                .andExpect(jsonPath("$.offers[0].freshness").value("UNKNOWN"))
                .andExpect(jsonPath("$.offers[0].reasons[0]").value("IDENTITY_MISMATCH"))
                .andExpect(jsonPath("$.offers[0].reasons.length()").value(1))
                .andExpect(jsonPath("$.offers[0].observedPrice").doesNotExist())
                .andExpect(jsonPath("$.offers[0].observedAt").doesNotExist())
                .andExpect(jsonPath("$.offers[0].lastVerifiedAt").doesNotExist())
                .andExpect(jsonPath("$.offers[0].productIdAtObservation").doesNotExist());
    }

    @Test void noObservationAndUnconfirmedIdentityAreDistinctWithoutInventedPrices() throws Exception {
        Long a = listing(retailerA, product, "no-observation", recent);
        Long b = listing(retailerB, product, "unconfirmed", recent);
        observation(retailerB, b, null, recent, "0.79", "IN_STOCK");
        mvc.perform(get("/api/products/{id}/prices", product))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalListings").value(2))
                .andExpect(jsonPath("$.comparableOfferCount").value(0))
                .andExpect(jsonPath("$.offers[0].listingId").value(a.intValue()))
                .andExpect(jsonPath("$.offers[0].reasons[0]").value("NO_OBSERVATION"))
                .andExpect(jsonPath("$.offers[0].observedPrice").doesNotExist())
                .andExpect(jsonPath("$.offers[1].listingId").value(b.intValue()))
                .andExpect(jsonPath("$.offers[1].reasons[0]").value("IDENTITY_UNCONFIRMED"))
                .andExpect(jsonPath("$.offers[1].observedPrice").doesNotExist())
                .andExpect(jsonPath("$.lowestComparableSellingPrice").doesNotExist());
    }

    @Test void freshnessUsesVerificationTimeNotCreationTime() throws Exception {
        Long a = listing(retailerA, product, "stale", stale);
        Long b = listing(retailerB, product, "reverified", recent);
        observation(retailerA, a, product, stale, "0.49", "IN_STOCK");
        Long historical = observation(retailerB, b, product, stale, "1.49", "IN_STOCK");
        Long verification = run(retailerB, recent, "SUCCESS");
        jdbc.update("""
                update price_observations set last_verified_collection_run_id=?, last_verified_at=?
                where id=?
                """, verification, recent, historical);
        mvc.perform(get("/api/products/{id}/prices", product))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.comparableOfferCount").value(1))
                .andExpect(jsonPath("$.lowestComparableSellingPrice").value(1.49))
                .andExpect(jsonPath("$.offers[0].listingId").value(b.intValue()))
                .andExpect(jsonPath("$.offers[0].observedAt").value(stale.toInstant().toString()))
                .andExpect(jsonPath("$.offers[0].lastVerifiedAt").value(recent.toInstant().toString()))
                .andExpect(jsonPath("$.offers[0].freshness").value("FRESH"))
                .andExpect(jsonPath("$.offers[1].listingId").value(a.intValue()))
                .andExpect(jsonPath("$.offers[1].freshness").value("STALE"))
                .andExpect(jsonPath("$.offers[1].reasons[0]").value("STALE"))
                .andExpect(jsonPath("$.offers[1].observedPrice.sellingPrice").value(0.49))
                .andExpect(jsonPath("$.offers[1].comparableSellingPrice").doesNotExist());
    }

    @Test void laterIncompleteListingSightingInvalidatesRecentPrice() throws Exception {
        Long a = listing(retailerA, product, "incomplete-sighting", recent);
        OffsetDateTime previous = recent.minusMinutes(10);
        observation(retailerA, a, product, previous, "0.99", "IN_STOCK");
        mvc.perform(get("/api/products/{id}/prices", product))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.offers[0].freshness").value("FRESH"))
                .andExpect(jsonPath("$.offers[0].listingLastSeenAt").value(recent.toInstant().toString()))
                .andExpect(jsonPath("$.offers[0].lastVerifiedAt").value(previous.toInstant().toString()))
                .andExpect(jsonPath("$.offers[0].reasons[0]").value("LATER_SEEN_WITHOUT_PRICE_VERIFICATION"))
                .andExpect(jsonPath("$.offers[0].observedPrice.sellingPrice").value(0.99))
                .andExpect(jsonPath("$.offers[0].comparableSellingPrice").doesNotExist());
    }

    @Test void incompatiblePackageBasisAndVariableWeightStayUnranked() throws Exception {
        Long a = listing(retailerA, product, "incompatible", recent);
        Long id = observation(retailerA, a, product, recent, "0.99", "IN_STOCK");
        jdbc.update("update price_observations set quantity_at_observation=2, pack_count_at_observation=2, price_basis='L' where id=?", id);
        mvc.perform(get("/api/products/{id}/prices", product))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.offers[0].reasons[0]").value("PACKAGE_CONTEXT_MISMATCH"))
                .andExpect(jsonPath("$.offers[0].reasons[1]").value("UNSUPPORTED_PRICE_BASIS"))
                .andExpect(jsonPath("$.offers[0].observedPrice.quantity").value(2))
                .andExpect(jsonPath("$.offers[0].observedPrice.packCount").value(2))
                .andExpect(jsonPath("$.offers[0].comparableSellingPrice").doesNotExist());
        jdbc.update("update products set variable_weight=true where id=?", product);
        mvc.perform(get("/api/products/{id}/prices", product))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.offers[0].reasons[0]").value("VARIABLE_WEIGHT"))
                .andExpect(jsonPath("$.comparableOfferCount").value(0));
    }

    @Test void partialCoverageAndOtherPriceTypesNeverSubstituteForSellingPrice() throws Exception {
        Long a = listing(retailerA, product, "partial", recent);
        Long b = listing(retailerB, product, "loyalty-only", recent);
        Long known = observation(retailerA, a, product, recent, "1.49", "IN_STOCK", "PARTIAL_SUCCESS");
        jdbc.update("update price_observations set partial_coverage=true, unit_price=1.49, unit_price_unit='L' where id=?", known);
        Long missing = observation(retailerB, b, product, recent, null, "IN_STOCK");
        jdbc.update("update price_observations set loyalty_price=0.49, regular_price=0.99, deposit_amount=0.10 where id=?", missing);
        mvc.perform(get("/api/products/{id}/prices", product))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.comparableOfferCount").value(1))
                .andExpect(jsonPath("$.lowestComparableSellingPrice").value(1.49))
                .andExpect(jsonPath("$.offers[0].observedPrice.partialCoverage").value(true))
                .andExpect(jsonPath("$.offers[0].observedPrice.unitPrice").value(1.49))
                .andExpect(jsonPath("$.offers[0].observedPrice.depositAmount").doesNotExist())
                .andExpect(jsonPath("$.offers[0].observedPrice.loyaltyPrice").doesNotExist())
                .andExpect(jsonPath("$.offers[1].reasons[0]").value("MISSING_SELLING_PRICE"))
                .andExpect(jsonPath("$.offers[1].observedPrice.loyaltyPrice").value(0.49))
                .andExpect(jsonPath("$.offers[1].observedPrice.regularPrice").value(0.99))
                .andExpect(jsonPath("$.offers[1].observedPrice.depositAmount").value(0.10))
                .andExpect(jsonPath("$.offers[1].comparableSellingPrice").doesNotExist());
    }

    @Test void unconfirmedPromotionAndFailedVerificationAreNotRanked() throws Exception {
        Long a = listing(retailerA, product, "promotion", recent);
        Long b = listing(retailerB, product, "failed", recent);
        Long promo = observation(retailerA, a, product, recent, "0.49", "IN_STOCK");
        jdbc.update("""
                update price_observations set promotion_description='Fixture card discount',
                    promotion_start_at=?, promotion_end_at=?, regular_price=1.49 where id=?
                """, recent.minusHours(1), recent.plusHours(1), promo);
        observation(retailerB, b, product, recent.minusMinutes(10), "0.99", "IN_STOCK");
        observation(retailerB, b, product, recent, "0.39", "IN_STOCK", "FAILED");

        mvc.perform(get("/api/products/{id}/prices", product))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.comparableOfferCount").value(0))
                .andExpect(jsonPath("$.lowestComparableSellingPrice").doesNotExist())
                .andExpect(jsonPath("$.offers[0].reasons[0]").value("PROMOTION_TERMS_UNCONFIRMED"))
                .andExpect(jsonPath("$.offers[0].observedPrice.promotionDescription").value("Fixture card discount"))
                .andExpect(jsonPath("$.offers[0].observedPrice.regularPrice").value(1.49))
                .andExpect(jsonPath("$.offers[1].reasons[0]").value("VERIFICATION_RUN_NOT_SUCCESSFUL"))
                .andExpect(jsonPath("$.offers[1].observedPrice.sellingPrice").value(0.39))
                .andExpect(jsonPath("$.offers[1].comparableSellingPrice").doesNotExist());
    }

    @Test void onlyCurrentlyActiveMatchedListingsAtActiveRetailersAppear() throws Exception {
        Long wanted = listing(retailerA, product, "wanted", recent);
        observation(retailerA, wanted, product, recent, "1.49", "IN_STOCK");
        Long inactive = listing(retailerA, product, "inactive", recent);
        observation(retailerA, inactive, product, recent, "0.49", "IN_STOCK");
        jdbc.update("update retailer_products set active=false where id=?", inactive);
        Long inactiveRetailer = listing(retailerB, product, "inactive-retailer", recent);
        observation(retailerB, inactiveRetailer, product, recent, "0.39", "IN_STOCK");
        jdbc.update("update retailers set active=false where id=?", retailerB);
        Long unlinked = listing(retailerA, null, "unmatched", recent);
        observation(retailerA, unlinked, product, recent, "0.29", "IN_STOCK");
        Long relinked = listing(retailerA, other, "relinked", recent);
        observation(retailerA, relinked, product, recent, "0.19", "IN_STOCK");
        mvc.perform(get("/api/products/{id}/prices", product))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalListings").value(1))
                .andExpect(jsonPath("$.offers[0].listingId").value(wanted.intValue()))
                .andExpect(jsonPath("$.lowestComparableSellingPrice").value(1.49));
    }

    @Test void emptyComparisonAndMissingOrInactiveProductsAreDistinct() throws Exception {
        mvc.perform(get("/api/products/{id}/prices", product))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalListings").value(0))
                .andExpect(jsonPath("$.comparableOfferCount").value(0))
                .andExpect(jsonPath("$.offers.length()").value(0))
                .andExpect(jsonPath("$.lowestComparableSellingPrice").doesNotExist());
        jdbc.update("update products set active=false where id=?", other);
        for (long id : List.of(other, Long.MAX_VALUE)) {
            mvc.perform(get("/api/products/{id}/prices", id))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"))
                    .andExpect(jsonPath("$.trace").doesNotExist());
        }
    }

    @Test void validationWriteRejectionAndDiscoveryRoutesWorkInRealContext() throws Exception {
        mvc.perform(get("/api/products/0/prices"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(get("/api/products/{id}/prices", product).param("size", "1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(post("/api/products/{id}/prices", product))
                .andExpect(status().isMethodNotAllowed());
        mvc.perform(delete("/api/products/{id}/prices", product))
                .andExpect(status().isMethodNotAllowed());
        mvc.perform(get("/api/products/{id}", product))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(product.intValue()))
                .andExpect(jsonPath("$.offers").doesNotExist());
    }

    @Test void oversizedComparisonReturnsConflictAndExactLimitRemainsComplete() throws Exception {
        jdbc.update("""
                insert into retailer_products(retailer_id, product_id, external_product_id,
                    original_name, matching_status, first_seen_at, last_seen_at)
                select ?, ?, 'price-api-fixture-bulk-' || n, 'Bulk fixture listing', 'MATCHED', ?, ?
                from generate_series(1, 501) n
                """, retailerA, product, recent, recent);
        mvc.perform(get("/api/products/{id}/prices", product))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COMPARISON_TOO_LARGE"))
                .andExpect(jsonPath("$.offers").doesNotExist())
                .andExpect(jsonPath("$.lowestComparableSellingPrice").doesNotExist());
        jdbc.update("""
                delete from retailer_products where retailer_id=?
                    and external_product_id='price-api-fixture-bulk-501'
                """, retailerA);
        mvc.perform(get("/api/products/{id}/prices", product))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalListings").value(500))
                .andExpect(jsonPath("$.offers.length()").value(500))
                .andExpect(jsonPath("$.comparableOfferCount").value(0))
                .andExpect(jsonPath("$.lowestComparableSellingPrice").doesNotExist());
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

    @Test void comparisonAndRejectedWritesLeaveAllDomainTablesUnchanged() throws Exception {
        Long a = listing(retailerA, product, "readonly", recent);
        observation(retailerA, a, product, stale, "0.49", "IN_STOCK");
        observation(retailerA, a, product, recent, "1.49", "IN_STOCK");
        var before = databaseSnapshot();
        mvc.perform(get("/api/products/{id}/prices", product))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lowestComparableSellingPrice").value(1.49));
        mvc.perform(get("/api/products/{id}/prices", product))
                .andExpect(status().isOk());
        mvc.perform(post("/api/products/{id}/prices", product))
                .andExpect(status().isMethodNotAllowed());
        assertEquals(before, databaseSnapshot());
        assertEquals(0L, jdbc.queryForObject("select count(*) from retailers where collection_enabled", Long.class));
    }
}
