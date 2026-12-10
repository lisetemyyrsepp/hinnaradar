package ee.hinnaradar.backend.persistence.repository;

import ee.hinnaradar.backend.persistence.entity.Retailer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface RetailerRepository
        extends JpaRepository<Retailer, Long> {

    Optional<Retailer> findByCode(String code);

    boolean existsByCode(String code);

    List<Retailer> findAllByActiveTrueOrderByNameAscIdAsc();

    List<Retailer>
            findAllByActiveTrueAndCollectionEnabledTrueOrderByIdAsc();
}
