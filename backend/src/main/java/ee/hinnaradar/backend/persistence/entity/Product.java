package ee.hinnaradar.backend.persistence.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import ee.hinnaradar.backend.persistence.enums.*;

@Entity
@Table(name = "products")
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = true)
    @JoinColumn(name = "brand_id", nullable = true)
    private Brand brand;

    @ManyToOne(fetch = FetchType.LAZY, optional = true)
    @JoinColumn(name = "category_id", nullable = true)
    private Category category;

    @Column(name = "name", nullable = false, length = 300)
    private String name;

    @Column(name = "normalized_name", nullable = false, length = 300)
    private String normalizedName;

    @Column(name = "description", nullable = true, columnDefinition = "TEXT")
    private String description;

    @Column(name = "quantity", nullable = true, precision = 12, scale = 4)
    private BigDecimal quantity;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "quantity_unit", nullable = true, length = 20)
    private QuantityUnit quantityUnit;

    @Column(name = "pack_count", nullable = false)
    private int packCount = 1;

    @Column(name = "variable_weight", nullable = false)
    private boolean variableWeight = false;

    @Column(name = "image_url", nullable = true, columnDefinition = "TEXT")
    private String imageUrl;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Product() {
    }

    public static Product create(
            String name, String normalizedName) {

        Product product = new Product();
        product.setName(name);
        product.setNormalizedName(normalizedName);
        return product;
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

    public Brand getBrand() {
        return brand;
    }

    public void setBrand(Brand brand) {
        this.brand = brand;
    }

    public Category getCategory() {
        return category;
    }

    public void setCategory(Category category) {
        this.category = category;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = EntityValidation.requiredText(name, "name", 300);
    }

    public String getNormalizedName() {
        return normalizedName;
    }

    public void setNormalizedName(String normalizedName) {
        this.normalizedName = EntityValidation.requiredText(
                normalizedName, "normalizedName", 300);
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public void setQuantity(
            BigDecimal quantity, QuantityUnit quantityUnit) {

        if ((quantity == null) != (quantityUnit == null)) {
            throw new IllegalArgumentException(
                    "Quantity and quantity unit must be provided together");
        }

        BigDecimal validatedQuantity =
                EntityValidation.positiveQuantity(quantity);

        this.quantity = validatedQuantity;
        this.quantityUnit = quantityUnit;
    }

    public void clearQuantity() {
        setQuantity(null, null);
    }

    public QuantityUnit getQuantityUnit() {
        return quantityUnit;
    }

    public int getPackCount() {
        return packCount;
    }

    public void setPackCount(int packCount) {
        this.packCount = EntityValidation.positive(
                packCount, "packCount");
    }

    public boolean isVariableWeight() {
        return variableWeight;
    }

    public void setVariableWeight(boolean variableWeight) {
        this.variableWeight = variableWeight;
    }

    public String getImageUrl() {
        return imageUrl;
    }

    public void setImageUrl(String imageUrl) {
        this.imageUrl = imageUrl;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
