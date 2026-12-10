package ee.hinnaradar.backend.persistence.repository;

import ee.hinnaradar.backend.persistence.entity.RetailerProduct;
import ee.hinnaradar.backend.persistence.enums.MatchingStatus;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Optional;

public interface RetailerProductRepository
        extends JpaRepository<RetailerProduct, Long> {

    Optional<RetailerProduct> findByRetailer_IdAndExternalProductId(
            Long retailerId,
            String externalProductId);

    boolean existsByRetailer_IdAndExternalProductId(
            Long retailerId,
            String externalProductId);

    Page<RetailerProduct> findAllByRetailer_IdOrderByIdAsc(
            Long retailerId,
            Pageable pageable);

    Page<RetailerProduct> findAllByRetailer_IdAndActiveTrueOrderByIdAsc(
            Long retailerId,
            Pageable pageable);

    Page<RetailerProduct> findAllByProduct_IdAndActiveTrueOrderByRetailer_IdAscIdAsc(
            Long productId,
            Pageable pageable);

    Page<RetailerProduct> findAllByMatchingStatusAndActiveTrueOrderByIdAsc(
            MatchingStatus matchingStatus,
            Pageable pageable);

    Page<RetailerProduct> findAllByRetailer_IdAndMatchingStatusAndActiveTrueOrderByIdAsc(
            Long retailerId,
            MatchingStatus matchingStatus,
            Pageable pageable);

    Page<RetailerProduct> findAllByRetailer_IdAndActiveTrueAndLastSeenAtBeforeOrderByLastSeenAtAscIdAsc(
            Long retailerId,
            Instant cutoff,
            Pageable pageable);

    long countByRetailer_IdAndActiveTrue(
            Long retailerId);
}
