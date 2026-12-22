package ee.hinnaradar.backend.persistence.repository;

import ee.hinnaradar.backend.persistence.entity.Category;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CategoryRepository
        extends JpaRepository<Category, Long> {

    Optional<Category> findBySlug(String slug);

    boolean existsBySlug(String slug);

    List<Category> findAllByParentIsNullOrderByNameAscIdAsc();

    List<Category> findAllByParent_IdOrderByNameAscIdAsc(
            Long parentId);

    boolean existsByParent_Id(Long parentId);

    @EntityGraph(attributePaths = "parent")
    Page<Category> findAllByOrderByNameAscIdAsc(Pageable pageable);
}
