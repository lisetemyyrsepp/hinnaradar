package ee.hinnaradar.backend.collection.retailer.rimi;

import java.math.BigDecimal;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import tools.jackson.databind.json.JsonMapper;

/** Offline extraction only. Parsed values are not complete ingestion states. */
public final class RimiHtmlCatalogueParser {
    private static final Pattern MONEY = Pattern.compile("^([0-9]+(?:[.,][0-9]{1,4})?)\\s*\u20ac\\s*(?:per\\s+|/)?\\s*(tk|kg|l)?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern QUANTITY = Pattern.compile("(?i)(?<![\\d.,x\u00d7])([0-9]+(?:[.,][0-9]+)?)\\s*(kg|ml|g|l)\\s*$");
    private final JsonMapper json = JsonMapper.builder()
            .enable(tools.jackson.core.StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(tools.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(tools.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
    public record Product(String id, String name, String category, String brand,
            URI productUrl, URI imageUrl, BigDecimal sellingPrice, String priceBasis,
            BigDecimal regularPrice, BigDecimal unitPrice, String unit,
            String quantityText, String availability, String promotionText,
            boolean priceConflict) {}
    public record Page(List<Product> products, URI nextPage) {
        public Page { products = List.copyOf(products); }
    }
    private record Money(BigDecimal amount, String unit) {}
    public Page parse(String html, URI pageUri) {
        if (html == null || html.isBlank() || !trusted(pageUri)) throw new IllegalArgumentException("Invalid catalogue input");
        var doc = Jsoup.parse(html, pageUri.toString());
        var grid = doc.select("ul.product-grid");
        if (grid.size() != 1) throw new IllegalArgumentException("Expected one product grid");
        var products = new ArrayList<Product>();
        var ids = new HashSet<String>();
        for (Element card : grid.first().select(".card[data-product-code]")) {
            String id = card.attr("data-product-code");
            String name = required(card, ".card__name").text();
            if (!id.matches("[0-9]{1,30}") || name.isBlank() || !ids.add(id)) throw new IllegalArgumentException("Invalid or duplicate product identity");
            var data = json.readTree(card.attr("data-gtm-eec-product"));
            if (!data.path("id").isTextual() || !id.equals(data.path("id").asText()) || !"EUR".equals(data.path("currency").asText())) throw new IllegalArgumentException("Invalid product metadata");
            URI url = URI.create(required(card, ".card__url").absUrl("href"));
            if (!trusted(url) || !url.getPath().endsWith("/p/" + id)) throw new IllegalArgumentException("Invalid product URL");
            Element image = card.selectFirst(".card__image-wrapper img");
            URI imageUrl = image == null || image.absUrl("src").isBlank() ? null : URI.create(image.absUrl("src"));
            if (imageUrl != null && !"https".equals(imageUrl.getScheme())) imageUrl = null;
            boolean unavailable = card.text().contains("Ei ole saadaval");
            Money selling = unavailable ? null : money(text(card, ".card__price .sr-only"));
            Money unit = unavailable ? null : money(priceText(card, ".card__price-per"));
            Money regular = unavailable ? null : money(priceText(card, ".card__old-price"));
            String promotion = text(card, ".price-label__text");
            boolean conflict = selling != null && (!data.path("price").isNumber() || selling.amount.compareTo(data.path("price").decimalValue()) != 0);
            var quantity = QUANTITY.matcher(name);
            String quantityText = quantity.find() && !name.matches("(?i).*\\d\\s*[x\u00d7]\\s*\\d.*") ? quantity.group() : null;
            products.add(new Product(id, name, optional(data.path("category")), optional(data.path("brand")), url, imageUrl,
                    selling == null ? null : selling.amount, selling == null ? null : selling.unit,
                    regular == null ? null : regular.amount, unit == null ? null : unit.amount, unit == null ? null : unit.unit,
                    quantityText, unavailable ? "UNAVAILABLE" : card.selectFirst(".card__cart-btn") != null ? "IN_STOCK" : "UNKNOWN", promotion, conflict));
        }
        if (products.isEmpty()) throw new IllegalArgumentException("No product cards");
        var links = doc.select("nav.pagination a[rel=next]");
        if (links.size() > 1) throw new IllegalArgumentException("Multiple next links");
        URI next = links.isEmpty() ? null : URI.create(links.first().absUrl("href"));
        if (next != null && (!trusted(next) || !pageUri.getPath().equals(next.getPath()) || next.equals(pageUri))) throw new IllegalArgumentException("Invalid next link");
        return new Page(products, next);
    }
    private static boolean trusted(URI uri) {
        return uri != null && "https".equals(uri.getScheme()) && "www.rimi.ee".equalsIgnoreCase(uri.getHost()) && uri.getUserInfo() == null && uri.getFragment() == null && (uri.getPort() == -1 || uri.getPort() == 443) && uri.getPath().startsWith("/epood/ee/tooted/");
    }
    private static Element required(Element root, String selector) {
        Element result = root.selectFirst(selector);
        if (result == null) throw new IllegalArgumentException("Missing " + selector);
        return result;
    }
    private static String text(Element root, String selector) {
        Element e = root.selectFirst(selector); return e == null ? null : e.text();
    }
    private static String optional(tools.jackson.databind.JsonNode node) { return node.isTextual() ? node.asText() : null; }
    private static String priceText(Element card, String selector) {
        Element e = card.selectFirst(selector);
        if (e == null) return null;
        Element visible = e.selectFirst("[aria-hidden=true]");
        return visible == null ? e.text() : visible.text();
    }
    private static Money money(String text) {
        if (text == null) return null;
        var m = MONEY.matcher(text.replaceAll("[\\p{Z}\\s]+", " ").strip());
        if (!m.matches()) return null;
        return new Money(new BigDecimal(m.group(1).replace(',', '.')), m.group(2));
    }
}