package ee.hinnaradar.backend.collection.retailer.rimi;
import java.math.BigDecimal;
import java.net.URI;
import org.junit.jupiter.api.Test;
import ee.hinnaradar.backend.persistence.enums.QuantityUnit;
import static org.junit.jupiter.api.Assertions.*;
class RimiQuantityTests {
    private ee.hinnaradar.backend.collection.ingestion.CollectedProduct map(String raw) {
        return new RimiHtmlProductMapper().map(new RimiHtmlCatalogueParser.Product("123", "Test", null, null,
            URI.create("https://www.rimi.ee/epood/ee/tooted/test/p/123"), null, new BigDecimal("2.49"), "tk", null,
            new BigDecimal("1.25"), "kg", raw, "IN_STOCK", null, false));
    }
    private void check(String raw, String amount, QuantityUnit unit) {
        var p = map(raw); var s = p.priceState();
        assertEquals(0, new BigDecimal(amount).compareTo(s.quantity()));
        assertEquals(unit, s.quantityUnit());
        assertEquals(raw, p.originalQuantity());
        assertEquals(QuantityUnit.KG, s.unitPriceUnit());
        assertTrue(s.partialCoverage());
    }
    @Test void grams() { check("500 g", "0.5", QuantityUnit.KG); }
    @Test void millilitres() { check("330 ml", "0.33", QuantityUnit.L); }
    @Test void decimals() { check("1,5 kg", "1.5", QuantityUnit.KG); check("2.5 l", "2.5", QuantityUnit.L); }
    @Test void unknownAndAmbiguous() {
        for (String raw : new String[]{null,"0 g","6 x 330 ml","2 pcs","0.00001 g"}) {
            var s = map(raw).priceState(); assertNull(s.quantity()); assertNull(s.quantityUnit()); assertTrue(s.partialCoverage());
        }
    }
}