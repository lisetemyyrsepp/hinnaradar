package ee.hinnaradar.backend.persistence.repository;

import ee.hinnaradar.backend.persistence.entity.Brand;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface BrandRepository
        extends JpaRepository<Brand, Long> {

    Optional<Brand> findByNormalizedName(String normalizedName);

    boolean existsByNormalizedName(String normalizedName);

    Page<Brand> findByNormalizedNameContainingOrderByNormalizedNameAscIdAsc(
            String normalizedName,
            Pageable pageable);

    Page<Brand> findAllByOrderByNormalizedNameAscIdAsc(Pageable pageable);
}
