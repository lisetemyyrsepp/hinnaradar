package ee.hinnaradar.backend.persistence.repository;

import ee.hinnaradar.backend.persistence.entity.RetailerProduct;
import ee.hinnaradar.backend.persistence.enums.MatchingStatus;
import ee.hinnaradar.backend.persistence.repository.projection.LatestPriceComparisonRow;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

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

    /**
     * Select the latest observation by observedAt then ID, BEFORE any
     * comparability checks. The outer joins preserve listings without
     * observations and observations without historical product identity.
     * Do not filter by price, freshness, availability or historical identity
     * here: that could resurrect an obsolete price.
     *
     * Callers use a bounded unsorted PageRequest and a read-only transaction.
     */
    @Query(value = """
            select new ee.hinnaradar.backend.persistence.repository.projection.LatestPriceComparisonRow(
                rp.id, r.id, r.code, r.name, rp.productUrl, rp.lastSeenAt,
                po.id, historical.id, po.quantityAtObservation, po.quantityUnitAtObservation,
                po.packCountAtObservation, po.priceBasis, po.sellingPrice, po.regularPrice,
                po.loyaltyPrice, po.currency, po.unitPrice, po.unitPriceUnit, po.depositAmount,
                po.availabilityStatus, po.promotionDescription, po.promotionStartAt,
                po.promotionEndAt, po.observedAt, po.lastVerifiedAt,
                verification.status, po.partialCoverage)
            from RetailerProduct rp
            join rp.product p
            join rp.retailer r
            left join PriceObservation po on po.retailerProduct.id = rp.id
            left join po.productAtObservation historical
            left join po.lastVerifiedCollectionRun verification
            where p.id = :productId
              and p.active = true and rp.active = true and r.active = true
              and rp.matchingStatus = ee.hinnaradar.backend.persistence.enums.MatchingStatus.MATCHED
              and (po.id is null or not exists (
                  select newer.id from PriceObservation newer
                  where newer.retailerProduct.id = rp.id
                    and (newer.observedAt > po.observedAt
                        or (newer.observedAt = po.observedAt and newer.id > po.id))
              ))
            order by r.id asc, rp.id asc
            """,
            countQuery = """
            select count(rp)
            from RetailerProduct rp
            join rp.product p
            join rp.retailer r
            where p.id = :productId
              and p.active = true and rp.active = true and r.active = true
              and rp.matchingStatus = ee.hinnaradar.backend.persistence.enums.MatchingStatus.MATCHED
            """)
    Page<LatestPriceComparisonRow> findLatestComparisonRows(
            @Param("productId") Long productId, Pageable pageable);
}
