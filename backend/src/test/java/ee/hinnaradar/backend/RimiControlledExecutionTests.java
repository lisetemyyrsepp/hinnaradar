package ee.hinnaradar.backend;

import ee.hinnaradar.backend.collection.execution.*;
import ee.hinnaradar.backend.collection.http.*;
import ee.hinnaradar.backend.persistence.enums.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import java.net.URI;
import java.net.http.HttpHeaders;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = "hinnaradar.collection.rimi.enabled=true")
@Testcontainers
class RimiControlledExecutionTests {
    @Container @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18");
    @Autowired JdbcTemplate jdbc;
    @Autowired CollectionExecutionService execution;
    @Autowired RetailerCollectorRegistry registry;
    @MockitoBean CollectionHttpClient http;
    static final URI PAGE = URI.create("https://www.rimi.ee/epood/ee/tooted/piimatooted-munad-juust/piimad/piim/c/SH-11-8-37");
    Long retailer;
    @BeforeEach void setup() {
        retailer = jdbc.queryForObject("select id from retailers where code='rimi'", Long.class);
        assertTrue(registry.hasCollector("rimi"));
        assertFalse(jdbc.queryForObject("select collection_enabled from retailers where id=?", Boolean.class, retailer));
    }
    @AfterEach void cleanup() {
        jdbc.update("delete from price_observations where retailer_id=?", retailer);
        jdbc.update("delete from retailer_products where retailer_id=?", retailer);
        jdbc.update("delete from collection_runs where retailer_id=?", retailer);
        jdbc.update("update retailers set collection_enabled=false where id=?", retailer);
    }
    void enable() { jdbc.update("update retailers set collection_enabled=true where id=?", retailer); }
    void response(String amount) throws Exception {
        String html = """
            <ul class="product-grid"><li><div class="card" data-product-code="123"
            data-gtm-eec-product='{"id":"123","currency":"EUR","price":%s}'>
            <a class="card__url" href="/epood/ee/tooted/test/p/123">Test</a>
            <div class="card__name">Synthetic milk 1l</div>
            <div class="card__price"><span class="sr-only">%s \u20ac per tk</span></div>
            <div class="card__cart-btn"></div></div></li></ul>
            """.formatted(amount, amount);
        when(http.get(new CollectionHttpRequest("rimi", PAGE))).thenReturn(
            new CollectionHttpResponse(PAGE, 200, HttpHeaders.of(Map.of(), (a,b)->true), html.getBytes(StandardCharsets.UTF_8), 1));
    }
    CollectionExecutionResult run() { return execution.execute(retailer, CollectionTriggerType.MANUAL); }
    @Test void disabledDatabaseBlocksRequests() {
        assertThrows(IllegalStateException.class, this::run);
        verifyNoInteractions(http);
    }
    @Test void executesVerifiesAndRecordsChanges() throws Exception {
        enable(); response("2.49");
        var first = run();
        assertEquals(CollectionStatus.SUCCESS, first.status());
        assertEquals(1, first.productsCreated());
        assertEquals(1, first.observationsCreated());
        var second = run();
        assertEquals(CollectionStatus.SUCCESS, second.status());
        assertEquals(0, second.observationsCreated());
        response("2.59");
        var third = run();
        assertEquals(CollectionStatus.SUCCESS, third.status());
        assertEquals(1, third.observationsCreated());
        assertEquals(2L, jdbc.queryForObject("select count(*) from price_observations where retailer_id=? and partial_coverage", Long.class, retailer));
    }
    @Test void scheduledTriggerDoesNotRequest() {
        enable();
        var result = execution.execute(retailer, CollectionTriggerType.SCHEDULED);
        assertEquals(CollectionStatus.FAILED, result.status());
        verifyNoInteractions(http);
    }
}
