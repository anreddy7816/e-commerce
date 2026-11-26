package com.foodstore.catalog.infra;

import com.foodstore.catalog.domain.ProductImage;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductImageRepository extends JpaRepository<ProductImage, UUID> {

    List<ProductImage> findByProductIdOrderBySortOrderAscCreatedAtAsc(UUID productId);

    long countByProductId(UUID productId);

    List<ProductImage> findByProductIdInOrderBySortOrderAscCreatedAtAsc(java.util.Collection<UUID> productIds);
}
