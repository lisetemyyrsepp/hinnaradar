package ee.hinnaradar.backend.product.api;

import ee.hinnaradar.backend.product.search.ProductDetails;
import ee.hinnaradar.backend.product.search.ProductSearchPage;
import ee.hinnaradar.backend.product.search.ProductSearchService;
import org.springframework.http.MediaType;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/products", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProductSearchController {
    private final ProductSearchService products;

    public ProductSearchController(ProductSearchService products) {
        this.products = products;
    }

    @GetMapping
    public ProductSearchPage search(@RequestParam MultiValueMap<String, String> parameters) {
        return products.search(ProductSearchParameters.parse(parameters));
    }

    @GetMapping("/{id}")
    public ProductDetails details(@PathVariable("id") String id) {
        return products.details(ProductSearchParameters.productId(id))
                .orElseThrow(ProductApiException::notFound);
    }
}
