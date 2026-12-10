package ee.hinnaradar.backend.persistence.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Set;

@Entity
@Table(name = "categories")
public class Category {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = true)
    @JoinColumn(name = "parent_id", nullable = true)
    private Category parent;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Column(name = "slug", nullable = false, length = 200)
    private String slug;

    @Column(name = "description", nullable = true, columnDefinition = "TEXT")
    private String description;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Category() {
    }

    public static Category create(String name, String slug) {
        Category category = new Category();
        category.setName(name);
        category.setSlug(slug);
        return category;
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

    public Category getParent() {
        return parent;
    }

    public void setParent(Category parent) {
        Set<Category> visited = Collections.newSetFromMap(
                new IdentityHashMap<>());
        Set<Long> visitedIds = new HashSet<>();

        Category current = parent;

        while (current != null) {
            Long currentId = current.getId();

            if (current == this
                    || (getId() != null
                    && getId().equals(currentId))) {
                throw new IllegalArgumentException(
                        "Category hierarchy must not contain cycles");
            }

            if (!visited.add(current)
                    || (currentId != null
                    && !visitedIds.add(currentId))) {
                throw new IllegalArgumentException(
                        "Parent hierarchy already contains a cycle");
            }

            current = current.getParent();
        }

        this.parent = parent;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = EntityValidation.requiredText(name, "name", 150);
    }

    public String getSlug() {
        return slug;
    }

    public void setSlug(String slug) {
        this.slug = EntityValidation.requiredText(slug, "slug", 200);
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
