package ee.hinnaradar.backend.persistence.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import ee.hinnaradar.backend.persistence.enums.*;

@Entity
@Table(name = "retailer_products")
public class RetailerProduct {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "retailer_id", nullable = false)
    private Retailer retailer;

    @ManyToOne(fetch = FetchType.LAZY, optional = true)
    @JoinColumn(name = "product_id", nullable = true)
    private Product product;

    @Column(name = "external_product_id", nullable = false, length = 255)
    private String externalProductId;

    @Column(name = "original_name", nullable = false, columnDefinition = "TEXT")
    private String originalName;

    @Column(name = "original_description", nullable = true, columnDefinition = "TEXT")
    private String originalDescription;

    @Column(name = "original_brand", nullable = true, length = 255)
    private String originalBrand;

    @Column(name = "original_category", nullable = true, columnDefinition = "TEXT")
    private String originalCategory;

    @Column(name = "original_quantity", nullable = true, length = 100)
    private String originalQuantity;

    @Column(name = "original_barcode", nullable = true, length = 100)
    private String originalBarcode;

    @Column(name = "product_url", nullable = true, columnDefinition = "TEXT")
    private String productUrl;

    @Column(name = "image_url", nullable = true, columnDefinition = "TEXT")
    private String imageUrl;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "matching_status", nullable = false, length = 30)
    private MatchingStatus matchingStatus = MatchingStatus.UNMATCHED;

    @Column(name = "matching_method", nullable = true, length = 30)
    private String matchingMethod;

    @Column(name = "matching_confidence", nullable = true, precision = 5, scale = 4)
    private BigDecimal matchingConfidence;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "first_seen_at", nullable = false)
    private Instant firstSeenAt;

    @Column(name = "last_seen_at", nullable = false)
    private Instant lastSeenAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected RetailerProduct() {
    }

    public static RetailerProduct create(
            Retailer retailer,
            String externalProductId,
            String originalName,
            Instant seenAt) {

        RetailerProduct listing = new RetailerProduct();

        listing.retailer = EntityValidation.required(
                retailer, "retailer");

        listing.externalProductId = EntityValidation.requiredText(
                externalProductId, "externalProductId", 255);

        listing.setOriginalName(originalName);

        listing.firstSeenAt = EntityValidation.required(
                seenAt, "seenAt");

        listing.lastSeenAt = seenAt;

        return listing;
    }

    public void updateMatching(
            MatchingStatus status,
            Product product,
            String method,
            BigDecimal confidence) {

        EntityValidation.required(status, "matchingStatus");

        if ((status == MatchingStatus.MATCHED) != (product != null)) {
            throw new IllegalArgumentException(
                    "Only MATCHED listings may reference a product");
        }

        if (method != null && method.codePointCount(
                0, method.length()) > 30) {
            throw new IllegalArgumentException(
                    "Matching method must not exceed 30 characters");
        }

        if (confidence != null
                && (confidence.signum() < 0
                || confidence.compareTo(BigDecimal.ONE) > 0
                || confidence.stripTrailingZeros().scale() > 4)) {
            throw new IllegalArgumentException(
                    "Matching confidence must be between 0 and 1"
                            + " with at most four decimal places");
        }

        this.matchingStatus = status;
        this.product = product;
        this.matchingMethod = method;
        this.matchingConfidence = confidence;
    }

    public void markSeen(Instant seenAt) {
        EntityValidation.required(seenAt, "seenAt");

        if (seenAt.isBefore(lastSeenAt)) {
            throw new IllegalArgumentException(
                    "Last seen timestamp must not move backwards");
        }

        this.lastSeenAt = seenAt;
    }

    @PrePersist
    private void onCreate() {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    private void onUpdate() {
        updatedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public Retailer getRetailer() {
        return retailer;
    }

    public Product getProduct() {
        return product;
    }

    public String getExternalProductId() {
        return externalProductId;
    }

    public String getOriginalName() {
        return originalName;
    }

    public void setOriginalName(String originalName) {
        this.originalName = EntityValidation.requiredText(
                originalName, "originalName");
    }

    public String getOriginalDescription() {
        return originalDescription;
    }

    public void setOriginalDescription(String originalDescription) {
        this.originalDescription = originalDescription;
    }

    public String getOriginalBrand() {
        return originalBrand;
    }

    public void setOriginalBrand(String originalBrand) {
        this.originalBrand = originalBrand;
    }

    public String getOriginalCategory() {
        return originalCategory;
    }

    public void setOriginalCategory(String originalCategory) {
        this.originalCategory = originalCategory;
    }

    public String getOriginalQuantity() {
        return originalQuantity;
    }

    public void setOriginalQuantity(String originalQuantity) {
        this.originalQuantity = originalQuantity;
    }

    public String getOriginalBarcode() {
        return originalBarcode;
    }

    public void setOriginalBarcode(String originalBarcode) {
        this.originalBarcode = originalBarcode;
    }

    public String getProductUrl() {
        return productUrl;
    }

    public void setProductUrl(String productUrl) {
        this.productUrl = productUrl;
    }

    public String getImageUrl() {
        return imageUrl;
    }

    public void setImageUrl(String imageUrl) {
        this.imageUrl = imageUrl;
    }

    public MatchingStatus getMatchingStatus() {
        return matchingStatus;
    }

    public String getMatchingMethod() {
        return matchingMethod;
    }

    public BigDecimal getMatchingConfidence() {
        return matchingConfidence;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public Instant getFirstSeenAt() {
        return firstSeenAt;
    }

    public Instant getLastSeenAt() {
        return lastSeenAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
