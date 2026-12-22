package ee.hinnaradar.backend.matching.barcode;

import org.junit.jupiter.api.Test;
import static ee.hinnaradar.backend.matching.barcode.GtinValidator.Status.*;
import static org.junit.jupiter.api.Assertions.*;

class GtinValidatorTests {
    @Test void validStandardLengthsAreLeftPaddedWithoutLosingZeros() {
        valid("96385074", "00000096385074");
        valid("036000291452", "00036000291452");
        valid("4006381333931", "04006381333931");
        String gtin14 = withCheckDigit("1400638133393");
        valid(gtin14, gtin14);
    }

    @Test void equivalentRepresentationsHaveSameCanonicalKey() {
        valid("036000291452", "00036000291452");
        valid("0036000291452", "00036000291452");
        valid("00036000291452", "00036000291452");
        valid("00000096385074", "00000096385074");
        valid("  4006381333931  ", "04006381333931");
    }

    @Test void checkDigitIsValidatedBeforeCanonicalization() {
        rejects("96385075", INVALID_CHECK_DIGIT);
        rejects("036000291453", INVALID_CHECK_DIGIT);
        rejects("4006381333932", INVALID_CHECK_DIGIT);
        rejects("00036000291453", INVALID_CHECK_DIGIT);
    }

    @Test void retailerIdentifiersAndWrongLengthsAreNotBarcodes() {
        rejects("925074", INVALID_FORMAT);
        rejects("4008876", INVALID_FORMAT);
        rejects("000000000001191624", INVALID_FORMAT);
        rejects("123456789", INVALID_FORMAT);
        rejects("12345678901", INVALID_FORMAT);
        rejects("123456789012345", INVALID_FORMAT);
    }

    @Test void onlyAsciiDigitsAreAcceptedWithoutInternalFormatting() {
        rejects("4006381-333931", INVALID_FORMAT);
        rejects("4006381 333931", INVALID_FORMAT);
        rejects("+4006381333931", INVALID_FORMAT);
        rejects("４００６３８１３３３９３１", INVALID_FORMAT);
        rejects("400638133393X", INVALID_FORMAT);
    }

    @Test void missingValuesDoNotFabricateIdentifier() {
        rejects(null, MISSING);
        rejects("", MISSING);
        rejects("   ", MISSING);
    }

    @Test void restrictedCirculationPrefixesAreBlockedEvenWithValidChecksum() {
        for (String body : new String[] {"020123456789", "040123456789",
                "230123456789", "20123456789", "41234567890",
                "0123456", "2123456"}) {
            String number = withCheckDigit(body);
            rejects(number, RESTRICTED_OR_UNSUPPORTED);
            rejects("0".repeat(14 - number.length()) + number, RESTRICTED_OR_UNSUPPORTED);
        }
    }

    @Test void variableMeasureAndNonProductIdentifiersAreNotExactKeys() {
        rejects(withCheckDigit("9400638133393"), RESTRICTED_OR_UNSUPPORTED);
        rejects(withCheckDigit("952123456789"), RESTRICTED_OR_UNSUPPORTED);
        rejects(withCheckDigit("980123456789"), RESTRICTED_OR_UNSUPPORTED);
        rejects(withCheckDigit("991234567890"), RESTRICTED_OR_UNSUPPORTED);
        rejects(withCheckDigit("9521234"), RESTRICTED_OR_UNSUPPORTED);
        rejects("00000000", RESTRICTED_OR_UNSUPPORTED);
    }

    private static void valid(String raw, String canonical) {
        var result = GtinValidator.validate(raw);
        assertEquals(STRUCTURALLY_VALID, result.status(), raw);
        assertEquals(canonical, result.canonicalGtin());
        assertTrue(result.eligible());
    }

    private static void rejects(String raw, GtinValidator.Status expected) {
        var result = GtinValidator.validate(raw);
        assertEquals(expected, result.status(), raw);
        assertNull(result.canonicalGtin());
        assertFalse(result.eligible());
    }

    /** Independent parity-based generation of synthetic test codes. */
    static String withCheckDigit(String body) {
        int sum = 0;
        for (int i = 0; i < body.length(); i++) {
            sum += (body.charAt(i) - '0') * ((body.length() - i) % 2 == 1 ? 3 : 1);
        }
        return body + ((10 - sum % 10) % 10);
    }
}
