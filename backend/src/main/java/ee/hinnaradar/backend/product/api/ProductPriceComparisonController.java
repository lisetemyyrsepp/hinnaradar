package ee.hinnaradar.backend.product.api;

import ee.hinnaradar.backend.product.price.PriceComparisonLimitException;
import ee.hinnaradar.backend.product.price.ProductPriceComparison;
import ee.hinnaradar.backend.product.price.ProductPriceComparisonService;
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
public class ProductPriceComparisonController {
    private final ProductPriceComparisonService comparison;

    public ProductPriceComparisonController(ProductPriceComparisonService comparison) {
        this.comparison = comparison;
    }

    /**
     * Return a complete bounded comparison. Freshness is server policy,
     * not caller-controlled. Do not cache time-sensitive comparisons.
     */
    @GetMapping("/{id}/prices")
    public ResponseEntity<ProductPriceComparison> prices(
            @PathVariable("id") String id,
            @RequestParam MultiValueMap<String, String> parameters) {
        long productId = ProductSearchParameters.productId(id);
        if (!parameters.isEmpty()) {
            throw ProductApiException.invalid("Price comparison does not accept query parameters");
        }
        try {
            var result = comparison.compare(productId).orElseThrow(ProductApiException::notFound);
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
        } catch (PriceComparisonLimitException ex) {
            throw ProductApiException.comparisonTooLarge();
        }
    }
}
