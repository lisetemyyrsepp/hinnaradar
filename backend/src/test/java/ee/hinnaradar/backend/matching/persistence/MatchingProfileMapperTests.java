package ee.hinnaradar.backend.matching.persistence;

import ee.hinnaradar.backend.matching.barcode.ExactGtinMatcher.BarcodeEvidence;
import ee.hinnaradar.backend.matching.barcode.ExactGtinMatcher.Provenance;
import ee.hinnaradar.backend.matching.decision.ProductMatchingDecisionEngine;
import ee.hinnaradar.backend.matching.decision.ProductMatchingDecisionEngine.Outcome;
import ee.hinnaradar.backend.matching.decision.ProductMatchingDecisionEngine.Reason;
import ee.hinnaradar.backend.matching.normalization.ProductAttributeNormalizer.QuantityStatus;
import ee.hinnaradar.backend.persistence.entity.Product;
import ee.hinnaradar.backend.persistence.entity.Retailer;
import ee.hinnaradar.backend.persistence.entity.RetailerProduct;
import ee.hinnaradar.backend.persistence.enums.QuantityUnit;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MatchingProfileMapperTests {
    private final MatchingProfileMapper mapper = new MatchingProfileMapper();
    private final BarcodeEvidence verified = new BarcodeEvidence("4006381333931", Provenance.VERIFIED_GLOBAL_GTIN);

    private Product product(String name, String total, int count) throws Exception {
        var product = Product.create(name, name);
        // Give the otherwise transient test entity a synthetic persistent ID.
        var id = Product.class.getDeclaredField("id");
        id.setAccessible(true);
        id.set(product, 1L);
        if (total != null) product.setQuantity(new BigDecimal(total), QuantityUnit.L);
        product.setPackCount(count);
        return product;
    }

    private RetailerProduct listing(String name, String quantity) {
        var retailer = Retailer.create("Fixture", "fixture", "https://example.invalid");
        var listing = RetailerProduct.create(retailer, "listing-1", name, Instant.EPOCH);
        listing.setOriginalQuantity(quantity);
        return listing;
    }

    @Test void databaseDefaultPackCountDoesNotInventExplicitEvidence() throws Exception {
        var candidate = mapper.product(product("Fixture milk 1 L", "1.0000", 1), List.of(verified));
        assertNull(candidate.attributes().quantity().value().packCount());
        var query = mapper.listing(listing("Fixture milk 1000 ml", null), verified);
        var decision = new ProductMatchingDecisionEngine().decide(query, List.of(candidate));
        assertEquals(Outcome.MATCHED, decision.outcome());
    }

    @Test void totalQuantityMustNotBeMultipliedAgain() throws Exception {
        var candidate = mapper.product(product("Fixture milk 2x500 ml", "1.0000", 2), List.of(verified));
        var quantity = candidate.attributes().quantity().value();
        assertEquals(BigDecimal.ONE, quantity.total());
        assertEquals(Integer.valueOf(2), quantity.packCount());
        var query = mapper.listing(listing("Fixture milk 2 x 500 ml", "1 l"), verified);
        assertEquals(Outcome.MATCHED, new ProductMatchingDecisionEngine().decide(query, List.of(candidate)).outcome());
    }

    @Test void quantityConflictIsNotDiscarded() throws Exception {
        var candidate = mapper.product(product("Fixture milk 500 ml", "1.0000", 1), List.of(verified));
        assertEquals(QuantityStatus.CONFLICT, candidate.attributes().quantity().status());
    }

    @Test void namePackCountMustAgreeWithDatabase() throws Exception {
        var candidate = mapper.product(product("Fixture milk 2x500 ml", "1.0000", 1), List.of(verified));
        assertEquals(QuantityStatus.CONFLICT, candidate.attributes().quantity().status());
    }

    @Test void nameOnlyAmountCannotEstablishStoredMultipackTotal() throws Exception {
        var candidate = mapper.product(product("Fixture milk 500 ml", null, 2), List.of(verified));
        assertEquals(QuantityStatus.AMBIGUOUS, candidate.attributes().quantity().status());
    }

    @Test void oneSidedExplicitPackCountStillRequiresReview() throws Exception {
        var candidate = mapper.product(product("Fixture milk 1 L", "1.0000", 1), List.of(verified));
        var query = mapper.listing(listing("Fixture milk 1x1 L", null), verified);
        var result = new ProductMatchingDecisionEngine().decide(query, List.of(candidate));
        assertEquals(Reason.GTIN_INSUFFICIENT_CORROBORATION, result.reason());
    }

    @Test void rawBarcodeDoesNotOverrideSuppliedProvenance() {
        var listing = listing("Fixture milk 1 L", null);
        listing.setOriginalBarcode("4006381333931");
        var query = mapper.listing(listing, new BarcodeEvidence(listing.getOriginalBarcode(), Provenance.UNVERIFIED));
        assertEquals(Provenance.UNVERIFIED, query.barcode().provenance());
    }

    @Test void variableWeightFlagIsPreserved() throws Exception {
        var product = product("Fixture milk 1 L", "1", 1);
        product.setVariableWeight(true);
        assertTrue(mapper.product(product, List.of(verified)).variableWeight());
    }
}
