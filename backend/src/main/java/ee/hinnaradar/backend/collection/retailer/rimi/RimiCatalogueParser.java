package ee.hinnaradar.backend.collection.retailer.rimi;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import java.util.ArrayList;
/**
 * Parser for the synthetic JSON contract only.
 */
public final class RimiCatalogueParser {
    private final JsonMapper mapper = JsonMapper.builder()
            .enable(tools.jackson.core.StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(tools.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(tools.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .build();
    public RimiCataloguePage parse(String json) {
        if (json == null || json.isBlank()) {
            throw new IllegalArgumentException(
                    "Empty catalogue response");
        }
        try {
            JsonNode root = mapper.readTree(json);
            if (root == null || !root.isObject()) {
                throw new IllegalArgumentException(
                        "Expected catalogue object");
            }
            JsonNode products = root.get("products");
            if (products == null || !products.isArray()) {
                throw new IllegalArgumentException(
                        "Missing catalogue products array");
            }
            if (!root.has("nextCursor")) {
                throw new IllegalArgumentException(
                        "Missing pagination information");
            }
            JsonNode cursor = root.get("nextCursor");
            if (!cursor.isNull() && !cursor.isTextual()) {
                throw new IllegalArgumentException(
                        "Invalid pagination cursor");
            }
            var result = new ArrayList<RimiSourceProduct>();
            for (JsonNode product : products) {
                if (!product.isObject()) {
                    throw new IllegalArgumentException(
                            "Invalid product object");
                }
                for (String field : new String[]{"id", "name", "description", "brand",
                        "category", "originalQuantity", "barcode", "productUrl", "imageUrl"}) {
                    requireType(product, field, "text");
                }
                JsonNode price = product.get("price");
                if (price != null && !price.isNull()) {
                    validatePriceStructure(price);
                }
                result.add(mapper.treeToValue(
                        product, RimiSourceProduct.class));
            }
            return new RimiCataloguePage(
                    result,
                    cursor.isNull() ? null : cursor.asText());
        } catch (Exception e) {
            throw new IllegalArgumentException(
                    "Invalid synthetic catalogue response", e);
        }
    }
    private void validatePriceStructure(JsonNode price) {
        if (!price.isObject()) {
            throw new IllegalArgumentException(
                    "Invalid price object");
        }
        JsonNode complete = price.get("complete");
        if (complete == null || !complete.isBoolean()) {
            throw new IllegalArgumentException(
                    "Missing explicit price completeness");
        }
        for (String field : new String[]{"currency", "basis", "quantityUnit", "unitPriceUnit",
                "availability", "promotionDescription", "promotionStartAt", "promotionEndAt"}) {
            requireType(price, field, "text");
        }
        for (String field : new String[]{"quantity", "sellingPrice", "regularPrice",
                "loyaltyPrice", "unitPrice", "depositAmount"}) {
            requireType(price, field, "number");
        }
        requireType(price, "packCount", "integer");
        if (complete.asBoolean()) {
            String[] fields = {
                    "currency", "basis", "quantity",
                    "quantityUnit", "packCount",
                    "sellingPrice", "regularPrice",
                    "loyaltyPrice", "unitPrice",
                    "unitPriceUnit", "depositAmount",
                    "availability", "promotionDescription",
                    "promotionStartAt", "promotionEndAt"
            };
            for (String field : fields) {
                if (!price.has(field)) {
                    throw new IllegalArgumentException(
                            "Incomplete price contract: " + field);
                }
            }
        }
    }

    private void requireType(JsonNode object, String field, String type) {
        JsonNode value = object.get(field);
        if (value == null || value.isNull()) return;
        boolean valid = switch (type) {
            case "text" -> value.isTextual();
            case "number" -> value.isNumber();
            case "integer" -> value.isIntegralNumber() && value.canConvertToInt();
            default -> false;
        };
        if (!valid) throw new IllegalArgumentException("Invalid field type: " + field);
    }
}