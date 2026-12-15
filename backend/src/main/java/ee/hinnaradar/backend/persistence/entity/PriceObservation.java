package ee.hinnaradar.backend.persistence.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import ee.hinnaradar.backend.persistence.enums.*;

@Entity
@Table(name = "price_observations")
public class PriceObservation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "retailer_id", nullable = false, updatable = false)
    private Retailer retailer;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "retailer_product_id", nullable = false, updatable = false)
    private RetailerProduct retailerProduct;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "collection_run_id", nullable = false, updatable = false)
    private CollectionRun collectionRun;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "last_verified_collection_run_id", nullable = false)
    private CollectionRun lastVerifiedCollectionRun;

    @ManyToOne(fetch = FetchType.LAZY, optional = true)
    @JoinColumn(name = "product_id_at_observation", nullable = true, updatable = false)
    private Product productAtObservation;

    @Column(name = "quantity_at_observation", nullable = true, precision = 12, scale = 4, updatable = false)
    private BigDecimal quantityAtObservation;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "quantity_unit_at_observation", nullable = true, length = 20, updatable = false)
    private QuantityUnit quantityUnitAtObservation;

    @Column(name = "pack_count_at_observation", nullable = true, updatable = false)
    private Integer packCountAtObservation;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "price_basis", nullable = false, length = 20, updatable = false)
    private PriceBasis priceBasis;

    @Column(name = "selling_price", nullable = true, precision = 12, scale = 4, updatable = false)
    private BigDecimal sellingPrice;

    @Column(name = "regular_price", nullable = true, precision = 12, scale = 4, updatable = false)
    private BigDecimal regularPrice;

    @Column(name = "loyalty_price", nullable = true, precision = 12, scale = 4, updatable = false)
    private BigDecimal loyaltyPrice;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3, updatable = false)
    private String currency = "EUR";

    @Column(name = "unit_price", nullable = true, precision = 12, scale = 4, updatable = false)
    private BigDecimal unitPrice;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "unit_price_unit", nullable = true, length = 20, updatable = false)
    private QuantityUnit unitPriceUnit;

    @Column(name = "deposit_amount", nullable = true, precision = 12, scale = 4, updatable = false)
    private BigDecimal depositAmount;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "availability_status", nullable = false, length = 30, updatable = false)
    private AvailabilityStatus availabilityStatus = AvailabilityStatus.UNKNOWN;

    @Column(name = "promotion_description", nullable = true, columnDefinition = "TEXT", updatable = false)
    private String promotionDescription;

    @Column(name = "promotion_start_at", nullable = true, updatable = false)
    private Instant promotionStartAt;

    @Column(name = "promotion_end_at", nullable = true, updatable = false)
    private Instant promotionEndAt;

    @Column(name = "observed_at", nullable = false, updatable = false)
    private Instant observedAt;

    @Column(name = "last_verified_at", nullable = false)
    private Instant lastVerifiedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "partial_coverage", nullable = false, updatable = false)
    private boolean partialCoverage;

    public boolean isPartialCoverage() { return partialCoverage; }

    protected PriceObservation() {
    }

    public static Builder builder(
            RetailerProduct retailerProduct,
            CollectionRun collectionRun,
            PriceBasis priceBasis,
            Instant observedAt) {

        return new Builder(
                retailerProduct,
                collectionRun,
                priceBasis,
                observedAt);
    }

    private static void requireSameRetailer(
            Retailer expected, Retailer actual) {

        EntityValidation.required(expected, "expectedRetailer");
        EntityValidation.required(actual, "actualRetailer");

        if (expected == actual) {
            return;
        }

        Long expectedId = expected.getId();

        if (expectedId == null
                || !expectedId.equals(actual.getId())) {
            throw new IllegalArgumentException(
                    "Observation associations must belong"
                            + " to the same retailer");
        }
    }

    private static void requireActiveRun(
            CollectionRun run, Instant eventAt) {

        EntityValidation.required(run, "collectionRun");
        EntityValidation.required(eventAt, "eventAt");

        if (!run.hasActiveLease(eventAt)) {
            throw new IllegalStateException(
                    "Observation requires an active collection lease");
        }
    }

    public void verify(
            CollectionRun verificationRun,
            Instant verifiedAt) {

        EntityValidation.required(
                verificationRun, "verificationRun");

        EntityValidation.required(verifiedAt, "verifiedAt");

        requireSameRetailer(
                getRetailer(), verificationRun.getRetailer());

        if (verifiedAt.isBefore(getLastVerifiedAt())) {
            throw new IllegalArgumentException(
                    "Verification timestamp must not move backwards");
        }

        if (verificationRun.getStartedAt().isBefore(
                getLastVerifiedCollectionRun().getStartedAt())) {
            throw new IllegalArgumentException(
                    "Verification run must not precede"
                            + " the previous verification run");
        }

        requireActiveRun(verificationRun, verifiedAt);

        this.lastVerifiedCollectionRun = verificationRun;
        this.lastVerifiedAt = verifiedAt;
    }

    public static final class Builder {

        private final RetailerProduct retailerProduct;
        private final CollectionRun collectionRun;
        private final PriceBasis priceBasis;
        private final Instant observedAt;

        private boolean partialCoverage;
        public Builder partialCoverage(boolean value) { this.partialCoverage = value; return this; }

        private Product productAtObservation;
        private BigDecimal quantityAtObservation;
        private QuantityUnit quantityUnitAtObservation;
        private Integer packCountAtObservation;

        private BigDecimal sellingPrice;
        private BigDecimal regularPrice;
        private BigDecimal loyaltyPrice;
        private BigDecimal unitPrice;
        private QuantityUnit unitPriceUnit;
        private BigDecimal depositAmount;

        private AvailabilityStatus availabilityStatus =
                AvailabilityStatus.UNKNOWN;

        private String promotionDescription;
        private Instant promotionStartAt;
        private Instant promotionEndAt;

        private Builder(
                RetailerProduct retailerProduct,
                CollectionRun collectionRun,
                PriceBasis priceBasis,
                Instant observedAt) {

            this.retailerProduct = EntityValidation.required(
                    retailerProduct, "retailerProduct");

            this.collectionRun = EntityValidation.required(
                    collectionRun, "collectionRun");

            this.priceBasis = EntityValidation.required(
                    priceBasis, "priceBasis");

            this.observedAt = EntityValidation.required(
                    observedAt, "observedAt");
        }

        public Builder productContext(
                Product product,
                BigDecimal quantity,
                QuantityUnit quantityUnit,
                Integer packCount) {

            if ((quantity == null) != (quantityUnit == null)) {
                throw new IllegalArgumentException(
                        "Historical quantity and unit"
                                + " must be provided together");
            }

            BigDecimal validatedQuantity =
                    EntityValidation.positiveQuantity(quantity);

            if (packCount != null) {
                EntityValidation.positive(
                        packCount, "packCountAtObservation");
            }

            this.productAtObservation = product;
            this.quantityAtObservation = validatedQuantity;
            this.quantityUnitAtObservation = quantityUnit;
            this.packCountAtObservation = packCount;

            return this;
        }

        public Builder sellingPrice(BigDecimal value) {
            this.sellingPrice =
                    EntityValidation.nonNegativeAmount(
                            value, "sellingPrice");

            return this;
        }

        public Builder regularPrice(BigDecimal value) {
            this.regularPrice =
                    EntityValidation.nonNegativeAmount(
                            value, "regularPrice");

            return this;
        }

        public Builder loyaltyPrice(BigDecimal value) {
            this.loyaltyPrice =
                    EntityValidation.nonNegativeAmount(
                            value, "loyaltyPrice");

            return this;
        }

        public Builder unitPrice(
                BigDecimal value, QuantityUnit unit) {

            if ((value == null) != (unit == null)) {
                throw new IllegalArgumentException(
                        "Unit price and unit"
                                + " must be provided together");
            }

            BigDecimal validatedPrice =
                    EntityValidation.nonNegativeAmount(
                            value, "unitPrice");

            this.unitPrice = validatedPrice;
            this.unitPriceUnit = unit;

            return this;
        }

        public Builder depositAmount(BigDecimal value) {
            this.depositAmount =
                    EntityValidation.nonNegativeAmount(
                            value, "depositAmount");

            return this;
        }

        public Builder availability(AvailabilityStatus status) {
            this.availabilityStatus =
                    EntityValidation.required(
                            status, "availabilityStatus");

            return this;
        }

        public Builder promotion(
                String description,
                Instant startAt,
                Instant endAt) {

            if (startAt != null && endAt != null
                    && !endAt.isAfter(startAt)) {
                throw new IllegalArgumentException(
                        "Promotion end must follow promotion start");
            }

            this.promotionDescription = description;
            this.promotionStartAt = startAt;
            this.promotionEndAt = endAt;

            return this;
        }

        public PriceObservation build() {
            Retailer retailer = retailerProduct.getRetailer();

            requireSameRetailer(
                    retailer, collectionRun.getRetailer());

            requireActiveRun(collectionRun, observedAt);

            if (observedAt.isBefore(
                    retailerProduct.getFirstSeenAt())) {
                throw new IllegalArgumentException(
                        "Observation must not precede"
                                + " the listing's first appearance");
            }

            PriceObservation observation = new PriceObservation();

            observation.retailer = retailer;
            observation.retailerProduct = retailerProduct;
            observation.collectionRun = collectionRun;
            observation.lastVerifiedCollectionRun = collectionRun;

            observation.productAtObservation = productAtObservation;
            observation.quantityAtObservation = quantityAtObservation;
            observation.quantityUnitAtObservation =
                    quantityUnitAtObservation;
            observation.packCountAtObservation =
                    packCountAtObservation;

            observation.priceBasis = priceBasis;
            observation.sellingPrice = sellingPrice;
            observation.regularPrice = regularPrice;
            observation.loyaltyPrice = loyaltyPrice;
            observation.currency = "EUR";
            observation.partialCoverage = partialCoverage;
            observation.unitPrice = unitPrice;
            observation.unitPriceUnit = unitPriceUnit;
            observation.depositAmount = depositAmount;

            observation.availabilityStatus = availabilityStatus;
            observation.promotionDescription = promotionDescription;
            observation.promotionStartAt = promotionStartAt;
            observation.promotionEndAt = promotionEndAt;

            observation.observedAt = observedAt;
            observation.lastVerifiedAt = observedAt;

            return observation;
        }
    }

    @PrePersist
    private void onCreate() {
        createdAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public Retailer getRetailer() {
        return retailer;
    }

    public RetailerProduct getRetailerProduct() {
        return retailerProduct;
    }

    public CollectionRun getCollectionRun() {
        return collectionRun;
    }

    public CollectionRun getLastVerifiedCollectionRun() {
        return lastVerifiedCollectionRun;
    }

    public Product getProductAtObservation() {
        return productAtObservation;
    }

    public BigDecimal getQuantityAtObservation() {
        return quantityAtObservation;
    }

    public QuantityUnit getQuantityUnitAtObservation() {
        return quantityUnitAtObservation;
    }

    public Integer getPackCountAtObservation() {
        return packCountAtObservation;
    }

    public PriceBasis getPriceBasis() {
        return priceBasis;
    }

    public BigDecimal getSellingPrice() {
        return sellingPrice;
    }

    public BigDecimal getRegularPrice() {
        return regularPrice;
    }

    public BigDecimal getLoyaltyPrice() {
        return loyaltyPrice;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public QuantityUnit getUnitPriceUnit() {
        return unitPriceUnit;
    }

    public BigDecimal getDepositAmount() {
        return depositAmount;
    }

    public AvailabilityStatus getAvailabilityStatus() {
        return availabilityStatus;
    }

    public String getPromotionDescription() {
        return promotionDescription;
    }

    public Instant getPromotionStartAt() {
        return promotionStartAt;
    }

    public Instant getPromotionEndAt() {
        return promotionEndAt;
    }

    public Instant getObservedAt() {
        return observedAt;
    }

    public Instant getLastVerifiedAt() {
        return lastVerifiedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
