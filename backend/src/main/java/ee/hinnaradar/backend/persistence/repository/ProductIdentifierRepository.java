package ee.hinnaradar.backend.persistence.repository;

import ee.hinnaradar.backend.persistence.entity.Product;
import ee.hinnaradar.backend.persistence.entity.ProductIdentifier;
import ee.hinnaradar.backend.persistence.enums.IdentifierType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ProductIdentifierRepository
        extends JpaRepository<ProductIdentifier, Long> {

    Optional<ProductIdentifier> findByIdentifierTypeAndIdentifierValue(
            IdentifierType identifierType,
            String identifierValue);

    boolean existsByIdentifierTypeAndIdentifierValue(
            IdentifierType identifierType,
            String identifierValue);

    List<ProductIdentifier> findAllByProduct_IdOrderByIdAsc(
            Long productId);

    @Query("""
            select p
            from ProductIdentifier pi
            join pi.product p
            where pi.identifierType = :identifierType
              and pi.identifierValue = :identifierValue
            """)
    Optional<Product> findProductByIdentifier(
            @Param("identifierType")
            IdentifierType identifierType,

            @Param("identifierValue")
            String identifierValue);
}
