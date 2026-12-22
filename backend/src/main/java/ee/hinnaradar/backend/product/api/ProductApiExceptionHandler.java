package ee.hinnaradar.backend.product.api;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Scoped to catalogue controllers; unexpected server errors are not mislabeled as client errors. */
@RestControllerAdvice(basePackageClasses = ProductSearchController.class)
public class ProductApiExceptionHandler {

    public record ErrorResponse(String code, String message) {}

    @ExceptionHandler(ProductApiException.class)
    public ResponseEntity<ErrorResponse> handle(ProductApiException error) {
        return ResponseEntity.status(error.status())
                .body(new ErrorResponse(error.code(), error.getMessage()));
    }
}
