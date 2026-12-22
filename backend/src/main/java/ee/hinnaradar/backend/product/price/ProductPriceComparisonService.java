package ee.hinnaradar.backend.product.price;

import ee.hinnaradar.backend.collection.DatabaseClock;
import ee.hinnaradar.backend.persistence.repository.ProductRepository;
import ee.hinnaradar.backend.persistence.repository.RetailerProductRepository;
import ee.hinnaradar.backend.persistence.repository.projection.LatestPriceComparisonRow;
import ee.hinnaradar.backend.product.price.PriceComparisonPolicy.CanonicalPackage;
import ee.hinnaradar.backend.product.price.PriceComparisonPolicy.Evidence;
import ee.hinnaradar.backend.product.price.PriceComparisonPolicy.Freshness;
import ee.hinnaradar.backend.product.price.PriceComparisonPolicy.Reason;
import ee.hinnaradar.backend.product.price.RetailerPriceOffer.RetailerSummary;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Read-only stored price comparison; never invokes collection or matching. */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class ProductPriceComparisonService {
    public static final int MAX_LISTINGS = 500;
    private static final Comparator<RetailerPriceOffer> ORDER =
            Comparator.comparing(RetailerPriceOffer::comparableSellingPrice,
                            Comparator.nullsLast(BigDecimal::compareTo))
                    .thenComparing(o -> o.retailer().code())
                    .thenComparingLong(RetailerPriceOffer::listingId);

    private final ProductRepository products;
    private final RetailerProductRepository listings;
    private final DatabaseClock clock;
    private final PriceComparisonPolicy policy;

    public ProductPriceComparisonService(
            ProductRepository products, RetailerProductRepository listings, DatabaseClock clock,
            @Value("${hinnaradar.product.price-comparison.max-age-minutes:1440}") long maxAgeMinutes) {
        this.products = Objects.requireNonNull(products, "products");
        this.listings = Objects.requireNonNull(listings, "listings");
        this.clock = Objects.requireNonNull(clock, "clock");
        if (maxAgeMinutes < 1 || maxAgeMinutes > 43_200) {
            throw new IllegalArgumentException("Price maximum age must be between 1 and 43200 minutes");
        }
        this.policy = new PriceComparisonPolicy(Duration.ofMinutes(maxAgeMinutes));
    }

    /** Absent and inactive canonical products have the same not-found result. */
    public Optional<ProductPriceComparison> compare(long productId) {
        if (productId <= 0) throw new IllegalArgumentException("Product ID must be positive");
        var product = products.findByIdAndActiveTrue(productId).orElse(null);
        if (product == null) return Optional.empty();
        Instant now = clock.now();
        var canonical = new CanonicalPackage(productId, product.getQuantity(),
                product.getQuantityUnit(), product.getPackCount(), product.isVariableWeight());

        var page = listings.findLatestComparisonRows(productId, PageRequest.of(0, MAX_LISTINGS));
        // Never rank a partial set as though it were a complete comparison.
        if (page.getTotalElements() > MAX_LISTINGS || page.hasNext()) {
            throw new PriceComparisonLimitException();
        }
        var rows = page.getContent();
        if (rows.size() > MAX_LISTINGS || page.getTotalElements() != rows.size()) {
            throw new IllegalStateException("Incomplete comparison result");
        }

        var offers = rows.stream().map(row -> offer(canonical, row, now)).sorted(ORDER).toList();
        long comparableCount = offers.stream().filter(RetailerPriceOffer::comparable).count();
        BigDecimal lowest = comparableCount == 0 ? null : offers.getFirst().comparableSellingPrice();
        return Optional.of(new ProductPriceComparison(productId, now, policy.maxAge().toSeconds(),
                "EUR", page.getTotalElements(), comparableCount, lowest, offers));
    }

    private RetailerPriceOffer offer(CanonicalPackage canonical, LatestPriceComparisonRow row, Instant now) {
        Evidence evidence = row.observationId() == null ? null : new Evidence(
                row.productIdAtObservation(), row.quantityAtObservation(), row.quantityUnitAtObservation(),
                row.packCountAtObservation(), row.priceBasis(), row.sellingPrice(), row.currency(),
                row.availability(), row.observedAt(), row.lastVerifiedAt(), row.verificationRunStatus(),
                row.promotionDescription(), row.promotionStartAt(), row.promotionEndAt(),
                Boolean.TRUE.equals(row.partialCoverage()));
        var decision = policy.evaluate(canonical, evidence, row.listingLastSeenAt(), now);
        var retailer = new RetailerSummary(row.retailerId(), row.retailerCode(), row.retailerName());

        // Preserve the listing and the reason, but do not disclose the
        // price, availability or timestamps of another/unconfirmed product
        // as if they were observations of this canonical product.
        Reason identityFailure = decision.reasons().contains(Reason.IDENTITY_UNCONFIRMED)
                ? Reason.IDENTITY_UNCONFIRMED
                : decision.reasons().contains(Reason.IDENTITY_MISMATCH) ? Reason.IDENTITY_MISMATCH : null;
        if (identityFailure != null || evidence == null) {
            return new RetailerPriceOffer(row.listingId(), retailer, safeUrl(row.productUrl()),
                    row.listingLastSeenAt(), null, null, Freshness.UNKNOWN, false, null,
                    identityFailure == null ? decision.reasons() : List.of(identityFailure), null);
        }

        var observed = new ObservedRetailerPrice(row.quantityAtObservation(), row.quantityUnitAtObservation(),
                row.packCountAtObservation(), row.priceBasis(), row.sellingPrice(), row.regularPrice(),
                row.loyaltyPrice(), row.currency(), row.unitPrice(), row.unitPriceUnit(), row.depositAmount(),
                row.availability(), row.promotionDescription(), row.promotionStartAt(),
                row.promotionEndAt(), row.partialCoverage());

        return new RetailerPriceOffer(row.listingId(), retailer, safeUrl(row.productUrl()),
                row.listingLastSeenAt(), row.observedAt(), row.lastVerifiedAt(), decision.freshness(),
                decision.comparable(), decision.comparable() ? row.sellingPrice() : null,
                decision.reasons(), observed);
    }

    /** Basic safe-link syntax guard, not a verification of retailer ownership. */
    private static String safeUrl(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            URI uri = URI.create(raw);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.isOpaque()
                    || uri.getHost() == null || uri.getUserInfo() != null
                    || (uri.getPort() != -1 && uri.getPort() != 443)) {
                return null;
            }
            return raw;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
