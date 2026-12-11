package ee.hinnaradar.backend.collection.http;

import ee.hinnaradar.backend.collection.execution.CollectionContext;

import java.net.URI;
import java.util.Objects;

public record CollectionHttpRequest(
        String retailerCode,
        URI uri) {

    public CollectionHttpRequest {
        CollectionHttpProperties.validateRetailerCode(retailerCode);
        validateUri(uri);
    }

    public static CollectionHttpRequest get(
            CollectionContext context,
            URI uri) {

        Objects.requireNonNull(context, "context");

        return new CollectionHttpRequest(
                context.retailerCode(), uri);
    }

    static void validateUri(URI uri) {
        Objects.requireNonNull(uri, "uri");

        String scheme = uri.getScheme();

        if (!uri.isAbsolute()
                || uri.isOpaque()
                || scheme == null
                || !(scheme.equalsIgnoreCase("http")
                        || scheme.equalsIgnoreCase("https"))
                || uri.getHost() == null
                || uri.getUserInfo() != null
                || uri.getFragment() != null
                || uri.getPort() == 0
                || uri.getPort() > 65535) {

            throw new IllegalArgumentException(
                    "Invalid HTTP request URI");
        }
    }
}
