package com.foodstore.catalog.infra;

import com.foodstore.catalog.domain.Product;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ProductRepository extends JpaRepository<Product, UUID> {

    boolean existsBySlug(String slug);

    boolean existsBySlugAndIdNot(String slug, UUID id);

    boolean existsByCategoryId(UUID categoryId);

    Optional<Product> findBySlugAndStatus(String slug, Product.Status status);

    @Query("""
            select p from Product p
            where (:status is null or p.status = :status)
              and (:categoryId is null or p.categoryId = :categoryId)
              and (:q is null or lower(p.name) like lower(concat('%', cast(:q as string), '%'))
                   or exists (select 1 from ProductVariant v where v.productId = p.id
                              and lower(v.sku) like lower(concat('%', cast(:q as string), '%'))))
            """)
    Page<Product> adminSearch(String q, Product.Status status, UUID categoryId, Pageable pageable);
}
