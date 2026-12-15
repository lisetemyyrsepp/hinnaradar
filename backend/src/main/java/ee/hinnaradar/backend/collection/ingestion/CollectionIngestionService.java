package ee.hinnaradar.backend.collection.ingestion;

import ee.hinnaradar.backend.collection.CollectionOwnershipService;
import ee.hinnaradar.backend.collection.DatabaseClock;
import ee.hinnaradar.backend.persistence.entity.CollectionRun;
import ee.hinnaradar.backend.persistence.entity.PriceObservation;
import ee.hinnaradar.backend.persistence.entity.RetailerProduct;
import ee.hinnaradar.backend.persistence.repository.PriceObservationRepository;
import ee.hinnaradar.backend.persistence.repository.RetailerProductRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Objects;

@Service
public class CollectionIngestionService {

    private final CollectionOwnershipService ownership;
    private final DatabaseClock databaseClock;
    private final RetailerProductRepository listings;
    private final PriceObservationRepository observations;

    public CollectionIngestionService(
            CollectionOwnershipService ownership,
            DatabaseClock databaseClock,
            RetailerProductRepository listings,
            PriceObservationRepository observations) {

        this.ownership = ownership;
        this.databaseClock = databaseClock;
        this.listings = listings;
        this.observations = observations;
    }

    /**
     * Persists one collected listing and its price state atomically.
     *
     * Retailer integrations should submit each external product
     * identifier once per collection run.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public IngestionResult ingest(
            Long retailerId,
            Long runId,
            CollectedProduct collected) {

        Objects.requireNonNull(collected, "collected");

        CollectionRun run = ownership.requireOwnership(
                runId, retailerId);

        Instant now = databaseClock.now();

        RetailerProduct listing = listings
                .findByRetailer_IdAndExternalProductId(
                        retailerId,
                        collected.externalProductId())
                .orElse(null);

        boolean created = listing == null;

        if (created) {
            listing = RetailerProduct.create(
                    run.getRetailer(),
                    collected.externalProductId(),
                    collected.originalName(),
                    now);
        }

        PriceObservation latest = created
                ? null
                : observations
                        .findFirstByRetailerProduct_IdOrderByObservedAtDescIdDesc(
                                listing.getId())
                        .orElse(null);

        CollectedPriceState state = collected.priceState();

        boolean complete = state != null && state.persistable();

        // Collection runs for a retailer are mutually exclusive.
        // A listing seen since this run started has already been
        // counted by the current ingestion workflow.
        boolean alreadyProcessed = !created
                && !listing.getLastSeenAt()
                        .isBefore(run.getStartedAt());

        // A complete observation already processed in this run
        // must not be counted or inserted again.
        if (latest != null
                && runId.equals(
                        latest.getLastVerifiedCollectionRun().getId())) {

            if (complete) {
                PriceObservation candidate = buildObservation(
                        listing, run, state, now);

                if (!PriceStateComparator.sameState(
                        latest, candidate)) {
                    throw new IllegalArgumentException(
                            "Conflicting price states for one listing"
                                    + " in the same collection run");
                }
            }

            return new IngestionResult(
                    listing.getId(),
                    false,
                    PriceObservationOutcome.DUPLICATE,
                    latest.getId());
        }

        // Repeated incomplete submissions must not inflate
        // discovery, update or error counters.
        if (alreadyProcessed && !complete) {
            return new IngestionResult(
                    listing.getId(),
                    false,
                    PriceObservationOutcome.DUPLICATE,
                    null);
        }

        updateListing(listing, collected, now);

        listing = listings.saveAndFlush(listing);

        PriceObservationOutcome outcome;
        Long observationId = null;

        if (!complete) {
            outcome = PriceObservationOutcome.INCOMPLETE;

        } else {
            PriceObservation candidate = buildObservation(
                    listing, run, state, now);

            if (latest != null
                    && PriceStateComparator.sameState(
                            latest, candidate)) {

                latest.verify(run, now);

                observationId = latest.getId();
                outcome = PriceObservationOutcome.VERIFIED;

            } else {
                PriceObservation stored =
                        observations.saveAndFlush(candidate);

                observationId = stored.getId();
                outcome = PriceObservationOutcome.CREATED;
            }
        }

        // Update the managed run in this transaction.
        // Do not invoke the REQUIRES_NEW counter service.
        run.updateCounters(
                Math.addExact(
                        run.getProductsDiscovered(),
                        alreadyProcessed ? 0 : 1),
                Math.addExact(
                        run.getProductsCreated(), created ? 1 : 0),
                Math.addExact(
                        run.getProductsUpdated(),
                        created || alreadyProcessed ? 0 : 1),
                Math.addExact(
                        run.getObservationsCreated(),
                        outcome == PriceObservationOutcome.CREATED
                                ? 1 : 0),
                Math.addExact(
                        run.getErrorCount(),
                        outcome == PriceObservationOutcome.INCOMPLETE
                                ? 1 : 0),
                databaseClock.now());

        observations.flush();

        return new IngestionResult(
                listing.getId(),
                created,
                outcome,
                observationId);
    }

    private static void updateListing(
            RetailerProduct listing,
            CollectedProduct collected,
            Instant now) {

        listing.setOriginalName(collected.originalName());

        if (hasText(collected.originalDescription())) {
            listing.setOriginalDescription(
                    collected.originalDescription());
        }

        if (hasText(collected.originalBrand())) {
            listing.setOriginalBrand(collected.originalBrand());
        }

        if (hasText(collected.originalCategory())) {
            listing.setOriginalCategory(
                    collected.originalCategory());
        }

        if (hasText(collected.originalQuantity())) {
            listing.setOriginalQuantity(
                    collected.originalQuantity());
        }

        if (hasText(collected.originalBarcode())) {
            listing.setOriginalBarcode(
                    collected.originalBarcode());
        }

        if (hasText(collected.productUrl())) {
            listing.setProductUrl(collected.productUrl());
        }

        if (hasText(collected.imageUrl())) {
            listing.setImageUrl(collected.imageUrl());
        }

        listing.setActive(true);
        listing.markSeen(now);
    }

    private static PriceObservation buildObservation(
            RetailerProduct listing,
            CollectionRun run,
            CollectedPriceState state,
            Instant now) {

        return PriceObservation.builder(
                        listing, run, state.priceBasis(), now)
                .productContext(
                        listing.getProduct(),
                        state.quantity(),
                        state.quantityUnit(),
                        state.packCount())
                .partialCoverage(state.partialCoverage())
                .sellingPrice(state.sellingPrice())
                .regularPrice(state.regularPrice())
                .loyaltyPrice(state.loyaltyPrice())
                .unitPrice(
                        state.unitPrice(),
                        state.unitPriceUnit())
                .depositAmount(state.depositAmount())
                .availability(state.availabilityStatus())
                .promotion(
                        state.promotionDescription(),
                        state.promotionStartAt(),
                        state.promotionEndAt())
                .build();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
