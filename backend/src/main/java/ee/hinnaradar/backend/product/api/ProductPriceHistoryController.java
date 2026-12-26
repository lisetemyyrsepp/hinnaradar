package ee.hinnaradar.backend.product.api;

import ee.hinnaradar.backend.product.history.PriceHistoryValidationException;
import ee.hinnaradar.backend.product.history.ProductPriceHistory;
import ee.hinnaradar.backend.product.history.ProductPriceHistoryService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/products", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProductPriceHistoryController {
    private final ProductPriceHistoryService history;

    public ProductPriceHistoryController(ProductPriceHistoryService history) {
        this.history = history;
    }

    /** Verification metadata and default time bounds can change, so do not cache. */
    @GetMapping("/{id}/history")
    public ResponseEntity<ProductPriceHistory> history(
            @PathVariable("id") String id,
            @RequestParam MultiValueMap<String, String> parameters) {
        long productId = ProductSearchParameters.productId(id);
        var request = ProductPriceHistoryParameters.parse(parameters);
        try {
            var result = history.history(productId, request.retailerId(), request.from(), request.to(),
                            request.page(), request.size())
                    .orElseThrow(ProductApiException::notFound);
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
        } catch (PriceHistoryValidationException ex) {
            throw ProductApiException.invalid(ex.getMessage());
        }
    }
}
