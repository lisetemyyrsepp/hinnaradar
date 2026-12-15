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
            state = new CollectedPriceState(false, basis, null, null, null, p.sellingPrice(), p.regularPrice(), null,
                unit == null ? null : p.unitPrice(), p.unitPrice() == null ? null : unit, null, availability, p.promotionText(), null, null, true);
        }
        return new CollectedProduct(p.id(), p.name(), null, p.brand(), p.category(), p.quantityText(), null,
            p.productUrl().toString(), p.imageUrl() == null ? null : p.imageUrl().toString(), state);
    }
}
