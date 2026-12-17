package ee.hinnaradar.backend.collection.retailer.barbora;

import ee.hinnaradar.backend.collection.ingestion.CollectedPriceState;
import ee.hinnaradar.backend.collection.ingestion.CollectedProduct;
import ee.hinnaradar.backend.persistence.enums.AvailabilityStatus;
import ee.hinnaradar.backend.persistence.enums.PriceBasis;
import ee.hinnaradar.backend.persistence.enums.QuantityUnit;
import java.math.BigDecimal;
import java.util.Locale;
import java.util.regex.Pattern;

/** Only verified ordinary offers are eligible for partial price observations. */
public final class BarboraHtmlProductMapper {
    private static final Pattern QUANTITY = Pattern.compile("(?i)^([0-9]{1,8}(?:[.,][0-9]{1,4})?)\\s*(kg|ml|g|l)$");
    private record Quantity(BigDecimal amount, QuantityUnit unit) {}

    public CollectedProduct map(BarboraHtmlCatalogueParser.Product product) {
        Quantity quantity = normalizeQuantity(product.quantityText());
        var state = CollectedPriceState.incomplete();
        if (product.offerKind() == BarboraHtmlCatalogueParser.OfferKind.STANDARD
                && !product.priceConflict() && product.displayedPrice() != null
                && product.availability() == AvailabilityStatus.IN_STOCK) {
            // Package basis is inferred only for items with a single known package quantity.
            var basis = quantity == null ? PriceBasis.UNKNOWN : PriceBasis.PACKAGE;
            // Do not infer regular, loyalty, deposit or promotion fields from an ordinary offer.
            state = new CollectedPriceState(false, basis,
                    quantity == null ? null : quantity.amount(),
                    quantity == null ? null : quantity.unit(), null,
                    product.displayedPrice(), null, null, product.displayedUnitPrice(),
                    product.unitPriceUnit(), null, product.availability(), null, null, null, true);
        }
        return new CollectedProduct(product.id(), product.name(), null, null, "Piimad",
                product.quantityText(), null, product.productUrl().toString(),
                product.imageUrl() == null ? null : product.imageUrl().toString(), state);
    }

    private static Quantity normalizeQuantity(String raw) {
        if (raw == null) return null;
        var matcher = QUANTITY.matcher(raw.strip());
        if (!matcher.matches()) return null;
        var amount = new BigDecimal(matcher.group(1).replace(',', '.'));
        String unit = matcher.group(2).toLowerCase(Locale.ROOT);
        if (unit.equals("g") || unit.equals("ml")) amount = amount.movePointLeft(3);
        amount = amount.stripTrailingZeros();
        if (amount.signum() <= 0 || amount.scale() > 4
                || amount.compareTo(new BigDecimal("100000000")) >= 0) return null;
        return new Quantity(amount, unit.equals("g") || unit.equals("kg") ? QuantityUnit.KG : QuantityUnit.L);
    }
}
