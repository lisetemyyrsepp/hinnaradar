package ee.hinnaradar.backend.persistence.repository;

import ee.hinnaradar.backend.persistence.entity.CollectionRun;
import ee.hinnaradar.backend.persistence.enums.CollectionStatus;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Optional;

public interface CollectionRunRepository
        extends JpaRepository<CollectionRun, Long> {

    Optional<CollectionRun> findFirstByRetailer_IdAndStatusOrderByStartedAtDescIdDesc(
            Long retailerId,
            CollectionStatus status);

    boolean existsByRetailer_IdAndStatus(
            Long retailerId,
            CollectionStatus status);

    Page<CollectionRun> findAllByStatusAndLeaseExpiresAtLessThanEqualOrderByLeaseExpiresAtAscIdAsc(
            CollectionStatus status,
            Instant cutoff,
            Pageable pageable);

    Page<CollectionRun> findAllByRetailer_IdOrderByStartedAtDescIdDesc(
            Long retailerId,
            Pageable pageable);

    Page<CollectionRun> findAllByRetailer_IdAndStatusOrderByStartedAtDescIdDesc(
            Long retailerId,
            CollectionStatus status,
            Pageable pageable);

    Optional<CollectionRun> findFirstByRetailer_IdOrderByStartedAtDescIdDesc(
            Long retailerId);

    Optional<CollectionRun> findFirstByRetailer_IdAndStatusOrderByFinishedAtDescIdDesc(
            Long retailerId,
            CollectionStatus status);

    default Optional<CollectionRun> findRunningRun(Long retailerId) {
        return findFirstByRetailer_IdAndStatusOrderByStartedAtDescIdDesc(
                retailerId,
                CollectionStatus.RUNNING);
    }

    default boolean existsRunningRun(Long retailerId) {
        return existsByRetailer_IdAndStatus(
                retailerId,
                CollectionStatus.RUNNING);
    }

    default Page<CollectionRun> findExpiredRunningRuns(
            Instant cutoff,
            Pageable pageable) {

        return findAllByStatusAndLeaseExpiresAtLessThanEqualOrderByLeaseExpiresAtAscIdAsc(
                CollectionStatus.RUNNING,
                cutoff,
                pageable);
    }

    default Optional<CollectionRun> findLatestSuccessfulRun(
            Long retailerId) {

        return findFirstByRetailer_IdAndStatusOrderByFinishedAtDescIdDesc(
                retailerId,
                CollectionStatus.SUCCESS);
    }

    @org.springframework.data.jpa.repository.Lock(
            jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query(
            "select r from CollectionRun r where r.id = :id")
    Optional<CollectionRun> findByIdForUpdate(
            @org.springframework.data.repository.query.Param("id")
            Long id);

    @org.springframework.data.jpa.repository.Lock(
            jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("""
            select r from CollectionRun r
            where r.retailer.id = :retailerId
            and r.status = :status
            """)
    Optional<CollectionRun> findByRetailerAndStatusForUpdate(
            @org.springframework.data.repository.query.Param("retailerId")
            Long retailerId,
            @org.springframework.data.repository.query.Param("status")
            CollectionStatus status);

    default Optional<CollectionRun> findRunningRunForUpdate(
            Long retailerId) {

        return findByRetailerAndStatusForUpdate(
                retailerId,
                CollectionStatus.RUNNING);
    }
}
