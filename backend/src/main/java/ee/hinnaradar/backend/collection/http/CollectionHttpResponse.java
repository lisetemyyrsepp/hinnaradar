package ee.hinnaradar.backend.collection.http;

import java.net.URI;
import java.net.http.HttpHeaders;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

public record CollectionHttpResponse(
        URI uri,
        int statusCode,
        HttpHeaders headers,
        byte[] body,
        int attempts) {

    public CollectionHttpResponse {
        CollectionHttpRequest.validateUri(uri);

        Objects.requireNonNull(headers, "headers");
        Objects.requireNonNull(body, "body");

        if (statusCode < 100 || statusCode > 599) {
            throw new IllegalArgumentException(
                    "Invalid HTTP status code");
        }

        if (attempts < 1) {
            throw new IllegalArgumentException(
                    "Attempts must be positive");
        }

        body = body.clone();
    }

    @Override
    public byte[] body() {
        return body.clone();
    }

    public int bodySize() {
        return body.length;
    }

    public String bodyAsString() {
        return bodyAsString(StandardCharsets.UTF_8);
    }

    public String bodyAsString(Charset charset) {
        return new String(
                body,
                Objects.requireNonNull(charset, "charset"));
    }
}
