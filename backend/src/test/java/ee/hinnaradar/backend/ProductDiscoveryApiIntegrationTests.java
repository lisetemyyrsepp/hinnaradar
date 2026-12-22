package ee.hinnaradar.backend;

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

/** Full application context and real PostgreSQL, with no live retailer traffic. */
@SpringBootTest(properties = {
        "hinnaradar.collection.rimi.enabled=false",
        "hinnaradar.collection.scheduling.enabled=false",
        "hinnaradar.collection.recovery.enabled=false",
        "spring.jpa.open-in-view=false"
})
@Testcontainers
class ProductDiscoveryApiIntegrationTests {
    @Container @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18");

    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    private MockMvc mvc;
    private Long a, b, emptyBrand, root, dairy, plant;
    private Long milkA, milkB, oat, literal, plain, hidden, listing, run;

    @BeforeEach void setup() {
        // Load the real MVC infrastructure, advice, services and repositories.
        // No @Transactional on the test: HTTP reads use their own transactions.
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        a = brand("API Fixture A");
        b = brand("API Fixture B");
        emptyBrand = brand("API Fixture Empty");
        root = category("API Fixture Food", "api-fixture-food", null);
        dairy = category("API Fixture Dairy", "api-fixture-dairy", root);
        plant = category("API Fixture Plant", "api-fixture-plant", root);

        milkA = product("Õrn TÄISPIIM 2,5%", "api fixture milk", a, dairy, true);
        milkB = product("Täispiim 3,5%", "api fixture milk", b, dairy, true);
        oat = product("Kaerajook", "api fixture oat alias", a, plant, true);
        literal = product("API Fixture 50%_! Special", "api fixture literal", null, null, true);
        plain = product("API Fixture 50AB Special", "api fixture plain", null, null, true);
        hidden = product("Täispiim Hidden", "api fixture hidden", a, dairy, false);

        jdbc.update("""
                update products set quantity=2, quantity_unit='L', pack_count=2,
                    description='Õrn piim, katsekirjeldus',
                    image_url='https://example.invalid/fixture.png'
                where id=?
                """, milkA);
        jdbc.update("""
                insert into product_identifiers(product_id, identifier_type, identifier_value)
                values (?, 'GTIN', '00012345600012')
                """, milkA);

        Long retailer = jdbc.queryForObject("select id from retailers where code='rimi'", Long.class);
        listing = jdbc.queryForObject("""
                insert into retailer_products(retailer_id, product_id, external_product_id,
                    original_name, matching_status, first_seen_at, last_seen_at)
                values (?, ?, 'api-fixture-matched', 'Private fixture listing', 'MATCHED',
                    current_timestamp, current_timestamp) returning id
                """, Long.class, retailer, milkA);
        jdbc.update("""
                insert into retailer_products(retailer_id, external_product_id, original_name,
                    first_seen_at, last_seen_at)
                values (?, 'api-fixture-unmatched', 'Unmatched fixture listing',
                    current_timestamp, current_timestamp)
                """, retailer);
        run = jdbc.queryForObject("""
                insert into collection_runs(retailer_id, status, trigger_type, started_at,
                    finished_at, last_heartbeat_at, lease_expires_at, observations_created)
                values (?, 'SUCCESS', 'MANUAL', current_timestamp, current_timestamp,
                    current_timestamp, current_timestamp + interval '1 minute', 1)
                returning id
                """, Long.class, retailer);
        jdbc.update("""
                insert into price_observations(retailer_id, retailer_product_id,
                    collection_run_id, last_verified_collection_run_id, product_id_at_observation,
                    price_basis, selling_price, availability_status, observed_at, last_verified_at)
                values (?, ?, ?, ?, ?, 'PACKAGE', 2.49, 'IN_STOCK', current_timestamp, current_timestamp)
                """, retailer, listing, run, run, milkA);
    }

    @AfterEach void cleanup() {
        // Only fixture rows in the isolated container, in foreign-key order.
        jdbc.update("delete from price_observations where retailer_product_id=?", listing);
        jdbc.update("delete from collection_runs where id=?", run);
        jdbc.update("delete from retailer_products where external_product_id in ('api-fixture-matched','api-fixture-unmatched')");
        jdbc.update("delete from product_identifiers where product_id=?", milkA);
        jdbc.update("delete from products where normalized_name like 'api fixture %'");
        jdbc.update("delete from categories where slug in ('api-fixture-dairy','api-fixture-plant')");
        jdbc.update("delete from categories where slug='api-fixture-food'");
        jdbc.update("delete from brands where normalized_name like 'api fixture %'");
    }

    private Long brand(String name) {
        return jdbc.queryForObject("""
                insert into brands(name, normalized_name) values (?, lower(?)) returning id
                """, Long.class, name, name);
    }

    private Long category(String name, String slug, Long parentId) {
        return jdbc.queryForObject("""
                insert into categories(name, slug, parent_id) values (?, ?, ?) returning id
                """, Long.class, name, slug, parentId);
    }

    private Long product(String name, String normalizedName, Long brandId,
                         Long categoryId, boolean active) {
        return jdbc.queryForObject("""
                insert into products(name, normalized_name, brand_id, category_id, active)
                values (?, ?, ?, ?, ?) returning id
                """, Long.class, name, normalizedName, brandId, categoryId, active);
    }

    @Test void defaultSearchListsOnlyActiveCanonicalProducts() throws Exception {
        mvc.perform(get("/api/products").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.items.length()").value(5))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.hasNext").value(false))
                .andExpect(jsonPath("$.hasPrevious").value(false))
                .andExpect(jsonPath("$.items[0].id").value(literal.intValue()))
                .andExpect(jsonPath("$.items[1].id").value(milkA.intValue()))
                .andExpect(jsonPath("$.items[2].id").value(milkB.intValue()))
                .andExpect(jsonPath("$.items[3].id").value(oat.intValue()))
                .andExpect(jsonPath("$.items[4].id").value(plain.intValue()));
    }

    @Test void unicodeAndNormalizedNameSearchRoundTrip() throws Exception {
        mvc.perform(get("/api/products").param("q", "  õRN täispiim  "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].name").value("Õrn TÄISPIIM 2,5%"));
        mvc.perform(get("/api/products").param("q", "OAT ALIAS"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(oat.intValue()))
                .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/api/products").param("q", "taispiim"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test void wildcardsAndSqlLookingTextRemainLiteral() throws Exception {
        mvc.perform(get("/api/products").param("q", "50%_!"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].id").value(literal.intValue()));
        mvc.perform(get("/api/products").param("q", "%' OR 1=1 --"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test void combinedFiltersAndExactParentSemantics() throws Exception {
        mvc.perform(get("/api/products").param("q", "täispiim")
                        .param("brandId", a.toString()).param("categoryId", dairy.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].id").value(milkA.intValue()));
        mvc.perform(get("/api/products").param("categoryId", root.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/products").param("brandId", a.toString()).param("categoryId", plant.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(oat.intValue()));
    }

    @Test void deterministicPaginationAndBeyondEnd() throws Exception {
        for (int page = 0; page < 2; page++) {
            mvc.perform(get("/api/products").param("q", "täispiim")
                            .param("size", "1").param("page", Integer.toString(page)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(2))
                    .andExpect(jsonPath("$.totalPages").value(2))
                    .andExpect(jsonPath("$.page").value(page))
                    .andExpect(jsonPath("$.items[0].id").value(page == 0 ? milkA.intValue() : milkB.intValue()))
                    .andExpect(jsonPath("$.hasNext").value(page == 0))
                    .andExpect(jsonPath("$.hasPrevious").value(page == 1));
        }
        mvc.perform(get("/api/products").param("q", "täispiim").param("size", "1").param("page", "8"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.hasPrevious").value(true));
    }

    @Test void productDetailsMapMetadataAndExcludePrivatePersistenceFields() throws Exception {
        mvc.perform(get("/api/products/{id}", milkA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(milkA.intValue()))
                .andExpect(jsonPath("$.brand.id").value(a.intValue()))
                .andExpect(jsonPath("$.brand.name").value("API Fixture A"))
                .andExpect(jsonPath("$.category.id").value(dairy.intValue()))
                .andExpect(jsonPath("$.category.slug").value("api-fixture-dairy"))
                .andExpect(jsonPath("$.description").value("Õrn piim, katsekirjeldus"))
                .andExpect(jsonPath("$.quantity").value(2))
                .andExpect(jsonPath("$.quantityUnit").value("L"))
                .andExpect(jsonPath("$.packCount").value(2))
                .andExpect(jsonPath("$.variableWeight").value(false))
                .andExpect(jsonPath("$.imageUrl").value("https://example.invalid/fixture.png"))
                .andExpect(jsonPath("$.normalizedName").doesNotExist())
                .andExpect(jsonPath("$.identifiers").doesNotExist())
                .andExpect(jsonPath("$.retailerProducts").doesNotExist())
                .andExpect(jsonPath("$.priceObservations").doesNotExist())
                .andExpect(jsonPath("$.sellingPrice").doesNotExist())
                .andExpect(jsonPath("$.offers").doesNotExist())
                .andExpect(jsonPath("$.createdAt").doesNotExist());
        mvc.perform(get("/api/products").param("q", "õrn"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(milkA.intValue()))
                .andExpect(jsonPath("$.items[0].description").doesNotExist())
                .andExpect(jsonPath("$.items[0].sellingPrice").doesNotExist());
    }

    @Test void unknownAndOptionalMetadataDoNotInventValues() throws Exception {
        mvc.perform(get("/api/products/{id}", literal))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.brand").doesNotExist())
                .andExpect(jsonPath("$.category").doesNotExist())
                .andExpect(jsonPath("$.quantity").doesNotExist())
                .andExpect(jsonPath("$.quantityUnit").doesNotExist())
                .andExpect(jsonPath("$.imageUrl").doesNotExist());
        mvc.perform(get("/api/products").param("q", "Unmatched fixture listing"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/products").param("brandId", Long.toString(Long.MAX_VALUE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));
    }

    @Test void brandsArePagedAndCanBeUsedAsFilterIds() throws Exception {
        mvc.perform(get("/api/brands").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(a.intValue()))
                .andExpect(jsonPath("$.items[1].id").value(b.intValue()))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.hasNext").value(true));
        mvc.perform(get("/api/brands").param("size", "2").param("page", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(emptyBrand.intValue()))
                .andExpect(jsonPath("$.hasNext").value(false));
        mvc.perform(get("/api/products").param("brandId", a.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));
        mvc.perform(get("/api/products").param("brandId", emptyBrand.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test void categoriesExposeFlatHierarchyAndFilterIds() throws Exception {
        mvc.perform(get("/api/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.items[0].id").value(dairy.intValue()))
                .andExpect(jsonPath("$.items[0].parentId").value(root.intValue()))
                .andExpect(jsonPath("$.items[1].id").value(root.intValue()))
                .andExpect(jsonPath("$.items[1].parentId").doesNotExist())
                .andExpect(jsonPath("$.items[2].id").value(plant.intValue()))
                .andExpect(jsonPath("$.items[2].parentId").value(root.intValue()));
        mvc.perform(get("/api/products").param("categoryId", dairy.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test void missingAndInactiveDetailsHaveSameSafeError() throws Exception {
        for (long id : List.of(hidden, Long.MAX_VALUE)) {
            mvc.perform(get("/api/products/{id}", id))
                    .andExpect(status().isNotFound())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"))
                    .andExpect(jsonPath("$.message").value("Product not found"))
                    .andExpect(jsonPath("$.trace").doesNotExist());
        }
    }

    @Test void invalidRequestsAreRejectedAcrossAllControllers() throws Exception {
        mvc.perform(get("/api/products").param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(get("/api/products").param("q", "a", "b"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(get("/api/products/0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(get("/api/brands").param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(get("/api/categories").param("sort", "name"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.trace").doesNotExist());
    }

    private Map<String, String> databaseSnapshot() {
        Map<String, String> result = new LinkedHashMap<>();
        // Table names are fixed test constants, never derived from HTTP input.
        for (String table : List.of("products", "brands", "categories", "product_identifiers",
                "retailers", "retailer_products", "collection_runs", "price_observations")) {
            result.put(table, jdbc.queryForObject(
                    "select coalesce(jsonb_agg(to_jsonb(t) order by t.id), '[]'::jsonb)::text from "
                            + table + " t", String.class));
        }
        return result;
    }

    @Test void readsAndRejectedWritesLeaveDatabaseUnchanged() throws Exception {
        var before = databaseSnapshot();
        mvc.perform(get("/api/products")).andExpect(status().isOk());
        mvc.perform(get("/api/products/{id}", milkA)).andExpect(status().isOk());
        mvc.perform(get("/api/brands")).andExpect(status().isOk());
        mvc.perform(get("/api/categories")).andExpect(status().isOk());
        mvc.perform(post("/api/products")).andExpect(status().isMethodNotAllowed());
        mvc.perform(delete("/api/products/{id}", milkA)).andExpect(status().isMethodNotAllowed());
        mvc.perform(post("/api/brands")).andExpect(status().isMethodNotAllowed());
        mvc.perform(delete("/api/categories")).andExpect(status().isMethodNotAllowed());
        assertEquals(before, databaseSnapshot());
        assertEquals(0L, jdbc.queryForObject(
                "select count(*) from retailers where collection_enabled", Long.class));
    }
}
