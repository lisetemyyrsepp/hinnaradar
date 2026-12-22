package ee.hinnaradar.backend.product.metadata;

/** A flat category entry; parentId is null for a root category. */
public record CategoryOption(long id, String name, String slug, Long parentId) {}
