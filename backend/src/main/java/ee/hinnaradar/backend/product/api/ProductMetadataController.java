package ee.hinnaradar.backend.product.api;

import ee.hinnaradar.backend.product.metadata.CategoryOption;
import ee.hinnaradar.backend.product.metadata.MetadataPage;
import ee.hinnaradar.backend.product.metadata.ProductMetadataService;
import ee.hinnaradar.backend.product.search.ProductSearchCriteria;
import ee.hinnaradar.backend.product.search.ProductSummary.BrandSummary;
import org.springframework.http.MediaType;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProductMetadataController {
    private final ProductMetadataService metadata;

    public ProductMetadataController(ProductMetadataService metadata) {
        this.metadata = metadata;
    }

    @GetMapping("/brands")
    public MetadataPage<BrandSummary> brands(@RequestParam MultiValueMap<String, String> parameters) {
        var request = paging(parameters);
        return metadata.brands(request.page(), request.size());
    }

    @GetMapping("/categories")
    public MetadataPage<CategoryOption> categories(@RequestParam MultiValueMap<String, String> parameters) {
        var request = paging(parameters);
        return metadata.categories(request.page(), request.size());
    }

    private static ProductSearchCriteria paging(MultiValueMap<String, String> parameters) {
        // Only pagination parameters apply to filter metadata. Reuse the
        // existing strict parser for numeric formats, duplicates and bounds.
        if (parameters.keySet().stream().anyMatch(k -> !k.equals("page") && !k.equals("size")))
            throw ProductApiException.invalid("Unknown metadata parameter");
        return ProductSearchParameters.parse(parameters);
    }
}
