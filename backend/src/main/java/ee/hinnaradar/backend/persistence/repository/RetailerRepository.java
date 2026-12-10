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

    @org.springframework.data.jpa.repository.Lock(
            jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query(
            "select r from Retailer r where r.id = :id")
    Optional<Retailer> findByIdForUpdate(
            @org.springframework.data.repository.query.Param("id")
            Long id);
}
