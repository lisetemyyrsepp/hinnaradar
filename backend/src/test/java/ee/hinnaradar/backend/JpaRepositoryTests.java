package ee.hinnaradar.backend;

import ee.hinnaradar.backend.persistence.entity.*;
import ee.hinnaradar.backend.persistence.enums.*;
import ee.hinnaradar.backend.persistence.repository.*;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Testcontainers
@Transactional
class JpaRepositoryTests {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres =
            new PostgreSQLContainer("postgres:18");

    private static final Instant START =
            Instant.parse("2026-01-01T10:00:00Z");

    private static final Pageable ALL =
            PageRequest.of(0, 100);

    @Autowired
    private RetailerRepository retailers;

    @Autowired
    private BrandRepository brands;

    @Autowired
    private CategoryRepository categories;

    @Autowired
    private ProductRepository products;

    @Autowired
    private ProductIdentifierRepository identifiers;

    @Autowired
    private RetailerProductRepository listings;

    @Autowired
    private CollectionRunRepository runs;

    @Autowired
    private PriceObservationRepository observations;

    @PersistenceContext
    private EntityManager entityManager;

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    private Retailer retailer(String code) {
        return retailers.save(Retailer.create(
                "Retailer " + code,
                code,
                "https://example.com"));
    }

    private Product product(String name, String normalizedName) {
        return products.save(Product.create(
                name, normalizedName));
    }

    private RetailerProduct listing(
            Retailer retailer, String externalId) {

        return listings.save(RetailerProduct.create(
                retailer, externalId, "Milk 1 L", START));
    }

    private CollectionRun run(
            Retailer retailer, Instant startedAt) {

        return runs.save(CollectionRun.start(
                retailer,
                CollectionTriggerType.MANUAL,
                startedAt,
                startedAt.plusSeconds(300)));
    }

    private void complete(CollectionRun run) {
        run.complete(
                CollectionStatus.SUCCESS,
                run.getStartedAt().plusSeconds(60),
                null);

        runs.saveAndFlush(run);
    }

    private void match(
            RetailerProduct listing, Product product) {

        listing.updateMatching(
                MatchingStatus.MATCHED,
                product,
                "GTIN",
                BigDecimal.ONE);

        listings.save(listing);
    }

    private PriceObservation observation(
            RetailerProduct listing,
            CollectionRun run,
            Product product,
            Instant observedAt,
            String price) {

        return observations.save(
                PriceObservation.builder(
                                listing,
                                run,
                                PriceBasis.PACKAGE,
                                observedAt)
                        .productContext(
                                product,
                                BigDecimal.ONE,
                                QuantityUnit.L,
                                1)
                        .sellingPrice(new BigDecimal(price))
                        .availability(AvailabilityStatus.IN_STOCK)
                        .build());
    }

    // ==========================================
    // RETAILER REPOSITORY
    // ==========================================

    @Test
    void retailerLookupUsesUniqueCode() {
        Retailer retailer = retailer("TEST");

        flushAndClear();

        assertEquals(retailer.getId(),
                retailers.findByCode("TEST")
                        .orElseThrow().getId());

        assertTrue(retailers.existsByCode("TEST"));
        assertFalse(retailers.existsByCode("MISSING"));
        assertTrue(retailers.findByCode("MISSING").isEmpty());
    }

    @Test
    void retailerQueriesFilterCollectionConfiguration() {
        Retailer enabled = retailer("A");
        Retailer disabled = retailer("B");
        Retailer inactive = retailer("C");

        enabled.setCollectionEnabled(true);
        inactive.setCollectionEnabled(true);
        inactive.setActive(false);

        flushAndClear();

        List<Long> expectedActiveIds = retailers.findAll()
                .stream()
                .filter(Retailer::isActive)
                .sorted(java.util.Comparator
                        .comparing(Retailer::getName)
                        .thenComparing(Retailer::getId))
                .map(Retailer::getId)
                .toList();

        List<Long> actualActiveIds = retailers
                .findAllByActiveTrueOrderByNameAscIdAsc()
                .stream()
                .map(Retailer::getId)
                .toList();

        assertEquals(expectedActiveIds, actualActiveIds);

        assertTrue(actualActiveIds.contains(enabled.getId()));
        assertTrue(actualActiveIds.contains(disabled.getId()));
        assertFalse(actualActiveIds.contains(inactive.getId()));

        assertTrue(
                actualActiveIds.indexOf(enabled.getId())
                        < actualActiveIds.indexOf(disabled.getId()));

        assertEquals(
                List.of(enabled.getId()),
                retailers
                        .findAllByActiveTrueAndCollectionEnabledTrueOrderByIdAsc()
                        .stream().map(Retailer::getId).toList());
    }

    // ==========================================
    // BRAND REPOSITORY
    // ==========================================

    @Test
    void brandLookupUsesNormalizedName() {
        Brand brand = brands.save(
                Brand.create("Tere", "tere"));

        flushAndClear();

        assertEquals(brand.getId(),
                brands.findByNormalizedName("tere")
                        .orElseThrow().getId());

        assertTrue(brands.existsByNormalizedName("tere"));
        assertFalse(brands.existsByNormalizedName("missing"));
        assertTrue(brands.findByNormalizedName("missing").isEmpty());
    }

    @Test
    void brandSearchSupportsPaginationAndOrdering() {
        brands.save(Brand.create("Tere", "tere"));
        brands.save(Brand.create("Tere Bio", "tere bio"));
        brands.save(Brand.create("Valio", "valio"));

        flushAndClear();

        Page<Brand> first =
                brands.findByNormalizedNameContainingOrderByNormalizedNameAscIdAsc(
                        "tere", PageRequest.of(0, 1));

        Page<Brand> second =
                brands.findByNormalizedNameContainingOrderByNormalizedNameAscIdAsc(
                        "tere", PageRequest.of(1, 1));

        assertEquals(2L, first.getTotalElements());
        assertEquals(2, first.getTotalPages());
        assertEquals("tere", first.getContent().getFirst()
                .getNormalizedName());
        assertEquals("tere bio", second.getContent().getFirst()
                .getNormalizedName());

        assertTrue(brands
                .findByNormalizedNameContainingOrderByNormalizedNameAscIdAsc(
                        "missing", ALL).isEmpty());
    }

    // ==========================================
    // CATEGORY REPOSITORY
    // ==========================================

    @Test
    void categoryLookupUsesUniqueSlug() {
        Category category = categories.save(
                Category.create("Dairy", "dairy"));

        flushAndClear();

        assertEquals(category.getId(),
                categories.findBySlug("dairy")
                        .orElseThrow().getId());

        assertTrue(categories.existsBySlug("dairy"));
        assertFalse(categories.existsBySlug("missing"));
        assertTrue(categories.findBySlug("missing").isEmpty());
    }

    @Test
    void categoryQueriesPreserveHierarchy() {
        Category food = categories.save(
                Category.create("Food", "food"));

        Category drinks = categories.save(
                Category.create("Drinks", "drinks"));

        Category dairy = Category.create("Dairy", "dairy");
        dairy.setParent(food);
        categories.save(dairy);

        Category meat = Category.create("Meat", "meat");
        meat.setParent(food);
        categories.save(meat);

        Category milk = Category.create("Milk", "milk");
        milk.setParent(dairy);
        categories.save(milk);

        flushAndClear();

        assertEquals(
                List.of(drinks.getId(), food.getId()),
                categories.findAllByParentIsNullOrderByNameAscIdAsc()
                        .stream().map(Category::getId).toList());

        assertEquals(
                List.of(dairy.getId(), meat.getId()),
                categories.findAllByParent_IdOrderByNameAscIdAsc(
                                food.getId())
                        .stream().map(Category::getId).toList());

        assertTrue(categories.existsByParent_Id(food.getId()));
        assertFalse(categories.existsByParent_Id(milk.getId()));

        assertTrue(categories
                .findAllByParent_IdOrderByNameAscIdAsc(
                        drinks.getId()).isEmpty());
    }

    // ==========================================
    // PRODUCT REPOSITORY
    // ==========================================

    @Test
    void productSearchExcludesInactiveProducts() {
        Product first = product("Milk A", "milk");
        Product second = product("Milk B", "milk");
        Product inactive = product("Milk C", "milk");
        product("Chocolate milk", "chocolate milk");

        inactive.setActive(false);

        flushAndClear();

        Page<Product> exact =
                products.findByNormalizedNameAndActiveTrueOrderByIdAsc(
                        "milk", ALL);

        assertEquals(
                List.of(first.getId(), second.getId()),
                exact.getContent().stream()
                        .map(Product::getId).toList());

        Page<Product> partial =
                products
                        .findByNormalizedNameContainingAndActiveTrueOrderByNormalizedNameAscIdAsc(
                                "milk", ALL);

        assertEquals(3L, partial.getTotalElements());
        assertEquals("chocolate milk",
                partial.getContent().getFirst()
                        .getNormalizedName());
    }

    @Test
    void productQueriesFilterBrandAndCategory() {
        Brand brand = brands.save(
                Brand.create("Tere", "tere"));

        Category category = categories.save(
                Category.create("Dairy", "dairy"));

        Product milk = product("Milk", "milk");
        milk.setBrand(brand);
        milk.setCategory(category);

        Product inactive = product("Cream", "cream");
        inactive.setBrand(brand);
        inactive.setCategory(category);
        inactive.setActive(false);

        product("Water", "water");

        flushAndClear();

        assertEquals(
                List.of(milk.getId()),
                products
                        .findByBrand_IdAndActiveTrueOrderByNormalizedNameAscIdAsc(
                                brand.getId(), ALL)
                        .getContent().stream()
                        .map(Product::getId).toList());

        assertEquals(
                List.of(milk.getId()),
                products
                        .findByCategory_IdAndActiveTrueOrderByNormalizedNameAscIdAsc(
                                category.getId(), ALL)
                        .getContent().stream()
                        .map(Product::getId).toList());
    }

    @Test
    void activeProductPaginationUsesDeterministicOrdering() {
        Product first = product("Milk A", "milk");
        Product second = product("Milk B", "milk");
        Product third = product("Water", "water");

        flushAndClear();

        Page<Product> pageOne =
                products.findAllByActiveTrueOrderByNormalizedNameAscIdAsc(
                        PageRequest.of(0, 2));

        Page<Product> pageTwo =
                products.findAllByActiveTrueOrderByNormalizedNameAscIdAsc(
                        PageRequest.of(1, 2));

        assertEquals(3L, pageOne.getTotalElements());
        assertEquals(2, pageOne.getTotalPages());

        assertEquals(
                List.of(first.getId(), second.getId()),
                pageOne.getContent().stream()
                        .map(Product::getId).toList());

        assertEquals(
                List.of(third.getId()),
                pageTwo.getContent().stream()
                        .map(Product::getId).toList());
    }

    // ==========================================
    // PRODUCT IDENTIFIER REPOSITORY
    // ==========================================

    @Test
    void identifierQueriesUseCanonicalGtin() {
        Product product = product("Milk", "milk");

        ProductIdentifier identifier = identifiers.save(
                ProductIdentifier.create(
                        product,
                        IdentifierType.GTIN,
                        "4006381333931"));

        flushAndClear();

        String gtin = "04006381333931";

        assertEquals(identifier.getId(),
                identifiers.findByIdentifierTypeAndIdentifierValue(
                                IdentifierType.GTIN, gtin)
                        .orElseThrow().getId());

        assertTrue(
                identifiers.existsByIdentifierTypeAndIdentifierValue(
                        IdentifierType.GTIN, gtin));

        assertEquals(product.getId(),
                identifiers.findProductByIdentifier(
                                IdentifierType.GTIN, gtin)
                        .orElseThrow().getId());

        assertEquals(
                List.of(identifier.getId()),
                identifiers.findAllByProduct_IdOrderByIdAsc(
                                product.getId())
                        .stream().map(ProductIdentifier::getId)
                        .toList());

        assertTrue(identifiers.findProductByIdentifier(
                IdentifierType.GTIN, "00000000000000").isEmpty());
    }

    @Test
    void identifierLookupRetainsInactiveProductIdentity() {
        Product product = product("Milk", "milk");

        identifiers.save(ProductIdentifier.create(
                product,
                IdentifierType.GTIN,
                "4006381333931"));

        product.setActive(false);

        flushAndClear();

        Product found = identifiers.findProductByIdentifier(
                        IdentifierType.GTIN, "04006381333931")
                .orElseThrow();

        assertEquals(product.getId(), found.getId());
        assertFalse(found.isActive());
    }

    // ==========================================
    // RETAILER PRODUCT REPOSITORY
    // ==========================================

    @Test
    void retailerProductIdentityIsScopedToRetailer() {
        Retailer a = retailer("A");
        Retailer b = retailer("B");

        RetailerProduct first = listing(a, "123");
        RetailerProduct second = listing(b, "123");

        flushAndClear();

        assertEquals(first.getId(),
                listings.findByRetailer_IdAndExternalProductId(
                                a.getId(), "123")
                        .orElseThrow().getId());

        assertEquals(second.getId(),
                listings.findByRetailer_IdAndExternalProductId(
                                b.getId(), "123")
                        .orElseThrow().getId());

        assertTrue(listings.existsByRetailer_IdAndExternalProductId(
                a.getId(), "123"));

        assertFalse(listings.existsByRetailer_IdAndExternalProductId(
                a.getId(), "missing"));
    }

    @Test
    void retailerProductQueriesDistinguishActiveAndInactive() {
        Retailer retailer = retailer("A");

        RetailerProduct active = listing(retailer, "1");
        RetailerProduct inactive = listing(retailer, "2");

        inactive.setActive(false);

        flushAndClear();

        assertEquals(2L,
                listings.findAllByRetailer_IdOrderByIdAsc(
                        retailer.getId(), ALL).getTotalElements());

        assertEquals(
                List.of(active.getId()),
                listings.findAllByRetailer_IdAndActiveTrueOrderByIdAsc(
                                retailer.getId(), ALL)
                        .getContent().stream()
                        .map(RetailerProduct::getId).toList());

        assertEquals(1L,
                listings.countByRetailer_IdAndActiveTrue(
                        retailer.getId()));

        assertTrue(
                listings.findByRetailer_IdAndExternalProductId(
                        retailer.getId(), "2").isPresent());
    }

    @Test
    void retailerProductQueriesFilterMatchingStatus() {
        Retailer a = retailer("A");
        Retailer b = retailer("B");
        Product product = product("Milk", "milk");

        RetailerProduct matched = listing(a, "1");
        RetailerProduct unmatched = listing(a, "2");
        RetailerProduct other = listing(b, "3");

        match(matched, product);

        flushAndClear();

        assertEquals(
                List.of(matched.getId()),
                listings
                        .findAllByProduct_IdAndActiveTrueOrderByRetailer_IdAscIdAsc(
                                product.getId(), ALL)
                        .getContent().stream()
                        .map(RetailerProduct::getId).toList());

        assertEquals(
                List.of(unmatched.getId(), other.getId()),
                listings.findAllByMatchingStatusAndActiveTrueOrderByIdAsc(
                                MatchingStatus.UNMATCHED, ALL)
                        .getContent().stream()
                        .map(RetailerProduct::getId).toList());

        assertEquals(
                List.of(unmatched.getId()),
                listings
                        .findAllByRetailer_IdAndMatchingStatusAndActiveTrueOrderByIdAsc(
                                a.getId(),
                                MatchingStatus.UNMATCHED,
                                ALL)
                        .getContent().stream()
                        .map(RetailerProduct::getId).toList());
    }

    @Test
    void staleListingQueryUsesExclusiveCutoff() {
        Retailer retailer = retailer("A");

        RetailerProduct stale = listing(retailer, "1");
        RetailerProduct boundary = listing(retailer, "2");
        RetailerProduct recent = listing(retailer, "3");
        RetailerProduct inactive = listing(retailer, "4");

        Instant cutoff = START.plusSeconds(60);

        boundary.markSeen(cutoff);
        recent.markSeen(cutoff.plusSeconds(1));
        inactive.setActive(false);

        flushAndClear();

        assertEquals(
                List.of(stale.getId()),
                listings
                        .findAllByRetailer_IdAndActiveTrueAndLastSeenAtBeforeOrderByLastSeenAtAscIdAsc(
                                retailer.getId(), cutoff, ALL)
                        .getContent().stream()
                        .map(RetailerProduct::getId).toList());
    }

    // ==========================================
    // COLLECTION RUN REPOSITORY
    // ==========================================

    @Test
    void runningCollectionLookupExcludesCompletedRuns() {
        Retailer retailer = retailer("A");

        CollectionRun completed = run(retailer, START);
        complete(completed);

        CollectionRun running = run(
                retailer, START.plusSeconds(600));

        flushAndClear();

        assertTrue(runs.existsRunningRun(retailer.getId()));

        assertEquals(running.getId(),
                runs.findRunningRun(retailer.getId())
                        .orElseThrow().getId());

        assertTrue(runs.existsByRetailer_IdAndStatus(
                retailer.getId(), CollectionStatus.SUCCESS));
    }

    @Test
    void expiredLeaseQueryIncludesExpirationBoundary() {
        Retailer a = retailer("A");
        Retailer b = retailer("B");
        Retailer c = retailer("C");
        Retailer d = retailer("D");

        CollectionRun expired = run(a, START);
        CollectionRun boundary = run(b, START.plusSeconds(60));
        run(c, START.plusSeconds(120));

        CollectionRun completed = run(d, START);
        complete(completed);

        flushAndClear();

        Instant cutoff = START.plusSeconds(360);

        assertEquals(
                List.of(expired.getId(), boundary.getId()),
                runs.findExpiredRunningRuns(cutoff, ALL)
                        .getContent().stream()
                        .map(CollectionRun::getId).toList());
    }

    @Test
    void collectionHistoryUsesLatestFirstOrdering() {
        Retailer retailer = retailer("A");

        CollectionRun first = run(retailer, START);
        complete(first);

        CollectionRun second = run(
                retailer, START.plusSeconds(600));
        complete(second);

        CollectionRun third = run(
                retailer, START.plusSeconds(1200));

        flushAndClear();

        assertEquals(
                List.of(third.getId(), second.getId(), first.getId()),
                runs.findAllByRetailer_IdOrderByStartedAtDescIdDesc(
                                retailer.getId(), ALL)
                        .getContent().stream()
                        .map(CollectionRun::getId).toList());

        assertEquals(
                List.of(second.getId(), first.getId()),
                runs
                        .findAllByRetailer_IdAndStatusOrderByStartedAtDescIdDesc(
                                retailer.getId(),
                                CollectionStatus.SUCCESS,
                                ALL)
                        .getContent().stream()
                        .map(CollectionRun::getId).toList());

        assertEquals(third.getId(),
                runs.findFirstByRetailer_IdOrderByStartedAtDescIdDesc(
                                retailer.getId())
                        .orElseThrow().getId());

        assertEquals(second.getId(),
                runs.findLatestSuccessfulRun(retailer.getId())
                        .orElseThrow().getId());
    }

    @Test
    void collectionQueriesHandleMissingRuns() {
        Retailer retailer = retailer("A");

        flushAndClear();

        assertFalse(runs.existsRunningRun(retailer.getId()));
        assertTrue(runs.findRunningRun(retailer.getId()).isEmpty());
        assertTrue(runs.findLatestSuccessfulRun(
                retailer.getId()).isEmpty());

        assertTrue(
                runs.findAllByRetailer_IdOrderByStartedAtDescIdDesc(
                        retailer.getId(), ALL).isEmpty());
    }

    // ==========================================
    // PRICE OBSERVATION REPOSITORY
    // ==========================================

    @Test
    void observationLookupUsesListingAndCollectionRun() {
        Retailer retailer = retailer("A");
        Product product = product("Milk", "milk");
        RetailerProduct listing = listing(retailer, "1");
        CollectionRun run = run(retailer, START);

        match(listing, product);

        PriceObservation observation = observation(
                listing, run, product, START, "1.49");

        flushAndClear();

        assertEquals(observation.getId(),
                observations.findByRetailerProduct_IdAndCollectionRun_Id(
                                listing.getId(), run.getId())
                        .orElseThrow().getId());

        assertTrue(
                observations.existsByRetailerProduct_IdAndCollectionRun_Id(
                        listing.getId(), run.getId()));

        assertEquals(1L,
                observations.countByCollectionRun_Id(run.getId()));

        assertEquals(
                List.of(observation.getId()),
                observations.findAllByCollectionRun_IdOrderByIdAsc(
                                run.getId(), ALL)
                        .getContent().stream()
                        .map(PriceObservation::getId).toList());
    }

    @Test
    void observationHistoryAndLatestLookupUseObservationTime() {
        Retailer retailer = retailer("A");
        Product product = product("Milk", "milk");
        RetailerProduct listing = listing(retailer, "1");

        match(listing, product);

        CollectionRun first = run(retailer, START);

        PriceObservation older = observation(
                listing, first, product, START, "1.79");

        complete(first);

        Instant later = START.plusSeconds(600);
        CollectionRun second = run(retailer, later);

        PriceObservation newer = observation(
                listing, second, product, later, "1.49");

        flushAndClear();

        assertEquals(newer.getId(),
                observations
                        .findFirstByRetailerProduct_IdOrderByObservedAtDescIdDesc(
                                listing.getId())
                        .orElseThrow().getId());

        assertEquals(
                List.of(newer.getId(), older.getId()),
                observations
                        .findAllByRetailerProduct_IdOrderByObservedAtDescIdDesc(
                                listing.getId(), ALL)
                        .getContent().stream()
                        .map(PriceObservation::getId).toList());
    }

    @Test
    void observationDateRangesAreStartInclusiveEndExclusive() {
        Retailer retailer = retailer("A");
        Product product = product("Milk", "milk");
        RetailerProduct listing = listing(retailer, "1");

        match(listing, product);

        CollectionRun first = run(retailer, START);

        PriceObservation included = observation(
                listing, first, product, START, "1.79");

        complete(first);

        Instant end = START.plusSeconds(600);
        CollectionRun second = run(retailer, end);

        observation(listing, second, product, end, "1.49");

        flushAndClear();

        assertEquals(
                List.of(included.getId()),
                observations
                        .findAllByRetailerProduct_IdAndObservedAtGreaterThanEqualAndObservedAtLessThanOrderByObservedAtDescIdDesc(
                                listing.getId(), START, end, ALL)
                        .getContent().stream()
                        .map(PriceObservation::getId).toList());

        assertEquals(
                List.of(included.getId()),
                observations
                        .findAllByProductAtObservation_IdAndObservedAtGreaterThanEqualAndObservedAtLessThanOrderByObservedAtDescIdDesc(
                                product.getId(), START, end, ALL)
                        .getContent().stream()
                        .map(PriceObservation::getId).toList());
    }

    @Test
    void historicalProductQueriesPreserveOriginalAttribution() {
        Retailer retailer = retailer("A");
        Product original = product("Milk 1 L", "milk 1 l");
        Product replacement = product("Milk 2 L", "milk 2 l");

        RetailerProduct listing = listing(retailer, "1");
        CollectionRun run = run(retailer, START);

        match(listing, original);

        PriceObservation observation = observation(
                listing, run, original, START, "1.49");

        match(listing, replacement);

        flushAndClear();

        assertEquals(
                List.of(observation.getId()),
                observations
                        .findAllByProductAtObservation_IdOrderByObservedAtDescIdDesc(
                                original.getId(), ALL)
                        .getContent().stream()
                        .map(PriceObservation::getId).toList());

        assertTrue(observations
                .findAllByProductAtObservation_IdOrderByObservedAtDescIdDesc(
                        replacement.getId(), ALL).isEmpty());
    }

    @Test
    void verificationQueriesDistinguishCreationAndVerificationRuns() {
        Retailer retailer = retailer("A");
        Product product = product("Milk", "milk");
        RetailerProduct listing = listing(retailer, "1");

        match(listing, product);

        CollectionRun first = run(retailer, START);

        PriceObservation observation = observation(
                listing, first, product, START, "1.49");

        complete(first);

        Instant later = START.plusSeconds(600);
        CollectionRun second = run(retailer, later);

        observation.verify(second, later);

        flushAndClear();

        assertEquals(1L,
                observations.countByCollectionRun_Id(first.getId()));

        assertEquals(0L,
                observations.countByCollectionRun_Id(second.getId()));

        assertTrue(observations
                .findAllByLastVerifiedCollectionRun_IdOrderByIdAsc(
                        first.getId(), ALL).isEmpty());

        assertEquals(
                List.of(observation.getId()),
                observations
                        .findAllByLastVerifiedCollectionRun_IdOrderByIdAsc(
                                second.getId(), ALL)
                        .getContent().stream()
                        .map(PriceObservation::getId).toList());
    }

    @Test
    void latestComparisonQueryReturnsOneObservationPerListing() {
        Retailer a = retailer("A");
        Retailer b = retailer("B");
        Product product = product("Milk", "milk");

        RetailerProduct listingA = listing(a, "1");
        RetailerProduct listingB = listing(b, "1");

        match(listingA, product);
        match(listingB, product);

        CollectionRun firstA = run(a, START);
        CollectionRun firstB = run(b, START);

        observation(listingA, firstA, product, START, "1.79");

        PriceObservation latestB = observation(
                listingB, firstB, product, START, "1.29");

        complete(firstA);

        Instant later = START.plusSeconds(600);
        CollectionRun secondA = run(a, later);

        PriceObservation latestA = observation(
                listingA, secondA, product, later, "1.49");

        flushAndClear();

        Page<PriceObservation> first =
                observations.findLatestObservationsForActiveProduct(
                        product.getId(), PageRequest.of(0, 1));

        Page<PriceObservation> second =
                observations.findLatestObservationsForActiveProduct(
                        product.getId(), PageRequest.of(1, 1));

        assertEquals(2L, first.getTotalElements());
        assertEquals(2, first.getTotalPages());

        assertEquals(latestA.getId(),
                first.getContent().getFirst().getId());

        assertEquals(latestB.getId(),
                second.getContent().getFirst().getId());
    }

    @Test
    void latestComparisonQueryExcludesInactiveRecords() {
        Retailer activeRetailer = retailer("A");
        Retailer inactiveRetailer = retailer("B");

        Product product = product("Milk", "milk");

        RetailerProduct active = listing(activeRetailer, "1");
        RetailerProduct inactive = listing(activeRetailer, "2");
        RetailerProduct other = listing(inactiveRetailer, "1");

        match(active, product);
        match(inactive, product);
        match(other, product);

        CollectionRun first = run(activeRetailer, START);
        CollectionRun second = run(inactiveRetailer, START);

        PriceObservation expected = observation(
                active, first, product, START, "1.49");

        observation(inactive, first, product, START, "1.29");
        observation(other, second, product, START, "1.19");

        inactive.setActive(false);
        inactiveRetailer.setActive(false);

        flushAndClear();

        assertEquals(
                List.of(expected.getId()),
                observations.findLatestObservationsForActiveProduct(
                                product.getId(), ALL)
                        .getContent().stream()
                        .map(PriceObservation::getId).toList());

        Product managed = products.findById(product.getId())
                .orElseThrow();

        managed.setActive(false);

        flushAndClear();

        assertTrue(observations
                .findLatestObservationsForActiveProduct(
                        product.getId(), ALL).isEmpty());
    }

    @Test
    void latestObservationUsesIdToBreakTimestampTies() {
        Retailer retailer = retailer("A");
        Product product = product("Milk", "milk");
        RetailerProduct listing = listing(retailer, "1");

        match(listing, product);

        CollectionRun first = run(retailer, START);
        observation(listing, first, product, START, "1.79");
        complete(first);

        CollectionRun second = run(retailer, START);

        PriceObservation expected = observation(
                listing, second, product, START, "1.49");

        flushAndClear();

        assertEquals(expected.getId(),
                observations
                        .findFirstByRetailerProduct_IdOrderByObservedAtDescIdDesc(
                                listing.getId())
                        .orElseThrow().getId());

        assertEquals(
                List.of(expected.getId()),
                observations.findLatestObservationsForActiveProduct(
                                product.getId(), ALL)
                        .getContent().stream()
                        .map(PriceObservation::getId).toList());
    }

    @Test
    void observationQueriesHandleEmptyResults() {
        Retailer retailer = retailer("A");
        Product product = product("Milk", "milk");
        RetailerProduct listing = listing(retailer, "1");

        match(listing, product);

        CollectionRun run = run(retailer, START);

        flushAndClear();

        assertTrue(observations
                .findFirstByRetailerProduct_IdOrderByObservedAtDescIdDesc(
                        listing.getId()).isEmpty());

        assertFalse(observations
                .existsByRetailerProduct_IdAndCollectionRun_Id(
                        listing.getId(), run.getId()));

        assertTrue(observations
                .findLatestObservationsForActiveProduct(
                        product.getId(), ALL).isEmpty());

        assertEquals(0L,
                observations.countByCollectionRun_Id(run.getId()));
    }
}
