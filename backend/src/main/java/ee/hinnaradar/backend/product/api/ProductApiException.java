package ee.hinnaradar.backend.product.api;

import org.springframework.http.HttpStatus;

/** Only deliberate, client-safe API errors are translated to public responses. */
final class ProductApiException extends RuntimeException {
    private final HttpStatus status;
    private final String code;

    private ProductApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    static ProductApiException invalid(String message) {
        return new ProductApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", message);
    }

    static ProductApiException notFound() {
        return new ProductApiException(HttpStatus.NOT_FOUND, "PRODUCT_NOT_FOUND", "Product not found");
    }

    static ProductApiException comparisonTooLarge() {
        return new ProductApiException(HttpStatus.CONFLICT, "COMPARISON_TOO_LARGE",
                "Product has too many matched listings for a complete price comparison");
    }

    HttpStatus status() { return status; }
    String code() { return code; }
}
