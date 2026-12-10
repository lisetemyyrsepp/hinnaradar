package ee.hinnaradar.backend.persistence.repository;

import ee.hinnaradar.backend.persistence.entity.Product;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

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
}
