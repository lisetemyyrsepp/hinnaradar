package ee.hinnaradar.backend.collection.retailer.rimi;
import ee.hinnaradar.backend.collection.ingestion.*;
import ee.hinnaradar.backend.persistence.enums.*;
import java.math.BigDecimal;
public final class RimiHtmlProductMapper {
    public CollectedProduct map(RimiHtmlCatalogueParser.Product p) {
        var availability = AvailabilityStatus.valueOf(p.availability());
        var state = CollectedPriceState.incomplete();
        if (!p.priceConflict() && (p.sellingPrice() != null || availability == AvailabilityStatus.UNAVAILABLE)) {
            var basis = switch (p.priceBasis() == null ? "" : p.priceBasis()) {
                case "tk" -> PriceBasis.PACKAGE; case "kg" -> PriceBasis.KG; case "l" -> PriceBasis.L; default -> PriceBasis.UNKNOWN;
            };
            var unit = switch (p.unit() == null ? "" : p.unit()) {
                case "tk" -> QuantityUnit.PCS; case "kg" -> QuantityUnit.KG; case "l" -> QuantityUnit.L; default -> null;
            };
            var quantity = normalizeQuantity(p.quantityText());
            state = new CollectedPriceState(false, basis, quantity == null ? null : quantity.amount(), quantity == null ? null : quantity.unit(), null, p.sellingPrice(), p.regularPrice(), null,
                unit == null ? null : p.unitPrice(), p.unitPrice() == null ? null : unit, null, availability, p.promotionText(), null, null, true);
        }
        return new CollectedProduct(p.id(), p.name(), null, p.brand(), p.category(), p.quantityText(), null,
            p.productUrl().toString(), p.imageUrl() == null ? null : p.imageUrl().toString(), state);
    }
    private record Quantity(BigDecimal amount, QuantityUnit unit) {}
    private static Quantity normalizeQuantity(String raw) {
        if (raw == null) return null;
        var m = java.util.regex.Pattern.compile("(?i)^([0-9]+(?:[.,][0-9]+)?)\\s*(kg|g|ml|l)$").matcher(raw.strip());
        if (!m.matches()) return null;
        var amount = new BigDecimal(m.group(1).replace(',', '.'));
        String unit = m.group(2).toLowerCase(java.util.Locale.ROOT);
        if (unit.equals("g") || unit.equals("ml")) amount = amount.movePointLeft(3);
        amount = amount.stripTrailingZeros();
        if (amount.signum() <= 0 || amount.scale() > 4 || amount.compareTo(new BigDecimal("100000000")) >= 0) return null;
        return new Quantity(amount, unit.equals("g") || unit.equals("kg") ? QuantityUnit.KG : QuantityUnit.L);
    }
}
