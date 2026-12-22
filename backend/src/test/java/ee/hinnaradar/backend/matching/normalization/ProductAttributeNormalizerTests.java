package ee.hinnaradar.backend.matching.normalization;

import ee.hinnaradar.backend.persistence.enums.QuantityUnit;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import static ee.hinnaradar.backend.matching.normalization.ProductAttributeNormalizer.QuantitySource.*;
import static ee.hinnaradar.backend.matching.normalization.ProductAttributeNormalizer.QuantityStatus.*;
import static org.junit.jupiter.api.Assertions.*;

class ProductAttributeNormalizerTests {
    private final ProductAttributeNormalizer normalizer = new ProductAttributeNormalizer();

    @Test void estonianNamesNormalizeWithoutLosingFatPercentage() {
        assertEquals("piim alma 2.5% 1.5l",
                normalizer.normalizeName("  Piim ALMA 2,5%, 1,5 L  "));
        assertEquals(normalizer.normalizeName("Piim ALMA 2,5%, 1,5L"),
                normalizer.normalizeName("piim Alma 2.5% 1.5 l"));
        assertNotEquals(normalizer.normalizeName("Piim ALMA 2,5% 1L"),
                normalizer.normalizeName("Piim ALMA 3,2% 1L"));
    }

    @Test void preservesVariantsAndDiacritics() {
        assertEquals("täispiim 3.6-4.2% 1l",
                normalizer.normalizeName("Täispiim 3,6 – 4,2 % 1 L"));
        assertNotEquals(normalizer.normalizeName("Õunajook 1L"), normalizer.normalizeName("Ounajook 1L"));
        assertNotEquals(normalizer.normalizeName("Piim laktoosivaba 1L"), normalizer.normalizeName("Piim 1L"));
        assertNotEquals(normalizer.normalizeName("Piim UHT 1L"), normalizer.normalizeName("Piim 1L"));
        assertNotEquals(normalizer.normalizeName("Piim A+B 1L"), normalizer.normalizeName("Piim AB 1L"));
    }

    @Test void normalizesUnicodeWhitespaceAndEquivalentCombiningCharacters() {
        assertEquals("täispiim 1l", normalizer.normalizeName("Ta\u0308ispiim\u00a0 1\u202fL"));
        assertEquals("mo saaremaa", normalizer.normalizeBrand("  MO\u00a0 SAAREMAA  "));
    }

    @Test void brandMustBeExplicit() {
        assertNull(normalizer.normalize("Piim FARMI 1L", null, null).normalizedBrand());
        assertNull(normalizer.normalizeBrand("   "));
        assertEquals("farmi", normalizer.normalizeBrand("FARMI"));
        assertNotEquals(normalizer.normalizeBrand("Farm Milk"), normalizer.normalizeBrand("Farmi"));
    }

    @Test void rejectsMissingOrInvalidProductNames() {
        assertThrows(IllegalArgumentException.class, () -> normalizer.normalizeName(null));
        assertThrows(IllegalArgumentException.class, () -> normalizer.normalizeName("  "));
        assertThrows(IllegalArgumentException.class, () -> normalizer.normalizeName("Piim\u0000"));
        assertThrows(IllegalArgumentException.class, () -> normalizer.normalizeName("a".repeat(4097)));
    }

    @Test void convertsGramsAndMillilitresExactly() {
        quantity("Piim", "500 ml", "0.5", QuantityUnit.L, null, EXPLICIT);
        quantity("Või", "200g", "0.2", QuantityUnit.KG, null, EXPLICIT);
        quantity("Kondenspiim", "385 g", "0.385", QuantityUnit.KG, null, EXPLICIT);
        quantity("Vesi", "1,5 L", "1.5", QuantityUnit.L, null, EXPLICIT);
    }

    @Test void extractsOneQuantityFromNameWithoutConfusingPercentage() {
        quantity("Täispiim 3,6-4,2%, 1L", null, "1", QuantityUnit.L, null, NAME);
        quantity("Eesti piim FARM MILK 2,5%, 1L kile", null, "1", QuantityUnit.L, null, NAME);
        quantity("Piim test,500ml kile", null, "0.5", QuantityUnit.L, null, NAME);
        quantity("Kondenspiim 397g", null, "0.397", QuantityUnit.KG, null, NAME);
        problem("Piim 2,5%", null, UNKNOWN);
    }

    @Test void explicitMultipackUsesTotalQuantityAndRetainsPackCount() {
        quantity("Piim 2 × 500ml", null, "1", QuantityUnit.L, 2, NAME);
        quantity("Piim", "6x200ml", "1.2", QuantityUnit.L, 6, EXPLICIT);
        quantity("Või 200g x 3", null, "0.6", QuantityUnit.KG, 3, NAME);
        quantity("Piim 1L", null, "1", QuantityUnit.L, null, NAME);
        assertNotEquals(normalizer.normalizeQuantity("Piim 2x500ml", null).value(),
                normalizer.normalizeQuantity("Piim 1L", null).value());
    }

    @Test void pieceCountIsNotAssumedToBePackCount() {
        quantity("Munad 6tk", null, "6", QuantityUnit.PCS, null, NAME);
        quantity("Munad", "2 x 6 tk", "12", QuantityUnit.PCS, 2, EXPLICIT);
        problem("Munad", "1.5 tk", INVALID);
        problem("Munad", "2 x 0.5 tk", INVALID);
    }

    @Test void agreesAcrossEquivalentUnitsAndRetainsExplicitPackCount() {
        quantity("Piim 500ml", "0,5L", "0.5", QuantityUnit.L, null, BOTH);
        quantity("Piim 2x500ml", "1L", "1", QuantityUnit.L, 2, BOTH);
        quantity("Piim 1L", "2x500ml", "1", QuantityUnit.L, 2, BOTH);
    }

    @Test void contradictoryQuantitiesNeverProduceMatchableQuantity() {
        problem("Piim 1L", "500ml", CONFLICT);
        problem("Piim 1L", "1kg", CONFLICT);
        problem("Piim 2x500ml", "4x250ml", CONFLICT);
        problem("Munad 6tk", "10tk", CONFLICT);
    }

    @Test void ambiguousMultipleQuantitiesAndRangesAreWithheld() {
        problem("Piim 500ml + 100ml", null, AMBIGUOUS);
        problem("Piim 500ml / 1L", "500ml", AMBIGUOUS);
        problem("Kala 400-600g", null, AMBIGUOUS);
        problem("Kala 400 – 600 g", "500g", AMBIGUOUS);
        problem("Piim 2x500ml x 2", null, AMBIGUOUS);
        problem("Piim 2.5 x 500ml", null, AMBIGUOUS);
    }

    @Test void approximateNegativeAndRateExpressionsAreNotFixedQuantities() {
        problem("Kala ~500g", null, AMBIGUOUS);
        problem("Kala umbes 500g", null, AMBIGUOUS);
        problem("Kala -500g", null, AMBIGUOUS);
        problem("Kala 1kg/kg", null, AMBIGUOUS);
        problem("Kala", "~500g", INVALID);
        problem("Kala", "-500g", INVALID);
    }

    @Test void invalidExplicitDataDoesNotFallBackToName() {
        problem("Piim 1L", "1-2 L", INVALID);
        problem("Piim 1L", "0ml", INVALID);
        problem("Piim 1L", "1 cl", INVALID);
        problem("Piim 1L", "1.00001L", INVALID);
        problem("Piim 1L", "1001x1ml", INVALID);
        problem("Piim 1L", "99999999kg x 2", INVALID);
    }

    @Test void missingDataRemainsUnknown() {
        problem("Piim UHT", null, UNKNOWN);
        problem("Piim ALMA", "   ", UNKNOWN);
        problem("Piim Vit200ml", null, AMBIGUOUS);
        problem("Piim 1.2.3L", null, AMBIGUOUS);
    }

    @Test void groupedNumbersDoNotBecomeFalseSmallQuantities() {
        problem("Jahu 1 500g", null, AMBIGUOUS);
        problem("Jahu 1\u00a0000 g", "1kg", AMBIGUOUS);
        problem("Jahu", "1 500g", INVALID);
    }

    @Test void unsupportedPackHintsDoNotBecomeSinglePackages() {
        problem("Piim 2 pakk 500ml", null, AMBIGUOUS);
        problem("Piim 500ml 2-pack", null, AMBIGUOUS);
        problem("Piim 2pk", null, AMBIGUOUS);
    }

    @Test void doesNotRoundAwayPrecisionOrInferUnits() {
        problem("Vesi", "0.01 ml", INVALID);
        problem("Vesi", "100", INVALID);
        quantity("Vesi", "0.1 ml", "0.0001", QuantityUnit.L, null, EXPLICIT);
        quantity("Muna", "12 PCS", "12", QuantityUnit.PCS, null, EXPLICIT);
    }

    private void quantity(String name, String raw, String total, QuantityUnit unit,
                          Integer packs, ProductAttributeNormalizer.QuantitySource source) {
        var result = normalizer.normalizeQuantity(name, raw);
        assertEquals(KNOWN, result.status());
        assertEquals(source, result.source());
        assertEquals(0, new BigDecimal(total).compareTo(result.value().total()));
        assertEquals(unit, result.value().unit());
        assertEquals(packs, result.value().packCount());
    }
    private void problem(String name, String raw, ProductAttributeNormalizer.QuantityStatus status) {
        var result = normalizer.normalizeQuantity(name, raw);
        assertEquals(status, result.status(), name + " / " + raw);
        assertEquals(NONE, result.source());
        assertNull(result.value());
    }
}
