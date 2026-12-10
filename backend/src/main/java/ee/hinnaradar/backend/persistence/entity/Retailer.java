package ee.hinnaradar.backend.persistence.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "retailers")
public class Retailer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Column(name = "code", nullable = false, length = 50)
    private String code;

    @Column(name = "website_url", nullable = false, columnDefinition = "TEXT")
    private String websiteUrl;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "collection_enabled", nullable = false)
    private boolean collectionEnabled = false;

    @Column(name = "collection_interval_minutes", nullable = false)
    private int collectionIntervalMinutes = 60;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Retailer() {
    }

    public static Retailer create(
            String name, String code, String websiteUrl) {

        Retailer retailer = new Retailer();
        retailer.setName(name);
        retailer.setCode(code);
        retailer.setWebsiteUrl(websiteUrl);
        return retailer;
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

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = EntityValidation.requiredText(name, "name", 150);
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = EntityValidation.requiredText(code, "code", 50);
    }

    public String getWebsiteUrl() {
        return websiteUrl;
    }

    public void setWebsiteUrl(String websiteUrl) {
        this.websiteUrl = EntityValidation.requiredText(websiteUrl, "websiteUrl");
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public boolean isCollectionEnabled() {
        return collectionEnabled;
    }

    public void setCollectionEnabled(boolean collectionEnabled) {
        this.collectionEnabled = collectionEnabled;
    }

    public int getCollectionIntervalMinutes() {
        return collectionIntervalMinutes;
    }

    public void setCollectionIntervalMinutes(int collectionIntervalMinutes) {
        this.collectionIntervalMinutes = EntityValidation.positive(
                collectionIntervalMinutes, "collectionIntervalMinutes");
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
