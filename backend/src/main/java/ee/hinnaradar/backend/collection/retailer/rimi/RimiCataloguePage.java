package ee.hinnaradar.backend.collection.retailer.rimi;
import java.util.List;
import java.util.Objects;
public record RimiCataloguePage(
        List<RimiSourceProduct> products,
        String nextCursor) {
    public RimiCataloguePage {
        products = List.copyOf(
                Objects.requireNonNull(products, "products"));
        if (nextCursor != null
                && (nextCursor.isBlank()
                || nextCursor.length() > 512)) {
            throw new IllegalArgumentException(
                    "Invalid pagination cursor");
        }
    }
}