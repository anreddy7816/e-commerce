package com.foodstore.inventory.infra;

import com.foodstore.inventory.domain.InventoryMovement;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface InventoryMovementRepository extends JpaRepository<InventoryMovement, UUID> {

    @Query("""
            select m from InventoryMovement m
            where (:variantId is null or m.variantId = :variantId)
              and (:batchId is null or m.batchId = :batchId)
            """)
    Page<InventoryMovement> search(UUID variantId, UUID batchId, Pageable pageable);
}
