package ee.hinnaradar.backend.persistence.repository;

import ee.hinnaradar.backend.persistence.entity.PriceObservation;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface PriceObservationRepository
        extends JpaRepository<PriceObservation, Long> {

    Optional<PriceObservation>
            findFirstByRetailerProduct_IdOrderByObservedAtDescIdDesc(
                    Long retailerProductId);

    Optional<PriceObservation>
            findByRetailerProduct_IdAndCollectionRun_Id(
                    Long retailerProductId,
                    Long collectionRunId);

    boolean existsByRetailerProduct_IdAndCollectionRun_Id(
            Long retailerProductId,
            Long collectionRunId);

    Page<PriceObservation>
            findAllByRetailerProduct_IdOrderByObservedAtDescIdDesc(
                    Long retailerProductId,
                    Pageable pageable);

    Page<PriceObservation>
            findAllByRetailerProduct_IdAndObservedAtGreaterThanEqualAndObservedAtLessThanOrderByObservedAtDescIdDesc(
                    Long retailerProductId,
                    Instant fromInclusive,
                    Instant toExclusive,
                    Pageable pageable);

    Page<PriceObservation>
            findAllByProductAtObservation_IdOrderByObservedAtDescIdDesc(
                    Long productId,
                    Pageable pageable);

    Page<PriceObservation>
            findAllByProductAtObservation_IdAndObservedAtGreaterThanEqualAndObservedAtLessThanOrderByObservedAtDescIdDesc(
                    Long productId,
                    Instant fromInclusive,
                    Instant toExclusive,
                    Pageable pageable);

    Page<PriceObservation>
            findAllByCollectionRun_IdOrderByIdAsc(
                    Long collectionRunId,
                    Pageable pageable);

    Page<PriceObservation>
            findAllByLastVerifiedCollectionRun_IdOrderByIdAsc(
                    Long collectionRunId,
                    Pageable pageable);

    long countByCollectionRun_Id(Long collectionRunId);

    @Query(
            value = """
                    select po
                    from PriceObservation po
                    join po.retailerProduct rp
                    join rp.retailer r
                    join rp.product p
                    where p.id = :productId
                      and p.active = true
                      and rp.active = true
                      and r.active = true
                      and not exists (
                          select newer.id
                          from PriceObservation newer
                          where newer.retailerProduct.id = rp.id
                            and (
                                newer.observedAt > po.observedAt
                                or (
                                    newer.observedAt = po.observedAt
                                    and newer.id > po.id
                                )
                            )
                      )
                    order by r.id asc, rp.id asc
                    """,
            countQuery = """
                    select count(po)
                    from PriceObservation po
                    join po.retailerProduct rp
                    join rp.retailer r
                    join rp.product p
                    where p.id = :productId
                      and p.active = true
                      and rp.active = true
                      and r.active = true
                      and not exists (
                          select newer.id
                          from PriceObservation newer
                          where newer.retailerProduct.id = rp.id
                            and (
                                newer.observedAt > po.observedAt
                                or (
                                    newer.observedAt = po.observedAt
                                    and newer.id > po.id
                                )
                            )
                      )
                    """
    )
    Page<PriceObservation> findLatestObservationsForActiveProduct(
            @Param("productId") Long productId,
            Pageable pageable);
}
