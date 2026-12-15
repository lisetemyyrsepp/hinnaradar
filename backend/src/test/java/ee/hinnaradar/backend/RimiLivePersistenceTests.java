package ee.hinnaradar.backend;

import ee.hinnaradar.backend.collection.*;
import ee.hinnaradar.backend.collection.execution.*;
import ee.hinnaradar.backend.collection.http.*;
import ee.hinnaradar.backend.collection.ingestion.*;
import ee.hinnaradar.backend.collection.retailer.rimi.*;
import ee.hinnaradar.backend.persistence.enums.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import java.net.URI;
import java.net.http.HttpHeaders;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest
@Testcontainers
class RimiLivePersistenceTests {
    @Container @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18");
    @Autowired JdbcTemplate jdbc;
    @Autowired CollectionOwnershipService ownership;
    @Autowired CollectionIngestionService ingestion;
    @Autowired RetailerCollectorRegistry registry;
    static final URI URI_SAMPLE = URI.create("https://www.rimi.ee/epood/ee/tooted/piimatooted-munad-juust/piimad/piim/c/SH-11-8-37");
    Long retailer;
    @BeforeEach void setup() {
        retailer = jdbc.queryForObject("select id from retailers where code='rimi'", Long.class);
        assertFalse(registry.hasCollector("rimi"));
        jdbc.update("update retailers set collection_enabled=true where id=?", retailer);
    }
    @AfterEach void cleanup() {
        jdbc.update("delete from price_observations where retailer_id=?", retailer);
        jdbc.update("delete from retailer_products where retailer_id=?", retailer);
        jdbc.update("delete from collection_runs where retailer_id=?", retailer);
        jdbc.update("update retailers set collection_enabled=false where id=?", retailer);
    }
    Long acquire() { return ownership.acquire(retailer, CollectionTriggerType.MANUAL); }
    void finish(Long run) { ownership.complete(run, CollectionStatus.SUCCESS, null); }
    long count() { return jdbc.queryForObject("select count(*) from price_observations where retailer_id=?", Long.class, retailer); }
    CollectedProduct product(String amount, boolean partial) {
        return new CollectedProduct("test-1", "Test milk", null,null,null,null,null,null,null,
            new CollectedPriceState(!partial, PriceBasis.PACKAGE,null,null,null,new BigDecimal(amount),null,null,null,null,null,AvailabilityStatus.IN_STOCK,null,null,null,partial));
    }
    @Test void partialHistoryAndCoverage() {
        Long a=acquire(); var first=ingestion.ingest(retailer,a,product("2.49",true)); finish(a);
        assertEquals(PriceObservationOutcome.CREATED,first.priceOutcome());
        assertTrue(jdbc.queryForObject("select partial_coverage from price_observations where id=?",Boolean.class,first.priceObservationId()));
        Long b=acquire(); var same=ingestion.ingest(retailer,b,product("2.4900",true)); finish(b);
        assertEquals(PriceObservationOutcome.VERIFIED,same.priceOutcome());
        assertEquals(first.priceObservationId(),same.priceObservationId());
        Long c=acquire(); var changed=ingestion.ingest(retailer,c,product("2.59",true)); finish(c);
        assertEquals(PriceObservationOutcome.CREATED,changed.priceOutcome());
        Long d=acquire(); var full=ingestion.ingest(retailer,d,product("2.59",false)); finish(d);
        assertEquals(PriceObservationOutcome.CREATED,full.priceOutcome());
        assertEquals(3L,count());
        assertFalse(jdbc.queryForObject("select partial_coverage from price_observations where id=?",Boolean.class,full.priceObservationId()));
        assertEquals(0,new BigDecimal("2.49").compareTo(jdbc.queryForObject("select selling_price from price_observations where id=?",BigDecimal.class,first.priceObservationId())));
    }
    @Test void finishedRunCannotPersistPartialPrice() {
        Long run=acquire(); finish(run);
        assertThrows(CollectionOwnershipException.class,()->ingestion.ingest(retailer,run,product("2.49",true)));
        assertEquals(0L,count());
    }
    @Test void conflictingPriceIsNotPersisted() {
        var p=new RimiHtmlCatalogueParser.Product("123","Test",null,null,URI_SAMPLE,null,new BigDecimal("2.49"),"tk",null,null,null,null,"IN_STOCK",null,true);
        Long run=acquire(); var result=ingestion.ingest(retailer,run,new RimiHtmlProductMapper().map(p));
        assertEquals(PriceObservationOutcome.INCOMPLETE,result.priceOutcome());
        assertEquals(0L,count());
    }
    @Test void savedCatalogueThroughCollectorAndDatabase() throws Exception {
        String sample=System.getenv("HINNARADAR_RIMI_SAMPLE");
        Assumptions.assumeTrue(sample!=null,"Optional local real HTML sample");
        byte[] bytes=Files.readString(Path.of(sample),StandardCharsets.UTF_8).getBytes(StandardCharsets.UTF_8);
        var http=mock(CollectionHttpClient.class);
        when(http.get(new CollectionHttpRequest("rimi",URI_SAMPLE))).thenReturn(new CollectionHttpResponse(URI_SAMPLE,200,HttpHeaders.of(Map.of(),(a,b)->true),bytes,1));
        var collector=new RimiLiveCollector(new RimiHttpCatalogueSource(http,new RimiHtmlCatalogueParser(),1,20),URI_SAMPLE);
        Long run=acquire();
        collector.collect(new CollectionContext(retailer,run,"rimi","https://www.rimi.ee",CollectionTriggerType.MANUAL),p->assertEquals(PriceObservationOutcome.CREATED,ingestion.ingest(retailer,run,p).priceOutcome()));
        finish(run);
        assertEquals(15L,count());
        assertEquals(11L,jdbc.queryForObject("select count(*) from price_observations where retailer_id=? and selling_price is not null and unit_price is not null",Long.class,retailer));
        assertEquals(4L,jdbc.queryForObject("select count(*) from price_observations where retailer_id=? and availability_status='UNAVAILABLE' and selling_price is null",Long.class,retailer));
        assertEquals(15L,jdbc.queryForObject("select count(*) from price_observations where retailer_id=? and partial_coverage and loyalty_price is null and deposit_amount is null",Long.class,retailer));
        assertEquals(0,new BigDecimal("2.49").compareTo(jdbc.queryForObject("select po.selling_price from price_observations po join retailer_products rp on rp.id=po.retailer_product_id where po.retailer_id=? and rp.external_product_id='925074'",BigDecimal.class,retailer)));
        assertEquals(15,jdbc.queryForObject("select observations_created from collection_runs where id=?",Integer.class,run));
        verify(http).get(new CollectionHttpRequest("rimi",URI_SAMPLE));
    }
}