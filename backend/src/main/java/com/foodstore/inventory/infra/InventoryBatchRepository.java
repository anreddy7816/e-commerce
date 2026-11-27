package com.foodstore.inventory.infra;

import com.foodstore.inventory.domain.InventoryBatch;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface InventoryBatchRepository extends JpaRepository<InventoryBatch, UUID> {

    boolean existsByVariantIdAndBatchCode(UUID variantId, String batchCode);

    List<InventoryBatch> findByVariantIdOrderByBestBeforeAscReceivedOnAsc(UUID variantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from InventoryBatch b where b.id = :id")
    Optional<InventoryBatch> findByIdForUpdate(UUID id);

    /**
     * Sellable batches of a variant in FEFO order (earliest best-before first; batches without a date last),
     * row-locked so concurrent reservations serialise on the same stock.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select b from InventoryBatch b
            where b.variantId = :variantId
              and b.status = com.foodstore.inventory.domain.InventoryBatch.Status.ACTIVE
              and (b.bestBefore is null or b.bestBefore >= :minBestBefore)
              and b.qtyOnHand > b.qtyReserved
            order by b.bestBefore asc nulls last, b.receivedOn asc, b.id asc
            """)
    List<InventoryBatch> findSellableForUpdate(UUID variantId, LocalDate minBestBefore);

    /**
     * Row-locks the given batches in the same order reservations lock them (variant, then FEFO), so a
     * commit/release can't deadlock with a concurrent checkout.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select b from InventoryBatch b where b.id in :ids
            order by b.variantId asc, b.bestBefore asc nulls last, b.receivedOn asc, b.id asc
            """)
    List<InventoryBatch> findAllByIdForUpdate(java.util.Collection<UUID> ids);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select b from InventoryBatch b
            where b.status <> com.foodstore.inventory.domain.InventoryBatch.Status.EXPIRED
              and b.bestBefore < :today
            order by b.id
            """)
    List<InventoryBatch> findExpiredForUpdate(LocalDate today);
}
