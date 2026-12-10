package ee.hinnaradar.backend;

import ee.hinnaradar.backend.persistence.entity.*;
import ee.hinnaradar.backend.persistence.enums.*;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Testcontainers
@Transactional
class JpaPersistenceTests {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres =
            new PostgreSQLContainer("postgres:18");

    private static final Instant START =
            Instant.parse("2026-01-01T10:00:00Z");

    @PersistenceContext
    private EntityManager entityManager;

    private <T> T persist(T entity) {
        entityManager.persist(entity);
        return entity;
    }

    private <T> T reload(Class<T> type, Long id) {
        entityManager.flush();
        entityManager.clear();

        T entity = entityManager.find(type, id);
        assertNotNull(entity);

        return entity;
    }

    private Retailer createRetailer() {
        return persist(Retailer.create(
                "Test Retailer",
                "TEST",
                "https://example.com"));
    }

    private Product createProduct() {
        return persist(Product.create("Milk", "milk"));
    }

    private RetailerProduct createListing(Retailer retailer) {
        return persist(RetailerProduct.create(
                retailer, "12345", "Milk 1 L", START));
    }

    private CollectionRun createRun(
            Retailer retailer, Instant startedAt) {

        return persist(CollectionRun.start(
                retailer,
                CollectionTriggerType.MANUAL,
                startedAt,
                startedAt.plusSeconds(300)));
    }

    private void assertAmount(
            String expected, BigDecimal actual) {

        assertNotNull(actual);
        assertEquals(0,
                new BigDecimal(expected).compareTo(actual));
    }

    @Test
    void retailerPersistsWithGeneratedIdAndDefaults() {
        Retailer retailer = createRetailer();

        assertNotNull(retailer.getId());

        Retailer stored = reload(
                Retailer.class, retailer.getId());

        assertEquals("Test Retailer", stored.getName());
        assertEquals("TEST", stored.getCode());
        assertEquals("https://example.com",
                stored.getWebsiteUrl());

        assertTrue(stored.isActive());
        assertFalse(stored.isCollectionEnabled());
        assertEquals(60, stored.getCollectionIntervalMinutes());

        assertNotNull(stored.getCreatedAt());
        assertNotNull(stored.getUpdatedAt());
    }

    @Test
    void retailerUpdatesConfigurationAndAuditTimestamp() {
        Retailer retailer = createRetailer();

        Retailer stored = reload(
                Retailer.class, retailer.getId());

        Instant createdAt = stored.getCreatedAt();
        Instant updatedAt = stored.getUpdatedAt();

        stored.setCollectionEnabled(true);
        stored.setCollectionIntervalMinutes(30);

        Retailer updated = reload(
                Retailer.class, stored.getId());

        assertTrue(updated.isCollectionEnabled());
        assertEquals(30, updated.getCollectionIntervalMinutes());

        assertEquals(createdAt, updated.getCreatedAt());
        assertFalse(updated.getUpdatedAt().isBefore(updatedAt));
    }

    @Test
    void brandPersistsWithNormalizedName() {
        Brand brand = persist(
                Brand.create("Tere", "tere"));

        Brand stored = reload(
                Brand.class, brand.getId());

        assertEquals("Tere", stored.getName());
        assertEquals("tere", stored.getNormalizedName());
        assertNotNull(stored.getCreatedAt());
        assertNotNull(stored.getUpdatedAt());
    }

    @Test
    void categoryPersistsParentRelationship() {
        Category parent = persist(
                Category.create("Food", "food"));

        Category child = Category.create("Dairy", "dairy");
        child.setParent(parent);

        persist(child);

        Category stored = reload(
                Category.class, child.getId());

        assertEquals("Dairy", stored.getName());
        assertEquals("dairy", stored.getSlug());

        assertNotNull(stored.getParent());
        assertEquals(parent.getId(),
                stored.getParent().getId());
        assertEquals("Food", stored.getParent().getName());
    }

    @Test
    void productPersistsRelationshipsAndQuantity() {
        Brand brand = persist(
                Brand.create("Tere", "tere"));

        Category category = persist(
                Category.create("Dairy", "dairy"));

        Product product = Product.create("Milk", "milk");

        product.setBrand(brand);
        product.setCategory(category);
        product.setQuantity(
                new BigDecimal("1.2500"), QuantityUnit.L);
        product.setPackCount(6);

        persist(product);

        Product stored = reload(
                Product.class, product.getId());

        assertEquals("Milk", stored.getName());
        assertEquals("milk", stored.getNormalizedName());
        assertEquals(brand.getId(), stored.getBrand().getId());
        assertEquals(category.getId(),
                stored.getCategory().getId());

        assertAmount("1.2500", stored.getQuantity());
        assertEquals(QuantityUnit.L, stored.getQuantityUnit());
        assertEquals(6, stored.getPackCount());
        assertTrue(stored.isActive());
        assertFalse(stored.isVariableWeight());
    }

    @Test
    void productSupportsNullableRelationshipsAndQuantity() {
        Product product = createProduct();

        Product stored = reload(
                Product.class, product.getId());

        assertNull(stored.getBrand());
        assertNull(stored.getCategory());
        assertNull(stored.getQuantity());
        assertNull(stored.getQuantityUnit());
        assertEquals(1, stored.getPackCount());
    }

    @Test
    void productIdentifierPersistsCanonicalGtin() {
        Product product = createProduct();

        ProductIdentifier identifier = persist(
                ProductIdentifier.create(
                        product,
                        IdentifierType.GTIN,
                        "4006381333931"));

        ProductIdentifier stored = reload(
                ProductIdentifier.class, identifier.getId());

        assertEquals(product.getId(),
                stored.getProduct().getId());

        assertEquals(IdentifierType.GTIN,
                stored.getIdentifierType());

        assertEquals("04006381333931",
                stored.getIdentifierValue());

        assertNotNull(stored.getCreatedAt());
    }

    @Test
    void retailerProductPersistsUnmatchedListing() {
        Retailer retailer = createRetailer();
        RetailerProduct listing = createListing(retailer);

        RetailerProduct stored = reload(
                RetailerProduct.class, listing.getId());

        assertEquals(retailer.getId(),
                stored.getRetailer().getId());

        assertEquals("12345", stored.getExternalProductId());
        assertEquals("Milk 1 L", stored.getOriginalName());
        assertEquals(MatchingStatus.UNMATCHED,
                stored.getMatchingStatus());

        assertNull(stored.getProduct());
        assertEquals(START, stored.getFirstSeenAt());
        assertEquals(START, stored.getLastSeenAt());
        assertTrue(stored.isActive());
    }

    @Test
    void retailerProductPersistsMatchingChanges() {
        Retailer retailer = createRetailer();
        Product product = createProduct();
        RetailerProduct listing = createListing(retailer);

        Long productId = product.getId();

        RetailerProduct stored = reload(
                RetailerProduct.class, listing.getId());

        Product managedProduct = entityManager.find(
                Product.class, productId);

        stored.updateMatching(
                MatchingStatus.MATCHED,
                managedProduct,
                "GTIN",
                new BigDecimal("0.9876"));

        stored.markSeen(START.plusSeconds(60));

        RetailerProduct matched = reload(
                RetailerProduct.class, stored.getId());

        assertEquals(MatchingStatus.MATCHED,
                matched.getMatchingStatus());
        assertEquals(productId, matched.getProduct().getId());
        assertEquals("GTIN", matched.getMatchingMethod());
        assertAmount("0.9876", matched.getMatchingConfidence());
        assertEquals(START, matched.getFirstSeenAt());
        assertEquals(START.plusSeconds(60),
                matched.getLastSeenAt());

        matched.updateMatching(
                MatchingStatus.UNMATCHED, null, null, null);

        RetailerProduct unmatched = reload(
                RetailerProduct.class, matched.getId());

        assertEquals(MatchingStatus.UNMATCHED,
                unmatched.getMatchingStatus());
        assertNull(unmatched.getProduct());
        assertNull(unmatched.getMatchingMethod());
        assertNull(unmatched.getMatchingConfidence());
    }

    @Test
    void collectionRunPersistsInitialLifecycleState() {
        Retailer retailer = createRetailer();
        CollectionRun run = createRun(retailer, START);

        CollectionRun stored = reload(
                CollectionRun.class, run.getId());

        assertEquals(retailer.getId(),
                stored.getRetailer().getId());

        assertEquals(CollectionStatus.RUNNING,
                stored.getStatus());

        assertEquals(CollectionTriggerType.MANUAL,
                stored.getTriggerType());

        assertEquals(START, stored.getStartedAt());
        assertEquals(START, stored.getLastHeartbeatAt());
        assertEquals(START.plusSeconds(300),
                stored.getLeaseExpiresAt());

        assertNull(stored.getFinishedAt());
        assertEquals(0, stored.getProductsDiscovered());
        assertEquals(0, stored.getErrorCount());
    }

    @Test
    void collectionRunPersistsHeartbeatCountersAndCompletion() {
        Retailer retailer = createRetailer();
        CollectionRun run = createRun(retailer, START);

        CollectionRun stored = reload(
                CollectionRun.class, run.getId());

        stored.renewLease(
                START.plusSeconds(60),
                START.plusSeconds(360));

        stored.updateCounters(
                100, 20, 80, 35, 2,
                START.plusSeconds(60));

        stored.complete(
                CollectionStatus.PARTIAL_SUCCESS,
                START.plusSeconds(120),
                "Two collection errors");

        CollectionRun completed = reload(
                CollectionRun.class, stored.getId());

        assertEquals(CollectionStatus.PARTIAL_SUCCESS,
                completed.getStatus());

        assertEquals(START.plusSeconds(120),
                completed.getFinishedAt());

        assertEquals(START.plusSeconds(60),
                completed.getLastHeartbeatAt());

        assertEquals(START.plusSeconds(360),
                completed.getLeaseExpiresAt());

        assertEquals(100, completed.getProductsDiscovered());
        assertEquals(20, completed.getProductsCreated());
        assertEquals(80, completed.getProductsUpdated());
        assertEquals(35, completed.getObservationsCreated());
        assertEquals(2, completed.getErrorCount());

        assertEquals("Two collection errors",
                completed.getErrorMessage());
    }

    @Test
    void priceObservationPersistsCompleteHistoricalState() {
        Retailer retailer = createRetailer();
        Product product = createProduct();
        RetailerProduct listing = createListing(retailer);
        CollectionRun run = createRun(retailer, START);

        listing.updateMatching(
                MatchingStatus.MATCHED,
                product, "GTIN", BigDecimal.ONE);

        PriceObservation observation = persist(
                PriceObservation.builder(
                                listing, run,
                                PriceBasis.PACKAGE, START)
                        .productContext(
                                product,
                                BigDecimal.ONE,
                                QuantityUnit.L,
                                1)
                        .sellingPrice(new BigDecimal("1.4900"))
                        .regularPrice(new BigDecimal("1.7900"))
                        .loyaltyPrice(new BigDecimal("1.2900"))
                        .unitPrice(
                                new BigDecimal("1.4900"),
                                QuantityUnit.L)
                        .depositAmount(new BigDecimal("0.1000"))
                        .availability(AvailabilityStatus.IN_STOCK)
                        .promotion(
                                "Special offer",
                                START,
                                START.plusSeconds(3600))
                        .build());

        PriceObservation stored = reload(
                PriceObservation.class, observation.getId());

        assertEquals(retailer.getId(),
                stored.getRetailer().getId());
        assertEquals(listing.getId(),
                stored.getRetailerProduct().getId());
        assertEquals(run.getId(),
                stored.getCollectionRun().getId());
        assertEquals(run.getId(),
                stored.getLastVerifiedCollectionRun().getId());
        assertEquals(product.getId(),
                stored.getProductAtObservation().getId());

        assertAmount("1", stored.getQuantityAtObservation());
        assertEquals(QuantityUnit.L,
                stored.getQuantityUnitAtObservation());
        assertEquals(Integer.valueOf(1),
                stored.getPackCountAtObservation());

        assertEquals(PriceBasis.PACKAGE, stored.getPriceBasis());
        assertEquals("EUR", stored.getCurrency());

        assertAmount("1.49", stored.getSellingPrice());
        assertAmount("1.79", stored.getRegularPrice());
        assertAmount("1.29", stored.getLoyaltyPrice());
        assertAmount("1.49", stored.getUnitPrice());
        assertAmount("0.10", stored.getDepositAmount());

        assertEquals(QuantityUnit.L, stored.getUnitPriceUnit());
        assertEquals(AvailabilityStatus.IN_STOCK,
                stored.getAvailabilityStatus());

        assertEquals("Special offer",
                stored.getPromotionDescription());
        assertEquals(START, stored.getPromotionStartAt());
        assertEquals(START.plusSeconds(3600),
                stored.getPromotionEndAt());

        assertEquals(START, stored.getObservedAt());
        assertEquals(START, stored.getLastVerifiedAt());
        assertNotNull(stored.getCreatedAt());
    }

    @Test
    void priceObservationPreservesMissingPrices() {
        Retailer retailer = createRetailer();
        RetailerProduct listing = createListing(retailer);
        CollectionRun run = createRun(retailer, START);

        PriceObservation observation = persist(
                PriceObservation.builder(
                        listing, run, PriceBasis.UNKNOWN, START)
                        .build());

        PriceObservation stored = reload(
                PriceObservation.class, observation.getId());

        assertNull(stored.getSellingPrice());
        assertNull(stored.getRegularPrice());
        assertNull(stored.getLoyaltyPrice());
        assertNull(stored.getUnitPrice());
        assertNull(stored.getUnitPriceUnit());
        assertNull(stored.getDepositAmount());
        assertNull(stored.getProductAtObservation());
        assertNull(stored.getQuantityAtObservation());

        assertEquals(AvailabilityStatus.UNKNOWN,
                stored.getAvailabilityStatus());
        assertEquals("EUR", stored.getCurrency());
    }

    @Test
    void verificationPreservesOriginalHistoricalObservation() {
        Retailer retailer = createRetailer();
        Product product = createProduct();
        RetailerProduct listing = createListing(retailer);
        CollectionRun firstRun = createRun(retailer, START);

        product.setQuantity(BigDecimal.ONE, QuantityUnit.L);

        listing.updateMatching(
                MatchingStatus.MATCHED,
                product, "GTIN", BigDecimal.ONE);

        PriceObservation observation = persist(
                PriceObservation.builder(
                                listing, firstRun,
                                PriceBasis.PACKAGE, START)
                        .productContext(
                                product,
                                BigDecimal.ONE,
                                QuantityUnit.L,
                                1)
                        .sellingPrice(new BigDecimal("1.49"))
                        .build());

        Long observationId = observation.getId();
        Long originalRunId = firstRun.getId();
        Long originalProductId = product.getId();

        firstRun.complete(
                CollectionStatus.SUCCESS,
                START.plusSeconds(60), null);

        // Flush the completed run before creating another.
        // PostgreSQL permits only one RUNNING run per retailer.
        entityManager.flush();

        Instant verifiedAt = START.plusSeconds(600);

        CollectionRun nextRun = createRun(
                retailer, verifiedAt);

        Long nextRunId = nextRun.getId();

        product.setQuantity(
                new BigDecimal("2"), QuantityUnit.L);

        listing.updateMatching(
                MatchingStatus.UNMATCHED, null, null, null);

        observation.verify(nextRun, verifiedAt);

        PriceObservation stored = reload(
                PriceObservation.class, observationId);

        assertEquals(originalRunId,
                stored.getCollectionRun().getId());

        assertEquals(nextRunId,
                stored.getLastVerifiedCollectionRun().getId());

        assertEquals(originalProductId,
                stored.getProductAtObservation().getId());

        assertEquals(START, stored.getObservedAt());
        assertEquals(verifiedAt, stored.getLastVerifiedAt());

        assertAmount("1.49", stored.getSellingPrice());
        assertAmount("1", stored.getQuantityAtObservation());

        assertEquals(QuantityUnit.L,
                stored.getQuantityUnitAtObservation());

        assertAmount("2",
                stored.getProductAtObservation().getQuantity());

        assertNull(stored.getRetailerProduct().getProduct());

        Long observationCount = entityManager.createQuery(
                "select count(p) from PriceObservation p",
                Long.class).getSingleResult();

        assertEquals(1L, observationCount.longValue());
    }
}
