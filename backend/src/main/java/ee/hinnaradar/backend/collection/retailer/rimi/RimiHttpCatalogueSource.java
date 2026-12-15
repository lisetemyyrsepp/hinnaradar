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
        if (pageNumber(first) != 1) throw new IllegalArgumentException("Expected first page");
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
            validate(current);
            if (!first.getPath().equals(current.getPath())
                    || pageNumber(current) != n + 2
                    || pageSize(current) != pageSize(first))
                throw new IllegalStateException("Invalid pagination progression");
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
        parameters(uri);
    }
    private static java.util.Map<String, Integer> parameters(URI uri) {
        var result = new java.util.HashMap<String, Integer>();
        if (uri.getRawQuery() != null) {
            for (String parameter : uri.getRawQuery().split("&")) {
                String[] pair = parameter.split("=");
                if (result.putIfAbsent(pair[0], Integer.parseInt(pair[1])) != null)
                    throw new IllegalArgumentException("Duplicate pagination parameter");
            }
        }
        return result;
    }
    private static int pageNumber(URI uri) {
        return parameters(uri).getOrDefault("currentPage", 1);
    }
    private static int pageSize(URI uri) {
        return parameters(uri).getOrDefault("pageSize", 40);
    }
}
