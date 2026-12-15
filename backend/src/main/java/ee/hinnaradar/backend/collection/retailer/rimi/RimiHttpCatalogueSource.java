package ee.hinnaradar.backend.collection.retailer.rimi;

import ee.hinnaradar.backend.collection.http.CollectionHttpClient;
import ee.hinnaradar.backend.collection.http.CollectionHttpRequest;
import java.net.URI;
import java.util.HashSet;
import java.util.Objects;
import java.util.function.Consumer;

/** Bounded catalogue retrieval; deliberately not a Spring bean or ingestion adapter. */
public final class RimiHttpCatalogueSource {
    private final CollectionHttpClient http;
    private final RimiHtmlCatalogueParser parser;
    private final int maxPages, maxProducts;
    public RimiHttpCatalogueSource(CollectionHttpClient http, RimiHtmlCatalogueParser parser,
                                  int maxPages, int maxProducts) {
        this.http = Objects.requireNonNull(http);
        this.parser = Objects.requireNonNull(parser);
        if (maxPages < 1 || maxProducts < 1) throw new IllegalArgumentException("Invalid limits");
        this.maxPages = maxPages;
        this.maxProducts = maxProducts;
    }
    public void collect(URI first, Consumer<RimiHtmlCatalogueParser.Product> sink) throws Exception {
        Objects.requireNonNull(sink);
        validate(first);
        var pages = new HashSet<URI>();
        var ids = new HashSet<String>();
        URI current = first;
        for (int n = 0; n < maxPages; n++) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            validate(current);
            if (!first.getPath().equals(current.getPath()) || !pages.add(current))
                throw new IllegalStateException("Invalid or repeated page");
            var response = http.get(new CollectionHttpRequest("rimi", current));
            if (!current.equals(response.uri())) throw new IllegalStateException("Unexpected response URL");
            var page = parser.parse(response.bodyAsString(), current);
            for (var product : page.products()) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                if (!ids.add(product.id())) throw new IllegalStateException("Repeated product across pages");
                if (ids.size() > maxProducts) throw new IllegalStateException("Product limit exceeded");
                sink.accept(product);
            }
            current = page.nextPage();
            if (current == null) return;
        }
        throw new IllegalStateException("Page limit exceeded");
    }
    private static void validate(URI uri) {
        if (uri == null || !"https".equals(uri.getScheme()) || !"www.rimi.ee".equalsIgnoreCase(uri.getHost())
                || uri.getUserInfo() != null || uri.getFragment() != null
                || (uri.getPort() != -1 && uri.getPort() != 443)
                || !uri.getPath().matches("/epood/ee/tooted/[a-zA-Z0-9/-]+/c/SH(?:-[0-9]+)+")
                || !uri.normalize().equals(uri)
                || (uri.getRawQuery() != null && !uri.getRawQuery().matches("(?:currentPage=[1-9][0-9]{0,5}|pageSize=(?:20|40|60|80))(?:&(?:currentPage=[1-9][0-9]{0,5}|pageSize=(?:20|40|60|80)))?")))
            throw new IllegalArgumentException("Unapproved catalogue URL");
    }
}