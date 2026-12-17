package ee.hinnaradar.backend.collection.retailer.barbora;

import ee.hinnaradar.backend.persistence.enums.AvailabilityStatus;
import ee.hinnaradar.backend.persistence.enums.QuantityUnit;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;

/** Offline extraction from the observed Piimad catalogue DOM, not a live source contract. */
public final class BarboraHtmlCatalogueParser {
    private static final URI ORIGIN = URI.create("https://barbora.ee/");
    private static final int MAX_BYTES = 10 * 1024 * 1024;
    private static final String GRID = "[data-cnstrc-browse=true][data-cnstrc-filter-name=group_id][data-cnstrc-filter-value=6QPD]";
    private static final String AMOUNT = "([0-9]{1,8}(?:[.,][0-9]{1,4})?)";
    private static final Pattern DECIMAL = Pattern.compile("^" + AMOUNT + "$");
    private static final Pattern QUANTITY = Pattern.compile(
            "(?i)(?<![0-9])(?<![0-9][.,])(" + AMOUNT + "\\s*(kg|ml|g|l))(?![\\p{L}\\p{N}])");
    private static final Pattern MULTIPACK = Pattern.compile(
            "(?i)(?:[0-9]\\s*[x\u00d7]\\s*[0-9]|(?:kg|ml|g|l)\\s*[x\u00d7]\\s*[0-9]|[0-9]\\s*(?:tk|pcs)\\b)");

    public enum OfferKind { STANDARD, DISCOUNT, LOYALTY, UNKNOWN }
    public record Product(String id, String name, URI productUrl, URI imageUrl,
            String quantityText, BigDecimal displayedPrice, BigDecimal displayedRegularPrice,
            BigDecimal displayedUnitPrice, QuantityUnit unitPriceUnit,
            AvailabilityStatus availability, OfferKind offerKind, boolean priceConflict) {}
    public record Page(List<Product> products, int advertisedTotal) {
        public Page { products = List.copyOf(products); }
        public boolean completeCatalogue() { return products.size() == advertisedTotal; }
    }
    private record Label(BigDecimal selling, BigDecimal unitPrice, QuantityUnit unit) {}

    /** Handles UTF-8 and BOM-marked UTF-16 browser exports without executing any scripts. */
    public Page parse(Path file) throws IOException {
        byte[] bytes;
        try (var input = Files.newInputStream(file)) {
            bytes = input.readNBytes(MAX_BYTES + 1);
        }
        if (bytes.length > MAX_BYTES) throw invalid("Catalogue exceeds size limit");
        var charset = StandardCharsets.UTF_8;
        int offset = 0;
        if (bytes.length >= 2 && bytes[0] == (byte) 0xff && bytes[1] == (byte) 0xfe) {
            charset = StandardCharsets.UTF_16LE;
            offset = 2;
        } else if (bytes.length >= 2 && bytes[0] == (byte) 0xfe && bytes[1] == (byte) 0xff) {
            charset = StandardCharsets.UTF_16BE;
            offset = 2;
        } else if (bytes.length >= 3 && bytes[0] == (byte) 0xef
                && bytes[1] == (byte) 0xbb && bytes[2] == (byte) 0xbf) {
            offset = 3;
        }
        return parse(charset.newDecoder().decode(ByteBuffer.wrap(bytes, offset, bytes.length - offset)).toString());
    }

    public Page parse(String html) {
        if (html == null || html.isBlank() || html.length() > MAX_BYTES || html.indexOf('\0') >= 0)
            throw invalid("Invalid catalogue input");
        var doc = Jsoup.parse(html, ORIGIN.toString());
        var grid = one(doc, GRID);
        String rawTotal = grid.attr("data-cnstrc-num-results");
        if (!rawTotal.matches("[0-9]{1,7}")) throw invalid("Missing or invalid result count");
        int total = Integer.parseInt(rawTotal);
        var products = new ArrayList<Product>();
        var ids = new HashSet<String>();
        for (var card : grid.select("[data-product-id]")) {
            var product = parseCard(card);
            if (!ids.add(product.id())) throw invalid("Duplicate retailer product identity");
            products.add(product);
        }
        if (products.isEmpty() || products.size() > total)
            throw invalid("Unexpected catalogue product count");
        return new Page(products, total);
    }

    private Product parseCard(Element card) {
        String id = card.attr("data-product-id");
        var analytics = one(card, "[data-cnstrc-item-id]");
        var link = one(card, "h3 a[href]");
        String name = normalize(one(link, "span[id^=category-product-title-]").text());
        if (!id.matches("[0-9]{18}") || !id.equals(analytics.attr("data-cnstrc-item-id"))
                || name.isBlank() || !name.equals(normalize(analytics.attr("data-cnstrc-item-name"))))
            throw invalid("Invalid or conflicting product identity");
        URI productUrl = productUrl(link.attr("href"));
        URI imageUrl = null;
        var images = card.select("img[src^=https://cdn.barbora.ee/products/]");
        if (images.size() == 1) imageUrl = safeImage(images.first().attr("src"));

        var offer = one(card, "[itemprop=offers]");
        if (!"EUR".equals(one(offer, "meta[itemprop=priceCurrency]").attr("content")))
            throw invalid("Unsupported offer currency");
        BigDecimal price = metaAmount(offer, "price");
        BigDecimal analyticsPrice = amount(analytics.attr("data-cnstrc-item-price"));
        AvailabilityStatus availability = availability(one(offer, "meta[itemprop=availability]").attr("content"));

        var standard = offer.select("[aria-label^=hind:]");
        var discount = offer.select("[aria-label^=Soodushind]");
        var loyalty = offer.select("[aria-label^=\"Hind Ait\"]");
        var regular = offer.select("[aria-label^=Tavahind]");
        var markers = offer.select("[data-promo]");
        OfferKind kind = OfferKind.UNKNOWN;
        Label label = null;
        Label old = null;
        if (standard.size() == 1 && discount.isEmpty() && loyalty.isEmpty() && regular.isEmpty()
                && markers.size() == 1 && "false".equals(markers.first().attr("data-promo"))) {
            kind = OfferKind.STANDARD;
            label = label(standard.first().attr("aria-label"), "hind:", "hind:");
        } else if (discount.size() == 1 && standard.isEmpty() && loyalty.isEmpty() && regular.size() == 1) {
            kind = OfferKind.DISCOUNT;
            label = label(discount.first().attr("aria-label"), "Soodushind hind:", "Soodushind", "hind:");
            old = label(regular.first().attr("aria-label"), "Tavahind hind:", "Tavahind", "hind:");
        } else if (loyalty.size() == 1 && standard.isEmpty() && discount.isEmpty() && regular.size() == 1) {
            kind = OfferKind.LOYALTY;
            label = label(loyalty.first().attr("aria-label"), "Hind Ait\u00e4h kaardiga:", "Hind Ait\u00e4h kaardiga:");
            old = label(regular.first().attr("aria-label"), "Tavahind hind:", "Tavahind", "hind:");
        }
        boolean conflict = price == null || analyticsPrice == null || price.compareTo(analyticsPrice) != 0
                || label == null || price.compareTo(label.selling()) != 0
                || (kind == OfferKind.STANDARD && !visibleMatches(markers.first(), price))
                || ((kind == OfferKind.DISCOUNT || kind == OfferKind.LOYALTY) &&
                    (old == null || old.selling().compareTo(price) < 0));
        return new Product(id, name, productUrl, imageUrl, quantityText(name), price,
                old == null ? null : old.selling(), label == null ? null : label.unitPrice(),
                label == null ? null : label.unit(), availability, kind, conflict);
    }

    private static Label label(String raw, String sellingPrefix, String unitPrefix) {
        return label(raw, sellingPrefix, "", unitPrefix);
    }
    private static Label label(String raw, String sellingPrefix, String beforeUnit, String unitPrefix) {
        String prefix = beforeUnit.isEmpty() ? "" : Pattern.quote(beforeUnit) + " ";
        var pattern = Pattern.compile("^" + Pattern.quote(sellingPrefix) + " " + AMOUNT
                + "\\s*\u20ac, " + prefix + "(liitri|kilogrammi|t\u00fcki) kohta " + Pattern.quote(unitPrefix)
                + " " + AMOUNT + "\\s*\u20ac/(l|kg|tk)$");
        var matcher = pattern.matcher(normalize(raw));
        if (!matcher.matches()) return null;
        String unit = matcher.group(4);
        String word = matcher.group(2);
        if (!((unit.equals("l") && word.equals("liitri")) || (unit.equals("kg") && word.equals("kilogrammi"))
                || (unit.equals("tk") && word.equals("t\u00fcki")))) return null;
        return new Label(amount(matcher.group(1)), amount(matcher.group(3)),
                switch (unit) { case "l" -> QuantityUnit.L; case "kg" -> QuantityUnit.KG; default -> QuantityUnit.PCS; });
    }
    private static boolean visibleMatches(Element price, BigDecimal expected) {
        String raw = normalize(price.text()).replace(" ", "");
        if (!raw.endsWith("\u20ac")) return false;
        BigDecimal found = amount(raw.substring(0, raw.length() - 1));
        return found != null && found.compareTo(expected) == 0;
    }
    private static BigDecimal metaAmount(Element offer, String field) {
        var elements = offer.select("meta[itemprop=" + field + "]");
        return elements.size() == 1 ? amount(elements.first().attr("content")) : null;
    }
    private static BigDecimal amount(String input) {
        if (!DECIMAL.matcher(input).matches()) return null;
        return new BigDecimal(input.replace(',', '.')).stripTrailingZeros();
    }
    private static String quantityText(String name) {
        if (MULTIPACK.matcher(name).find()) return null;
        var m = QUANTITY.matcher(name);
        if (!m.find()) return null;
        String raw = m.group(1);
        return m.find() ? null : raw;
    }
    private static AvailabilityStatus availability(String raw) {
        return switch (raw) {
            case "https://schema.org/InStock", "http://schema.org/InStock" -> AvailabilityStatus.IN_STOCK;
            case "https://schema.org/OutOfStock", "http://schema.org/OutOfStock",
                 "https://schema.org/SoldOut", "http://schema.org/SoldOut" -> AvailabilityStatus.OUT_OF_STOCK;
            default -> AvailabilityStatus.UNKNOWN;
        };
    }
    private static URI productUrl(String raw) {
        // The observed source uses a relative /p/slug with no query or fragment.
        if (!raw.matches("/p/[a-zA-Z0-9][a-zA-Z0-9-]{0,299}"))
            throw invalid("Untrusted product URL");
        return ORIGIN.resolve(raw);
    }
    private static URI safeImage(String raw) {
        try {
            URI uri = URI.create(raw);
            if ("https".equals(uri.getScheme()) && "cdn.barbora.ee".equalsIgnoreCase(uri.getHost())
                    && uri.getPort() == -1 && uri.getUserInfo() == null && uri.getRawQuery() == null
                    && uri.getFragment() == null && uri.getPath().matches("/products/[a-zA-Z0-9_.-]+")) return uri;
        } catch (IllegalArgumentException ignored) { }
        return null;
    }
    private static Element one(Element root, String selector) {
        var elements = root.select(selector);
        if (elements.size() != 1) throw invalid("Expected exactly one " + selector);
        return elements.first();
    }
    private static String normalize(String value) { return value.replaceAll("[\\p{Z}\\s]+", " ").strip(); }
    private static IllegalArgumentException invalid(String message) { return new IllegalArgumentException(message); }
}
