package ee.hinnaradar.backend.persistence.entity;

import ee.hinnaradar.backend.persistence.enums.IdentifierType;
import ee.hinnaradar.backend.persistence.enums.QuantityUnit;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class ProductEntityTests {

    private Product createProduct() {
        return Product.create("Milk", "milk");
    }

    @Test
    void productFactoryInitializesRequiredFieldsAndDefaults() {
        Product product = createProduct();

        assertEquals("Milk", product.getName());
        assertEquals("milk", product.getNormalizedName());
        assertEquals(1, product.getPackCount());
        assertTrue(product.isActive());
        assertFalse(product.isVariableWeight());
        assertNull(product.getQuantity());
        assertNull(product.getQuantityUnit());
        assertNull(product.getBrand());
        assertNull(product.getCategory());
    }

    @Test
    void productRejectsInvalidNames() {
        assertThrows(IllegalArgumentException.class,
                () -> Product.create(null, "milk"));

        assertThrows(IllegalArgumentException.class,
                () -> Product.create("Milk", " "));

        assertThrows(IllegalArgumentException.class,
                () -> Product.create("X".repeat(301), "milk"));
    }

    @Test
    void productSupportsQuantityAndUnitAssignment() {
        Product product = createProduct();

        product.setQuantity(
                new BigDecimal("1.5000"), QuantityUnit.L);

        assertEquals(
                new BigDecimal("1.5000"), product.getQuantity());

        assertEquals(QuantityUnit.L, product.getQuantityUnit());
    }

    @Test
    void productRejectsIncompleteQuantityPairs() {
        Product product = createProduct();

        assertThrows(IllegalArgumentException.class,
                () -> product.setQuantity(BigDecimal.ONE, null));

        assertThrows(IllegalArgumentException.class,
                () -> product.setQuantity(null, QuantityUnit.KG));

        assertNull(product.getQuantity());
        assertNull(product.getQuantityUnit());
    }

    @Test
    void productRejectsNonPositiveQuantities() {
        Product product = createProduct();

        assertThrows(IllegalArgumentException.class,
                () -> product.setQuantity(
                        BigDecimal.ZERO, QuantityUnit.KG));

        assertThrows(IllegalArgumentException.class,
                () -> product.setQuantity(
                        new BigDecimal("-1"), QuantityUnit.KG));
    }

    @Test
    void productRejectsQuantitiesOutsideDatabasePrecision() {
        Product product = createProduct();

        assertThrows(IllegalArgumentException.class,
                () -> product.setQuantity(
                        new BigDecimal("0.00001"), QuantityUnit.KG));

        assertThrows(IllegalArgumentException.class,
                () -> product.setQuantity(
                        new BigDecimal("100000000"), QuantityUnit.KG));

        product.setQuantity(
                new BigDecimal("99999999.9999"), QuantityUnit.KG);

        assertEquals(new BigDecimal("99999999.9999"),
                product.getQuantity());
    }

    @Test
    void productCanClearQuantityAndUnitTogether() {
        Product product = createProduct();

        product.setQuantity(BigDecimal.ONE, QuantityUnit.L);
        product.clearQuantity();

        assertNull(product.getQuantity());
        assertNull(product.getQuantityUnit());
    }

    @Test
    void productRequiresPositivePackCount() {
        Product product = createProduct();

        assertThrows(IllegalArgumentException.class,
                () -> product.setPackCount(0));

        assertThrows(IllegalArgumentException.class,
                () -> product.setPackCount(-1));

        assertEquals(1, product.getPackCount());

        product.setPackCount(6);

        assertEquals(6, product.getPackCount());
    }

    @Test
    void identifierFactoryInitializesRequiredFields() {
        Product product = createProduct();

        ProductIdentifier identifier = ProductIdentifier.create(
                product, IdentifierType.GTIN, "4006381333931");

        assertSame(product, identifier.getProduct());
        assertEquals(IdentifierType.GTIN,
                identifier.getIdentifierType());

        assertEquals("04006381333931",
                identifier.getIdentifierValue());

        assertNull(identifier.getId());
    }

    @Test
    void identifierRejectsMissingRequiredFields() {
        Product product = createProduct();

        assertThrows(IllegalArgumentException.class,
                () -> ProductIdentifier.create(
                        null, IdentifierType.GTIN, "4006381333931"));

        assertThrows(IllegalArgumentException.class,
                () -> ProductIdentifier.create(
                        product, null, "4006381333931"));

        assertThrows(IllegalArgumentException.class,
                () -> ProductIdentifier.create(
                        product, IdentifierType.GTIN, null));
    }

    @Test
    void gtinNormalizesAllSupportedFormats() {
        assertEquals("00000096385074",
                GtinValidator.normalize("96385074"));

        assertEquals("00036000291452",
                GtinValidator.normalize("036000291452"));

        assertEquals("04006381333931",
                GtinValidator.normalize("4006381333931"));

        assertEquals("10012345000017",
                GtinValidator.normalize("10012345000017"));

        assertEquals("04006381333931",
                GtinValidator.normalize(" 4006381333931 "));

        assertEquals("04006381333931",
                GtinValidator.normalize("04006381333931"));
    }

    @Test
    void gtinRejectsInvalidFormatsAndChecksums() {
        String[] invalidValues = {
                "",
                "1234567",
                "4006381333932",
                "400638133393A",
                "4006 381333931",
                "123456789012345",
                "-4006381333931"
        };

        for (String value : invalidValues) {
            assertThrows(IllegalArgumentException.class,
                    () -> GtinValidator.normalize(value),
                    "Expected rejection of: " + value);
        }
    }
}
