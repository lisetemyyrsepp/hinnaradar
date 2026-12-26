package ee.hinnaradar.backend.product.history;

import ee.hinnaradar.backend.collection.DatabaseClock;
import ee.hinnaradar.backend.persistence.repository.PriceObservationRepository;
import ee.hinnaradar.backend.persistence.repository.ProductRepository;
import ee.hinnaradar.backend.persistence.repository.projection.HistoricalPriceRow;
import ee.hinnaradar.backend.product.history.HistoricalPriceObservation.RetailerSummary;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Read-only recorded price history; never invokes collection, matching or interpolation. */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class ProductPriceHistoryService {

    private final ProductRepository products;
    private final PriceObservationRepository observations;
    private final DatabaseClock clock;

    public ProductPriceHistoryService(ProductRepository products,
                                      PriceObservationRepository observations,
                                      DatabaseClock clock) {
        this.products = Objects.requireNonNull(products, "products");
        this.observations = Objects.requireNonNull(observations, "observations");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Resolve bounds using a single database time and query using historical identity.
     * Absent and inactive canonical products both return empty. A valid active
     * product with no matching observations returns a present, empty page.
     */
    public Optional<ProductPriceHistory> history(long productId, Long retailerId,
            Instant from, Instant to, int page, int size) {
        if (productId <= 0) throw new PriceHistoryValidationException("productId must be positive");
        var criteria = new ProductPriceHistoryCriteria(productId, retailerId, from, to,
                page, size, clock.now());

        if (products.findByIdAndActiveTrue(productId).isEmpty()) return Optional.empty();

        var result = observations.findHistoricalPriceRows(
                criteria.productId(), criteria.retailerFilter(),
                criteria.fromInclusive(), criteria.toExclusive(),
                PageRequest.of(criteria.page(), criteria.size()));

        var items = result.getContent().stream().map(row -> observation(criteria, row)).toList();
        return Optional.of(new ProductPriceHistory(
                criteria.productId(), criteria.retailerId(), criteria.fromInclusive(),
                criteria.toExclusive(), criteria.asOf(), items,
                result.getNumber(), result.getSize(), result.getTotalElements(),
                result.getTotalPages(), result.hasNext(), result.hasPrevious()));
    }

    private static HistoricalPriceObservation observation(
            ProductPriceHistoryCriteria criteria, HistoricalPriceRow row) {
        // Defense in depth: fail closed rather than leak an unrelated row or
        // silently drop it and return misleading pagination totals.
        if (!Objects.equals(row.productIdAtObservation(), criteria.productId())
                || (criteria.retailerId() != null
                    && !Objects.equals(row.retailerId(), criteria.retailerId()))
                || row.observedAt() == null
                || row.observedAt().isBefore(criteria.fromInclusive())
                || !row.observedAt().isBefore(criteria.toExclusive())) {
            throw new IllegalStateException("History query returned an observation outside its selection");
        }

        return new HistoricalPriceObservation(
                row.observationId(), row.productIdAtObservation(), row.listingId(),
                new RetailerSummary(row.retailerId(), row.retailerCode(), row.retailerName()),
                row.quantityAtObservation(), row.quantityUnitAtObservation(), row.packCountAtObservation(),
                row.priceBasis(), row.sellingPrice(), row.regularPrice(), row.loyaltyPrice(),
                row.currency(), row.unitPrice(), row.unitPriceUnit(), row.depositAmount(),
                row.availability(), row.promotionDescription(), row.promotionStartAt(), row.promotionEndAt(),
                row.observedAt(), row.lastVerifiedAt(), row.observationRunStatus(),
                row.verificationRunStatus(), row.partialCoverage());
    }
}
