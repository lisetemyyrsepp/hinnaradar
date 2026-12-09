package ee.hinnaradar.backend.persistence.entity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CoreEntityTests {

    @Test
    void retailerFactoryInitializesRequiredFieldsAndDefaults() {
        Retailer retailer = Retailer.create(
                "Rimi", "RIMI", "https://www.rimi.ee");

        assertEquals("Rimi", retailer.getName());
        assertEquals("RIMI", retailer.getCode());
        assertEquals("https://www.rimi.ee", retailer.getWebsiteUrl());

        assertTrue(retailer.isActive());
        assertFalse(retailer.isCollectionEnabled());
        assertEquals(60, retailer.getCollectionIntervalMinutes());
        assertNull(retailer.getId());
    }

    @Test
    void retailerRejectsInvalidRequiredFields() {
        assertThrows(IllegalArgumentException.class,
                () -> Retailer.create(null, "RIMI", "https://example.com"));

        assertThrows(IllegalArgumentException.class,
                () -> Retailer.create("Rimi", " ", "https://example.com"));

        assertThrows(IllegalArgumentException.class,
                () -> Retailer.create("Rimi", "RIMI", ""));

        assertThrows(IllegalArgumentException.class,
                () -> Retailer.create(
                        "Rimi", "X".repeat(51), "https://example.com"));
    }

    @Test
    void retailerRejectsInvalidCollectionIntervals() {
        Retailer retailer = Retailer.create(
                "Rimi", "RIMI", "https://example.com");

        assertThrows(IllegalArgumentException.class,
                () -> retailer.setCollectionIntervalMinutes(0));

        assertThrows(IllegalArgumentException.class,
                () -> retailer.setCollectionIntervalMinutes(-1));

        assertEquals(60, retailer.getCollectionIntervalMinutes());

        retailer.setCollectionIntervalMinutes(30);

        assertEquals(30, retailer.getCollectionIntervalMinutes());
    }

    @Test
    void brandFactoryInitializesRequiredFields() {
        Brand brand = Brand.create("Tere", "tere");

        assertEquals("Tere", brand.getName());
        assertEquals("tere", brand.getNormalizedName());
        assertNull(brand.getId());
    }

    @Test
    void brandRejectsInvalidNames() {
        assertThrows(IllegalArgumentException.class,
                () -> Brand.create("", "tere"));

        assertThrows(IllegalArgumentException.class,
                () -> Brand.create("Tere", null));

        assertThrows(IllegalArgumentException.class,
                () -> Brand.create("X".repeat(201), "tere"));

        Brand brand = Brand.create("Tere", "tere");

        assertThrows(IllegalArgumentException.class,
                () -> brand.setNormalizedName(" "));

        assertEquals("tere", brand.getNormalizedName());
    }

    @Test
    void categoryFactoryInitializesRequiredFields() {
        Category category = Category.create("Dairy", "dairy");

        assertEquals("Dairy", category.getName());
        assertEquals("dairy", category.getSlug());
        assertNull(category.getParent());
        assertNull(category.getId());
    }

    @Test
    void categoryRejectsInvalidRequiredFields() {
        assertThrows(IllegalArgumentException.class,
                () -> Category.create(null, "dairy"));

        assertThrows(IllegalArgumentException.class,
                () -> Category.create("Dairy", " "));

        assertThrows(IllegalArgumentException.class,
                () -> Category.create("Dairy", "X".repeat(201)));
    }

    @Test
    void categorySupportsValidParentHierarchy() {
        Category food = Category.create("Food", "food");
        Category dairy = Category.create("Dairy", "dairy");
        Category milk = Category.create("Milk", "milk");

        dairy.setParent(food);
        milk.setParent(dairy);

        assertSame(food, dairy.getParent());
        assertSame(dairy, milk.getParent());

        milk.setParent(null);

        assertNull(milk.getParent());
    }

    @Test
    void categoryRejectsDirectSelfReference() {
        Category category = Category.create("Food", "food");

        assertThrows(IllegalArgumentException.class,
                () -> category.setParent(category));

        assertNull(category.getParent());
    }

    @Test
    void categoryRejectsIndirectCircularHierarchy() {
        Category food = Category.create("Food", "food");
        Category dairy = Category.create("Dairy", "dairy");
        Category milk = Category.create("Milk", "milk");

        dairy.setParent(food);
        milk.setParent(dairy);

        assertThrows(IllegalArgumentException.class,
                () -> food.setParent(milk));

        assertNull(food.getParent());
        assertSame(food, dairy.getParent());
        assertSame(dairy, milk.getParent());
    }
}
