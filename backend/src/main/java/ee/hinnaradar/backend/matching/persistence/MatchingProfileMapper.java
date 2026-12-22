package ee.hinnaradar.backend.matching.persistence;

import ee.hinnaradar.backend.matching.barcode.ExactGtinMatcher.BarcodeEvidence;
import ee.hinnaradar.backend.matching.decision.ProductMatchingDecisionEngine.Candidate;
import ee.hinnaradar.backend.matching.decision.ProductMatchingDecisionEngine.Query;
import ee.hinnaradar.backend.matching.normalization.ProductAttributeNormalizer;
import ee.hinnaradar.backend.matching.normalization.ProductAttributeNormalizer.Attributes;
import ee.hinnaradar.backend.matching.normalization.ProductAttributeNormalizer.Quantity;
import ee.hinnaradar.backend.matching.normalization.ProductAttributeNormalizer.QuantityEvidence;
import ee.hinnaradar.backend.matching.normalization.ProductAttributeNormalizer.QuantitySource;
import ee.hinnaradar.backend.matching.normalization.ProductAttributeNormalizer.QuantityStatus;
import ee.hinnaradar.backend.persistence.entity.Product;
import ee.hinnaradar.backend.persistence.entity.RetailerProduct;
import java.util.List;
import java.util.Locale;

/** Converts stored fields to matching evidence without changing either entity. */
final class MatchingProfileMapper {
    private final ProductAttributeNormalizer normalizer = new ProductAttributeNormalizer();

    Query listing(RetailerProduct listing, BarcodeEvidence evidence) {
        return new Query(normalizer.normalize(listing.getOriginalName(),
                listing.getOriginalBrand(), listing.getOriginalQuantity()), evidence, false);
    }

    Candidate product(Product product, List<BarcodeEvidence> evidence) {
        String brand = product.getBrand() == null ? null : product.getBrand().getName();
        String explicit = product.getQuantity() == null ? null
                : product.getQuantity().stripTrailingZeros().toPlainString()
                    + " " + product.getQuantityUnit().name().toLowerCase(Locale.ROOT);
        // Database quantity is total package quantity, never per-pack quantity.
        Attributes attrs = normalizer.normalize(product.getName(), brand, explicit);
        QuantityEvidence quantity = attrs.quantity();
        if (quantity.status() == QuantityStatus.KNOWN) {
            Quantity value = quantity.value();
            int storedCount = product.getPackCount();
            // The schema defaults pack_count to one. Do not represent that
            // default as independent proof that the source declared one pack.
            if (value.packCount() != null && value.packCount() != storedCount) {
                quantity = new QuantityEvidence(QuantityStatus.CONFLICT, QuantitySource.NONE, null);
            } else if (storedCount > 1 && value.packCount() == null && explicit == null) {
                // A name-only amount without a multiplier may be per-pack.
                quantity = new QuantityEvidence(QuantityStatus.AMBIGUOUS, QuantitySource.NONE, null);
            } else if (storedCount > 1) {
                try {
                    quantity = new QuantityEvidence(QuantityStatus.KNOWN, quantity.source(),
                            new Quantity(value.total(), value.unit(), storedCount));
                } catch (IllegalArgumentException ex) {
                    quantity = new QuantityEvidence(QuantityStatus.INVALID, QuantitySource.NONE, null);
                }
            }
        }
        return new Candidate(product.getId(),
                new Attributes(attrs.normalizedName(), attrs.normalizedBrand(), quantity),
                evidence, product.isVariableWeight());
    }
}
