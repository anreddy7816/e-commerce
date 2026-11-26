package com.foodstore.catalog.infra;

import com.foodstore.catalog.domain.Category;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CategoryRepository extends JpaRepository<Category, UUID> {

    boolean existsBySlug(String slug);

    boolean existsBySlugAndIdNot(String slug, UUID id);

    boolean existsByParentId(UUID parentId);

    Optional<Category> findBySlug(String slug);

    List<Category> findAllByOrderBySortOrderAscNameAsc();
}
