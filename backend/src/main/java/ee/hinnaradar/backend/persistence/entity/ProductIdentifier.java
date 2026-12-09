package ee.hinnaradar.backend.persistence.entity;

import jakarta.persistence.*;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import ee.hinnaradar.backend.persistence.enums.*;

@Entity
@Table(name = "product_identifiers")
public class ProductIdentifier {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "identifier_type", nullable = false, length = 30)
    private IdentifierType identifierType;

    @Column(name = "identifier_value", nullable = false, length = 100)
    private String identifierValue;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ProductIdentifier() {
    }

    public static ProductIdentifier create(
            Product product,
            IdentifierType identifierType,
            String identifierValue) {

        ProductIdentifier identifier = new ProductIdentifier();

        identifier.product = EntityValidation.required(
                product, "product");

        identifier.identifierType = EntityValidation.required(
                identifierType, "identifierType");

        identifier.identifierValue = switch (identifierType) {
            case GTIN -> GtinValidator.normalize(identifierValue);
        };

        return identifier;
    }

    @PrePersist
    private void onCreate() {
        createdAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public Product getProduct() {
        return product;
    }

    public IdentifierType getIdentifierType() {
        return identifierType;
    }

    public String getIdentifierValue() {
        return identifierValue;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
