package ee.hinnaradar.backend.persistence.repository;

import ee.hinnaradar.backend.persistence.entity.Product;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;

public interface ProductRepository
        extends JpaRepository<Product, Long> {

    Page<Product> findAllByActiveTrueOrderByNormalizedNameAscIdAsc(
            Pageable pageable);

    Page<Product> findByNormalizedNameAndActiveTrueOrderByIdAsc(
            String normalizedName,
            Pageable pageable);

    Page<Product> findByNormalizedNameContainingAndActiveTrueOrderByNormalizedNameAscIdAsc(
            String normalizedName,
            Pageable pageable);

    Page<Product> findByBrand_IdAndActiveTrueOrderByNormalizedNameAscIdAsc(
            Long brandId,
            Pageable pageable);

    Page<Product> findByCategory_IdAndActiveTrueOrderByNormalizedNameAscIdAsc(
            Long categoryId,
            Pageable pageable);

    /**
     * Literal name substring search, case-insensitive in the database.
     * Zero is the internal "no filter" sentinel; public IDs are positive.
     * Explicit left joins retain products without optional metadata.
     * Callers supply an unsorted, bounded PageRequest.
     */
    @EntityGraph(attributePaths = {"brand", "category"})
    @Query(value = """
            select p from Product p
            left join p.brand b
            left join p.category c
            where p.active = true
              and (lower(p.name) like lower(:pattern) escape '!'
                   or lower(p.normalizedName) like lower(:pattern) escape '!')
              and (:brandId = 0 or b.id = :brandId)
              and (:categoryId = 0 or c.id = :categoryId)
            order by p.normalizedName asc, p.id asc
            """,
            countQuery = """
            select count(p) from Product p
            left join p.brand b
            left join p.category c
            where p.active = true
              and (lower(p.name) like lower(:pattern) escape '!'
                   or lower(p.normalizedName) like lower(:pattern) escape '!')
              and (:brandId = 0 or b.id = :brandId)
              and (:categoryId = 0 or c.id = :categoryId)
            """)
    Page<Product> searchActiveProducts(
            @Param("pattern") String pattern,
            @Param("brandId") long brandId,
            @Param("categoryId") long categoryId,
            Pageable pageable);

    @EntityGraph(attributePaths = {"brand", "category"})
    Optional<Product> findByIdAndActiveTrue(Long id);
}
