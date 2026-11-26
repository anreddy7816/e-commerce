package com.foodstore.catalog.infra;

import com.foodstore.catalog.domain.ProductVariant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductVariantRepository extends JpaRepository<ProductVariant, UUID> {

    List<ProductVariant> findByProductIdOrderBySortOrderAscCreatedAtAsc(UUID productId);

    List<ProductVariant> findByProductIdInOrderBySortOrderAscCreatedAtAsc(Collection<UUID> productIds);

    boolean existsBySku(String sku);

    boolean existsBySkuAndIdNot(String sku, UUID id);

    long countByProductIdAndStatus(UUID productId, ProductVariant.Status status);
}
